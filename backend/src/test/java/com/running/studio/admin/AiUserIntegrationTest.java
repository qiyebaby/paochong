package com.running.studio.admin;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.TestDatabase;
import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.admin.aiuser.AiUserService;
import com.running.studio.config.DatabasePathInitializer;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** AI 用户：批量生成+历史数据、GPS 轨迹长度与距离一致、心率采样、加入跑团、
 *  批量清空运动数据、删除用户连带删除全部数据。 */
@SpringBootTest @ActiveProfiles("test") @ContextConfiguration(initializers = DatabasePathInitializer.class)
class AiUserIntegrationTest {
    static final Path DIRECTORY = TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values) {
        values.add("studio.data-directory", () -> DIRECTORY.toString().replace('\\', '/'));
        values.add("spring.datasource.password", () -> "isolated-ai-user-tests");
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired AiUserService ai;
    @Autowired ObjectMapper json;
    @Autowired ActivityRouteService routeService;

    @BeforeEach void clean() {
        for (String table : List.of("ai_impersonation_token", "ai_user_log", "ai_user_config", "running_activity_route",
                "running_activity_visibility", "running_club_operation_log", "running_club_invitation",
                "running_club_application", "running_club_member", "running_club",
                "running_data_sharing", "running_activity"))
            jdbc.update("DELETE FROM " + table);
        jdbc.update("DELETE FROM user_profile WHERE user_id NOT IN (SELECT id FROM sys_user WHERE is_ai=FALSE)");
        jdbc.update("DELETE FROM sys_user WHERE is_ai=TRUE");
    }

    long count(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? 0 : v;
    }

    @Test void batchCreatesUsersWithHistoryGpsAndClubs() throws Exception {
        int created = ai.batch(10, "RANDOM", null, Map.of("BEGINNER", 3, "NORMAL", 5, "ADVANCED", 2, "LONG", 1),
                "RANDOM", true, 5, 25);
        assertEquals(10, created);
        assertEquals(10, ai.overview().total());
        // 每人历史条数在 5-25 范围内随机，不人人相同；城市全国分布、昵称不重复
        var perUser = jdbc.queryForList("SELECT COUNT(a.id) n FROM ai_user_config c LEFT JOIN running_activity a ON a.user_id=c.user_id GROUP BY c.user_id", Long.class);
        assertTrue(perUser.stream().allMatch(n -> n >= 5 && n <= 25), "历史条数超出范围 " + perUser);
        assertTrue(perUser.stream().distinct().count() >= 4, "历史条数不应人人相同 " + perUser);
        assertTrue(count("SELECT COUNT(DISTINCT city) FROM ai_user_config") >= 3);
        assertEquals(10, count("SELECT COUNT(DISTINCT nickname) FROM sys_user WHERE is_ai=TRUE"));
        // 跑团已创建且 AI 用户已加入
        assertTrue(count("SELECT COUNT(*) FROM running_club WHERE deleted=FALSE") >= 1);
        assertTrue(count("SELECT COUNT(DISTINCT user_id) FROM running_club_member WHERE status='ACTIVE'") >= 3);
        // GPS：轨迹总长与声明距离误差 <2%，心率采样均值接近平均心率
        var act = jdbc.queryForMap("""
                SELECT a.id,a.user_id,a.distance_m,a.average_heart_rate,a.duration_s,r.payload_json
                FROM running_activity a JOIN running_activity_route r ON r.activity_id=a.id LIMIT 1""");
        var view = json.readValue(String.valueOf(act.get("payload_json")), ActivityRouteService.View.class);
        assertEquals("AVAILABLE", view.status());
        double declared = ((Number) act.get("distance_m")).doubleValue();
        double measured = AiUserService.polylineM(view.segments().get(0));
        assertTrue(Math.abs(measured - declared) / declared < 0.02,
                "轨迹长 " + measured + " 与距离 " + declared + " 不一致");
        // 配速自洽：时长/距离在配置配速带内（3:00-8:30/km 宽松校验）
        double pace = ((Number) act.get("duration_s")).doubleValue() / (declared / 1000);
        assertTrue(pace > 180 && pace < 540, "配速异常 " + pace);
        int avgHr = ((Number) act.get("average_heart_rate")).intValue();
        assertTrue(avgHr >= 110 && avgHr <= 190);
    }

    @Test void singleCreateHistoryCountAndRunOnce() {
        var cfg = ai.defaultConfig("杭州", "NORMAL", List.of("MORNING"), true);
        var row = ai.create("晨跑的风", cfg, 5);
        assertEquals(5, row.activityCount());
        // AI新用户与真实新用户一致：历史共享默认最近30天，不是全部
        assertEquals(30L, count("SELECT share_history_days FROM running_data_sharing WHERE user_id=?", Long.valueOf(row.id())));
        assertNotNull(row.runnerCode());
        assertNotNull(row.avatar());
        var result = ai.runOnce(true);
        assertEquals(1, result.users());
        assertTrue(result.activities() >= 1);
        assertFalse(ai.logs(Long.valueOf(row.id()), 20).isEmpty());
    }

    @Test void clearActivitiesAndDeleteUserCascade() {
        ai.batch(4, "FIXED", "成都", Map.of("NORMAL", 1), "MORNING", true, 6);
        List<Long> ids = jdbc.queryForList("SELECT user_id FROM ai_user_config ORDER BY user_id", Long.class);
        assertEquals(4, ids.size());
        // 批量清空前两个用户的运动数据，账号保留
        ai.batchAction(ids.subList(0, 2), "CLEAR_ACTIVITIES");
        assertEquals(0, count("SELECT COUNT(*) FROM running_activity WHERE user_id IN (?,?)", ids.get(0), ids.get(1)));
        assertEquals(4, ai.overview().total());
        // 删除一个用户：账号、活动、配置、日志、跑团关系全部清除
        long victim = ids.get(2);
        ai.batchAction(List.of(victim), "DELETE");
        assertEquals(0, count("SELECT COUNT(*) FROM sys_user WHERE id=?", victim));
        assertEquals(0, count("SELECT COUNT(*) FROM running_activity WHERE user_id=?", victim));
        assertEquals(0, count("SELECT COUNT(*) FROM ai_user_config WHERE user_id=?", victim));
        assertEquals(0, count("SELECT COUNT(*) FROM ai_user_log WHERE user_id=?", victim));
        assertEquals(0, count("SELECT COUNT(*) FROM running_club_member WHERE user_id=?", victim));
        assertEquals(3, ai.overview().total());
        // 启停
        ai.batchAction(List.of(ids.get(3)), "PAUSE");
        assertEquals(1, ai.overview().paused());
        ai.batchAction(List.of(ids.get(3)), "ENABLE");
        assertEquals(0, ai.overview().paused());
    }

    @Test void realisticNamesGenderAvatarsProbabilisticClubsAndImpersonate() {
        ai.batch(20, "RANDOM", null, Map.of(), "RANDOM", true, 6);
        assertEquals(20, count("SELECT COUNT(DISTINCT nickname) FROM sys_user WHERE is_ai=TRUE"));
        // 性别有分布、头像均为本地 SVG 风景图
        assertTrue(count("SELECT COUNT(DISTINCT gender_pref) FROM ai_user_config") >= 2);
        assertEquals(20, count("SELECT COUNT(*) FROM user_profile p JOIN ai_user_config c ON c.user_id=p.user_id WHERE p.avatar LIKE 'data:image/svg+xml;base64,%'"));
        // 不是所有人都加入跑团
        long joined = count("SELECT COUNT(DISTINCT user_id) FROM running_club_member WHERE status='ACTIVE'");
        assertTrue(joined < 20, "不应全员加入跑团，实际 " + joined);
        // 一键登录令牌只存哈希且可查回用户
        Long id = jdbc.queryForObject("SELECT user_id FROM ai_user_config LIMIT 1", Long.class);
        String token = ai.impersonate(id, 1L);
        assertEquals(1, count("SELECT COUNT(*) FROM ai_impersonation_token WHERE token_hash=? AND user_id=? AND expires_at>CURRENT_TIMESTAMP",
                AiUserService.sha256(token), id));
        assertEquals(0, count("SELECT COUNT(*) FROM ai_impersonation_token WHERE token_hash=?", token));
    }

    @Test void humanlikeDistributionAndPlausibleRoutes() throws Exception {
        ai.batch(20, "FIXED", "上海", Map.of("NORMAL", 1), "RANDOM", true, 8, 30);
        // 出发时段与地点多样，不是全员同一时间同一地点
        assertTrue(count("SELECT COUNT(DISTINCT HOUR(start_time)) FROM running_activity") >= 4);
        assertTrue(count("SELECT COUNT(DISTINCT activity_name) FROM running_activity") >= 6);
        // 同一用户多数记录在常去地点，偶尔换地点（名称含地点时统计）
        // 轨迹平滑：相邻点步距合理，无锯齿跳点；总长与声明距离一致
        var acts = jdbc.queryForList("SELECT a.distance_m,r.payload_json FROM running_activity a JOIN running_activity_route r ON r.activity_id=a.id LIMIT 30");
        assertFalse(acts.isEmpty());
        for (var act : acts) {
            var view = json.readValue(String.valueOf(act.get("payload_json")), ActivityRouteService.View.class);
            var pts = view.segments().get(0);
            double declared = ((Number) act.get("distance_m")).doubleValue();
            assertTrue(Math.abs(AiUserService.polylineM(pts) - declared) / declared < 0.02);
            for (int i = 1; i < pts.size(); i++) {
                double step = AiUserService.polylineM(List.of(pts.get(i - 1), pts.get(i)));
                assertTrue(step < 160, "轨迹步距异常 " + step);
            }
        }
    }

    @Test void realisticPaceHeartRateAndDynamics() throws Exception {
        ai.batch(12, "RANDOM", null, Map.of("BEGINNER", 4, "NORMAL", 4, "ADVANCED", 2, "LONG", 2), "RANDOM", true, 10, 10);
        var acts = jdbc.queryForList("""
                SELECT a.id,a.user_id,a.distance_m,a.duration_s,a.average_heart_rate,a.max_heart_rate,a.average_cadence,r.payload_json
                FROM running_activity a JOIN running_activity_route r ON r.activity_id=a.id
                WHERE a.distance_m>=5000 ORDER BY a.distance_m DESC LIMIT 60""");
        assertFalse(acts.isEmpty());
        int checked = 0; double totalLapStd = 0;
        for (var act : acts) {
            // payload_json 是轨迹 View；采样/分圈在 samples 缓存里，经 route service 读取
            checked++;
            int avgHr = ((Number) act.get("average_heart_rate")).intValue();
            int maxHr = ((Number) act.get("max_heart_rate")).intValue();
            double pace = ((Number) act.get("duration_s")).doubleValue() / (((Number) act.get("distance_m")).doubleValue() / 1000);
            assertTrue(avgHr >= 128 && avgHr <= 182, "平均心率离谱 " + avgHr + " pace=" + pace);
            assertTrue(maxHr > avgHr && maxHr <= 198, "最大心率异常 " + maxHr);
            int cad = ((Number) act.get("average_cadence")).intValue();
            assertTrue(cad >= 155 && cad <= 195, "步频异常 " + cad);
            var samples = routeService.samples(((Number) act.get("user_id")).longValue(), ((Number) act.get("id")).longValue());
            var laps = samples.laps();
            assertTrue(laps.size() >= 5);
            double mean = laps.stream().mapToDouble(l -> l.seconds() / (l.distanceM() / 1000)).average().orElse(0);
            double std = Math.sqrt(laps.stream().mapToDouble(l -> Math.pow(l.seconds() / (l.distanceM() / 1000) - mean, 2)).average().orElse(0));
            totalLapStd += std;
            assertTrue(std > 3.5, "分圈配速太稳定 std=" + std);
            // 心率开跑爬升：前 2 分钟均值明显低于后半程
            var pts = samples.samples();
            double early = pts.stream().limit(5).mapToInt(x -> x.heartRate()).average().orElse(0);
            double late = pts.subList(pts.size() / 2, pts.size()).stream().mapToInt(x -> x.heartRate()).average().orElse(0);
            assertTrue(late > early + 8, "心率未爬升 early=" + early + " late=" + late);
            double sampleAvg = pts.stream().mapToInt(x -> x.heartRate()).average().orElse(0);
            assertTrue(Math.abs(sampleAvg - avgHr) < 6, "采样均值与平均心率不一致 " + sampleAvg + " vs " + avgHr);
            // 步幅 = 速度/步频自洽，触地/功率/垂直振幅齐全且合理
            double stride = samples.summary().get("averageStrideLengthM");
            double expectStride = (1000.0 / pace * 60) / cad;
            assertTrue(Math.abs(stride - expectStride) < 0.06, "步幅不自洽 " + stride + " vs " + expectStride);
            assertTrue(samples.summary().get("averageGroundContactTimeMs") >= 190
                    && samples.summary().get("averageGroundContactTimeMs") <= 330);
            assertTrue(samples.summary().get("averagePowerW") >= 110 && samples.summary().get("averagePowerW") <= 430);
            assertTrue(samples.summary().get("averageVerticalOscillationCm") >= 5
                    && samples.summary().get("averageVerticalOscillationCm") <= 13);
        }
        assertTrue(checked >= 20, "样本太少 " + checked);
        assertTrue(totalLapStd / checked > 7, "平均分圈波动太小 " + totalLapStd / checked);
    }
}
