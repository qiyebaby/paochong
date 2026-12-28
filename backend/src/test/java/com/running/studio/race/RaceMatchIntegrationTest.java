package com.running.studio.race;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.TestDatabase;
import com.running.studio.config.DataDirectoryInitializer;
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

/**
 * 赛事标注落库：横琴样本四场景 + 手动标注/取消不被自动覆盖 + 存量补匹配幂等 + AI 用户不参与。
 * 活动 start_time 存 UTC：2026-12-27 07:30 上海 = 2026-12-26 23:30 UTC。
 */
@SpringBootTest @ActiveProfiles("test") @ContextConfiguration(initializers = DataDirectoryInitializer.class)
class RaceMatchIntegrationTest {
    static final Path DIRECTORY = TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values) {
        values.add("studio.data-directory", () -> DIRECTORY.toString().replace('\\', '/'));
        TestDatabase.register(values, DIRECTORY);
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired RaceMatchService matcher;

    private long raceId;
    private long nextActivity = 910001;

    @BeforeEach void clean() {
        jdbc.update("DELETE FROM running_activity_route WHERE user_id IN (71,72)");
        jdbc.update("DELETE FROM running_activity WHERE user_id IN (71,72)");
        jdbc.update("DELETE FROM ai_user_config WHERE user_id=72");
        // 种子库 2026-12-27 已有真实横琴等赛事，同日多候选按规则不自动标；
        // 测试库内清掉当日种子赛事，只留测试赛事验证单候选命中（多候选逻辑由纯逻辑测试覆盖）
        jdbc.update("DELETE FROM user_race_favorite WHERE race_id IN (SELECT id FROM race_event WHERE race_date='2026-12-27')");
        jdbc.update("DELETE FROM race_announcement WHERE race_id IN (SELECT id FROM race_event WHERE race_date='2026-12-27')");
        jdbc.update("DELETE FROM race_event WHERE race_date='2026-12-27'");
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 71,'race-match-user','标注跑者' "
            + "WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=71)");
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 72,'race-match-ai','AI跑者' "
            + "WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=72)");
        jdbc.update("INSERT INTO race_event(name,short_name,race_date,province,city,events,city_lat,city_lng) "
            + "VALUES('测试横琴马拉松','横琴马拉松','2026-12-27','广东省','珠海','马拉松、半程马拉松',22.27,113.58)");
        raceId = jdbc.queryForObject("SELECT MAX(id) FROM race_event", Long.class);
    }

    private long activity(long user, String startUtc, double distanceM, Double lat, Double lng) {
        long id = nextActivity++;
        jdbc.update("INSERT INTO running_activity(id,user_id,provider_code,external_activity_id,sport_type,"
                + "activity_name,start_time,distance_m,duration_s,created_at,updated_at) "
                + "VALUES(?,?,'COROS',?,'OUTDOOR_RUN','晨跑',?,?,3600,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
            id, user, "ext-" + id, startUtc, distanceM);
        if (lat != null) {
            String payload = "{\"status\":\"AVAILABLE\",\"coordinateSystem\":\"WGS84\",\"segments\":[["
                + "{\"latitude\":" + lat + ",\"longitude\":" + lng + "},"
                + "{\"latitude\":" + (lat + 0.01) + ",\"longitude\":" + (lng + 0.01) + "}]],\"pointCount\":2}";
            jdbc.update("INSERT INTO running_activity_route(activity_id,user_id,status,payload_json,point_count) "
                + "VALUES(?,?,'AVAILABLE',?,2)", id, user, payload);
        }
        return id;
    }

    private String tagOf(long id) {
        var rows = jdbc.queryForList(
            "SELECT race_event_id,race_category,race_match_type,race_match_dismissed FROM running_activity WHERE id=?", id);
        var row = rows.get(0);
        return row.get("race_event_id") + "/" + row.get("race_category") + "/" + row.get("race_match_type")
            + "/" + com.running.studio.common.DbValues.bool(row.get("race_match_dismissed"));
    }

    @Test void fourHengqinScenarios() {
        long half = activity(71, "2026-12-26 23:30:00", 21200, 22.14, 113.54);   // 横琴半程命中
        long wrongCity = activity(71, "2026-12-26 23:30:00", 21200, 23.13, 113.26); // 广州起点不标
        long wrongDistance = activity(71, "2026-12-26 23:30:00", 10000, 22.14, 113.54); // 无10K组别不标
        long full = activity(71, "2026-12-26 23:30:00", 42500, 22.14, 113.54);    // 全程命中
        long noRoute = activity(71, "2026-12-26 23:30:00", 21200, null, null);    // 无轨迹不标

        assertTrue(matcher.tryMatch(71, half));
        assertEquals(raceId + "/半程/AUTO/false", tagOf(half));
        assertFalse(matcher.tryMatch(71, wrongCity));
        assertEquals("null/null/null/false", tagOf(wrongCity));
        assertFalse(matcher.tryMatch(71, wrongDistance));
        assertEquals("null/null/null/false", tagOf(wrongDistance));
        assertTrue(matcher.tryMatch(71, full));
        assertEquals(raceId + "/全程/AUTO/false", tagOf(full));
        assertFalse(matcher.tryMatch(71, noRoute));
        assertEquals("null/null/null/false", tagOf(noRoute));
        // 幂等：重复匹配不变化
        assertFalse(matcher.tryMatch(71, half));
    }

    @Test void manualTagAndDismissSurviveAutoMatch() {
        long id = activity(71, "2026-12-26 23:30:00", 21200, 22.14, 113.54);
        matcher.manualTag(71, id, raceId, "全程"); // 提交组别不采信，按距离定半程
        assertEquals(raceId + "/半程/MANUAL/false", tagOf(id));
        assertFalse(matcher.tryMatch(71, id));
        assertEquals(raceId + "/半程/MANUAL/false", tagOf(id));

        matcher.dismiss(71, id);
        assertEquals("null/null/null/true", tagOf(id));
        assertFalse(matcher.tryMatch(71, id)); // 手动取消后不再自动标
        assertEquals("null/null/null/true", tagOf(id));

        // 取消后仍可手动重新标注
        matcher.manualTag(71, id, raceId, "半程");
        assertEquals(raceId + "/半程/MANUAL/false", tagOf(id));

        assertThrows(Exception.class, () -> matcher.manualTag(71, id, 99999999L, "半程"));
        // 其他城市/其他日期赛事不可标注（后端收紧，前端绕不过）
        jdbc.update("INSERT INTO race_event(name,race_date,province,city,events,city_lat,city_lng) "
            + "VALUES('测试广州马拉松','2026-12-27','广东省','广州','马拉松、半程马拉松',23.13,113.26)");
        long gz = jdbc.queryForObject("SELECT MAX(id) FROM race_event", Long.class);
        assertThrows(Exception.class, () -> matcher.manualTag(71, id, gz, "半程"));
        jdbc.update("INSERT INTO race_event(name,race_date,province,city,events,city_lat,city_lng) "
            + "VALUES('测试珠海明年马拉松','2027-12-26','广东省','珠海','马拉松、半程马拉松',22.27,113.58)");
        long nextYear = jdbc.queryForObject("SELECT MAX(id) FROM race_event", Long.class);
        assertThrows(Exception.class, () -> matcher.manualTag(71, id, nextYear, "半程"));
        jdbc.update("DELETE FROM race_event WHERE id IN (?,?)", gz, nextYear);
    }

    @Test void rescanIsIdempotentAndCountsNewlyTagged() {
        activity(71, "2026-12-26 23:30:00", 21200, 22.14, 113.54);
        activity(71, "2026-12-26 23:30:00", 42500, 22.14, 113.54);
        activity(71, "2026-12-20 23:30:00", 21200, 22.14, 113.54); // 非赛事日
        var first = matcher.rescan(71);
        assertEquals(2, first.newlyTagged());
        assertEquals(2, first.matched());
        var second = matcher.rescan(71);
        assertEquals(0, second.newlyTagged());
        assertEquals(2, second.matched());
    }

    @Test void aiUserRecordsSkipped() {
        jdbc.update("INSERT INTO ai_user_config(user_id) VALUES(72) "
            + "ON DUPLICATE KEY UPDATE user_id=user_id");
        long id = activity(72, "2026-12-26 23:30:00", 21200, 22.14, 113.54);
        assertFalse(matcher.tryMatch(72, id));
        assertEquals("null/null/null/false", tagOf(id));
        assertEquals(0, matcher.rescan(72).newlyTagged());
    }

    @Test void optionsSearchByKeywordAndDateProximity() {
        var byKeyword = matcher.options("横琴", null);
        assertTrue(byKeyword.stream().anyMatch(o -> o.id() == raceId
            && o.categories().stream().anyMatch(c -> c.label().equals("半程"))));
        var byDate = matcher.options(null, LocalDate.of(2026, 12, 27));
        assertFalse(byDate.isEmpty());
        assertEquals(LocalDate.of(2026, 12, 27), byDate.get(0).raceDate());
    }

    @Test void tagEligibilityRules() {
        long ok = activity(71, "2026-12-27 00:01:00", 21290, 22.14, 113.54);
        var e = matcher.tagEligibility(71, ok);
        assertTrue(e.eligible());
        assertEquals("半程", e.category());
        assertEquals(1, e.options().size());
        assertEquals(raceId, e.options().get(0).id());
        // 距离不达标 / 无 GPS / 非赛事日 / 其他城市：均不 eligible（前端不显示按钮）
        assertFalse(matcher.tagEligibility(71,
            activity(71, "2026-12-26 23:30:00", 10000, 22.14, 113.54)).eligible());
        assertFalse(matcher.tagEligibility(71,
            activity(71, "2026-12-26 23:30:00", 21200, null, null)).eligible());
        assertFalse(matcher.tagEligibility(71,
            activity(71, "2026-12-20 23:30:00", 21200, 22.14, 113.54)).eligible());
        assertFalse(matcher.tagEligibility(71,
            activity(71, "2026-12-26 23:30:00", 21200, 23.13, 113.26)).eligible());
        // 列表只含同城同日赛事
        assertEquals(1, matcher.optionsForActivity(71, ok, "").size());
    }
}
