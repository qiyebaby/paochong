package com.running.studio.ranking;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.TestDatabase;
import com.running.studio.club.ClubService;
import com.running.studio.config.DatabasePathInitializer;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 全站排行榜：跑量/成绩榜排序、共享关闭与隐藏不计入、我的排名与差距。 */
@SpringBootTest @ActiveProfiles("test") @ContextConfiguration(initializers=DatabasePathInitializer.class)
class GlobalRankingIntegrationTest {
    static final Path DIRECTORY = TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values) {
        values.add("studio.data-directory", () -> DIRECTORY.toString().replace('\\', '/'));
        values.add("spring.datasource.password", () -> "isolated-ranking-tests");
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired GlobalRankingService ranking;
    @Autowired ClubService club;
    @Autowired PasswordEncoder passwords;

    @BeforeEach void clean() {
        for (String table : List.of("running_activity_visibility", "running_data_sharing",
                "running_activity", "user_profile"))
            jdbc.update("DELETE FROM " + table);
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 2,'rank-other','晨跑者' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=2)");
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 3,'rank-third','夜跑者' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=3)");
        for (long id : List.of(1L, 2L, 3L))
            jdbc.update("UPDATE sys_user SET password_hash=?,enabled=TRUE,role='USER',permissions_custom=FALSE WHERE id=?",
                    passwords.encode("rank-password"), id);
        jdbc.update("UPDATE sys_user SET nickname='跑虫' WHERE id=1");
        jdbc.update("UPDATE sys_user SET nickname='晨跑者' WHERE id=2");
        jdbc.update("UPDATE sys_user SET nickname='夜跑者' WHERE id=3");
        club.ensureRunnerCode(1L); club.ensureRunnerCode(2L); club.ensureRunnerCode(3L);
    }

    void act(long id, long user, Instant start, double distanceM, int durationS) {
        jdbc.update("INSERT INTO running_activity(id,user_id,provider_code,external_activity_id,sport_type,activity_name,start_time,distance_m,duration_s,created_at,updated_at) VALUES(?,?,'LOCAL_IMPORT',?,'OUTDOOR_RUN','测试跑',?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                id, user, "rank-test-" + id, java.sql.Timestamp.from(start), distanceM, durationS);
    }

    @Test void monthBoardRanksAndMyGap() {
        Instant now = LocalDate.now(ZoneId.of("Asia/Shanghai")).atTime(7, 0)
                .atZone(ZoneId.of("Asia/Shanghai")).toInstant();
        act(11, 2, now, 20000, 6000);
        act(12, 1, now, 12000, 4200);
        act(13, 1, now, 3000, 1050);
        act(14, 3, now, 8000, 2400);
        var board = ranking.board(1L, "MONTH");
        assertEquals(3, board.participantCount());
        assertEquals("晨跑者", board.rows().get(0).nickname());
        assertEquals(2, board.mine().rank());
        assertEquals(5000, board.mine().gapDistanceM().longValue());
        assertNotNull(board.rows().get(1).runnerCode());
        assertTrue(board.rows().get(1).self());
    }

    @Test void bestBoardAndSharingOptOut() {
        Instant now = Instant.now();
        act(21, 2, now, 10000, 3000); // 10K 50:00
        act(22, 1, now, 12000, 3900); // 折算 10K 54:10
        act(23, 3, now, 3000, 900);   // 未达 10K，不上成绩榜
        var board = ranking.board(1L, "BEST10K");
        assertEquals(2, board.rows().size());
        assertEquals(3000, board.rows().get(0).bestSeconds());
        assertEquals(250, board.mine().gapSeconds());
        // 关闭基础共享后不进公开榜
        jdbc.update("INSERT INTO running_data_sharing(user_id,share_activity) VALUES(2,FALSE)");
        var after = ranking.board(1L, "BEST10K");
        assertEquals(1, after.rows().size());
        assertEquals(1, after.mine().rank());
        // 单次隐藏不计入
        jdbc.update("INSERT INTO running_activity_visibility(activity_id,user_id,hidden) VALUES(22,1,TRUE)");
        assertEquals(0, ranking.board(1L, "BEST10K").rows().size());
        assertNull(ranking.board(1L, "BEST10K").mine().rank());
    }
}
