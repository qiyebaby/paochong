package com.running.studio.race;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.TestDatabase;
import com.running.studio.config.DatabasePathInitializer;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 马历：状态推导、筛选、收藏提醒、管理端 CRUD。 */
@SpringBootTest @ActiveProfiles("test") @ContextConfiguration(initializers = DatabasePathInitializer.class)
class RaceIntegrationTest {
    static final Path DIRECTORY = TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values) {
        values.add("studio.data-directory", () -> DIRECTORY.toString().replace('\\', '/'));
        values.add("spring.datasource.password", () -> "isolated-race-tests");
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired RaceService races;

    @BeforeEach void clean() {
        jdbc.update("DELETE FROM user_race_favorite");
        jdbc.update("DELETE FROM race_announcement");
        jdbc.update("DELETE FROM race_event WHERE name LIKE '测试%'");
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 7,'race-user','赛事跑者' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=7)");
    }

    private RaceService.RaceInput input(String name, LocalDate date, LocalDate rs, LocalDate re) {
        return new RaceService.RaceInput(name, null, null, date, "07:30", "江苏省", "无锡", null, null,
            null, null, "全程马拉松、半程马拉松", 35000, "金标", "A", null, rs, re, null, null,
            "全马200元", "https://example.com", "https://example.com/reg", null, null, "https://example.com/src");
    }

    @Test void statusDerivationAndFavoriteReminder() {
        LocalDate today = RaceService.today();
        long open = races.adminCreate(input("测试报名中马拉松", today.plusDays(60), today.minusDays(5), today.plusDays(5)));
        long future = races.adminCreate(input("测试未开始马拉松", today.plusDays(90), today.plusDays(10), today.plusDays(30)));
        long done = races.adminCreate(input("测试已完赛马拉松", today.minusDays(10), today.minusDays(60), today.minusDays(30)));
        var board = races.board(7L, null, "江苏省", "A", null, "测试");
        assertEquals(3, board.races().size());
        assertEquals("报名中", board.races().stream().filter(r -> r.id() == open).findFirst().orElseThrow().status());
        assertEquals("未开始", board.races().stream().filter(r -> r.id() == future).findFirst().orElseThrow().status());
        assertEquals("已完赛", board.races().stream().filter(r -> r.id() == done).findFirst().orElseThrow().status());

        races.favorite(7L, open, "WANT");
        var my = races.my(7L);
        assertEquals(1, my.favorites().size());
        assertTrue(my.reminders().stream().anyMatch(r -> r.type().equals("报名截止") && r.daysLeft() == 5));

        races.adminAddAnnouncement(open, new RaceService.AnnouncementInput("竞赛规程", "测试规程", "https://example.com/rules", "组委会", today, true));
        assertEquals(1, races.detail(7L, open).announcements().size());
        races.adminDelete(open);
        assertEquals(0, races.my(7L).favorites().size());
    }

    @Test void seedRacesPresent() {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM race_event WHERE source_verified_at IS NOT NULL", Integer.class);
        assertTrue(count != null && count >= 10, "种子赛事应至少10场，实际" + count);
    }
}
