package com.running.studio.race;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.TestDatabase;
import com.running.studio.common.ApiException;
import com.running.studio.config.DataDirectoryInitializer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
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
 * 马历轨迹：组别视图、官方图、管理端上传/选记录、用户分享→审核→公开→撤回、隐私（未审核不下发）。
 */
@SpringBootTest @ActiveProfiles("test") @ContextConfiguration(initializers = DataDirectoryInitializer.class)
class RaceRouteIntegrationTest {
    static final Path DIRECTORY = TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values) {
        values.add("studio.data-directory", () -> DIRECTORY.toString().replace('\\', '/'));
        TestDatabase.register(values, DIRECTORY);
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired RaceRouteService routes;

    private long raceId;
    private long nextActivity = 920001;

    @BeforeEach void clean() {
        jdbc.update("DELETE FROM race_route_sample WHERE race_id IN (SELECT id FROM race_event WHERE name='测试横琴轨迹马拉松')");
        jdbc.update("DELETE FROM race_route_official WHERE race_id IN (SELECT id FROM race_event WHERE name='测试横琴轨迹马拉松')");
        jdbc.update("DELETE FROM running_activity_route WHERE user_id IN (73,74)");
        jdbc.update("DELETE FROM running_activity WHERE user_id IN (73,74)");
        jdbc.update("DELETE FROM race_event WHERE name='测试横琴轨迹马拉松'");
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 73,'route-user','轨迹跑者' "
            + "WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=73)");
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 74,'route-other','旁观跑者' "
            + "WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=74)");
        jdbc.update("INSERT INTO race_event(name,race_date,province,city,events,route_map_url) "
            + "VALUES('测试横琴轨迹马拉松','2026-12-27','广东省','珠海','马拉松、半程马拉松','https://example.com/official.png')");
        raceId = jdbc.queryForObject("SELECT MAX(id) FROM race_event", Long.class);
    }

    /** 横琴附近一条约 2km 的折线轨迹（60 点）。 */
    private String pointsJson(double baseLat, double baseLng) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(java.util.Locale.ROOT,
                "{\"latitude\":%.6f,\"longitude\":%.6f}", baseLat + i * 0.0003, baseLng + (i % 10) * 0.0002));
        }
        return sb.toString();
    }

    private long taggedActivity(long user, String category, boolean withRoute) {
        long id = nextActivity++;
        jdbc.update("INSERT INTO running_activity(id,user_id,provider_code,external_activity_id,sport_type,"
                + "activity_name,start_time,distance_m,duration_s,created_at,updated_at,race_event_id,race_category) "
                + "VALUES(?,?,'COROS',?,'OUTDOOR_RUN','横琴半马','2026-12-26 23:30:00',21097,5400,"
                + "CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,?,?)",
            id, user, "ext-" + id, raceId, category);
        if (withRoute) {
            String payload = "{\"status\":\"AVAILABLE\",\"coordinateSystem\":\"WGS84\",\"segments\":[["
                + pointsJson(22.16, 113.53) + "]],\"pointCount\":60}";
            jdbc.update("INSERT INTO running_activity_route(activity_id,user_id,status,payload_json,point_count) "
                + "VALUES(?,?,'AVAILABLE',?,60)", id, user, payload);
        }
        return id;
    }

    private String gpx() {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\"?><gpx version=\"1.1\"><trk><trkseg>");
        for (int i = 0; i < 80; i++)
            sb.append(String.format(java.util.Locale.ROOT,
                "<trkpt lat=\"%.6f\" lon=\"%.6f\"><time>2026-12-27T00:%02d:00Z</time></trkpt>",
                22.10 + i * 0.0004, 113.50 + (i % 8) * 0.0002, i % 60));
        return sb.append("</trkseg></trk></gpx>").toString();
    }

    @Test void categoriesAndOfficialFallback() {
        var view = routes.view(73, raceId);
        assertEquals(2, view.categories().size());
        assertEquals("全程", view.categories().get(0).category());
        assertEquals("半程", view.categories().get(1).category());
        assertTrue(view.categories().get(0).points().isEmpty());
        assertEquals("https://example.com/official.png", view.categories().get(0).officialImageUrl());
        routes.adminSetOfficial(raceId, "半程", "data:image/jpeg;base64,AAAA");
        view = routes.view(73, raceId);
        assertEquals("data:image/jpeg;base64,AAAA", view.categories().get(1).officialImageUrl());
        assertEquals("https://example.com/official.png", view.categories().get(0).officialImageUrl());
        assertThrows(ApiException.class, () -> routes.adminSetOfficial(raceId, "10公里", "https://x/y.png"));
    }

    @Test void adminUploadAndFromActivity() {
        long sampleId = routes.adminUploadSample(73, raceId, "全程", "hengqin.gpx",
            gpx().getBytes(StandardCharsets.UTF_8));
        assertTrue(sampleId > 0);
        var view = routes.view(74, raceId);
        assertEquals(1, view.categories().get(0).sampleCount());
        assertFalse(view.categories().get(0).points().isEmpty());
        assertThrows(ApiException.class, () -> routes.adminUploadSample(73, raceId, "全程", "x.txt",
            "hello".getBytes(StandardCharsets.UTF_8)));

        long mine = taggedActivity(73, "半程", true);
        routes.adminSampleFromActivity(73, raceId, "半程", mine);
        assertEquals(1, routes.view(74, raceId).categories().get(1).sampleCount());
        // 不能选他人的记录
        long others = taggedActivity(74, "半程", true);
        assertThrows(ApiException.class, () -> routes.adminSampleFromActivity(73, raceId, "半程", others));
    }

    @Test void shareReviewWithdrawFlow() {
        long activity = taggedActivity(73, "半程", true);
        long sampleId = routes.share(73, raceId, activity);
        // 待审核：他人看不到轨迹点，本人看到待审核状态，重复分享被拒
        var otherView = routes.view(74, raceId);
        assertEquals(0, otherView.categories().get(1).sampleCount());
        assertTrue(otherView.categories().get(1).points().isEmpty());
        assertEquals("PENDING", routes.view(73, raceId).categories().get(1).myShare().status());
        assertThrows(ApiException.class, () -> routes.share(73, raceId, activity));
        // 审核列表含预览点
        var page = routes.reviews("PENDING", 1, 10);
        assertTrue(page.items().stream().anyMatch(i -> i.id() == sampleId && !i.points().isEmpty()));
        // 拒绝后不公开，可重新分享
        routes.review(sampleId, false);
        assertEquals(0, routes.view(74, raceId).categories().get(1).sampleCount());
        long again = routes.share(73, raceId, activity);
        routes.review(again, true);
        var published = routes.view(74, raceId).categories().get(1);
        assertEquals(1, published.sampleCount());
        assertFalse(published.points().isEmpty());
        // 撤回后立即不公开；他人不能撤回
        assertThrows(ApiException.class, () -> routes.withdraw(74, raceId, again));
        routes.withdraw(73, raceId, again);
        assertEquals(0, routes.view(74, raceId).categories().get(1).sampleCount());
        assertNull(routes.view(73, raceId).categories().get(1).myShare());
    }

    @Test void autoTaggedAliasCategoryCandidateAndShare() {
        // 自动识别标注、组别存量写法「半程马拉松」：候选应出现在半程 TAB，分享提交成功且样本组别归一为半程
        long activity = taggedActivity(73, "半程马拉松", true);
        jdbc.update("UPDATE running_activity SET race_match_type='AUTO' WHERE id=?", activity);
        var view = routes.view(73, raceId);
        assertTrue(view.categories().get(0).myCandidates().isEmpty());
        assertEquals(1, view.categories().get(1).myCandidates().size());
        assertEquals("半程", view.categories().get(1).myCandidates().get(0).category());
        // activityId 必须以字符串下发：雪花 ID 作 JSON 数字到前端丢精度，提交会报不属于你
        assertEquals(String.valueOf(activity), view.categories().get(1).myCandidates().get(0).activityId());
        long sampleId = routes.share(73, raceId, activity);
        assertEquals("半程", jdbc.queryForObject(
            "SELECT category FROM race_route_sample WHERE id=?", String.class, sampleId));
        assertEquals("PENDING", routes.view(73, raceId).categories().get(1).myShare().status());
    }

    @Test void shareGuards() {
        long untagged = nextActivity++;
        jdbc.update("INSERT INTO running_activity(id,user_id,provider_code,external_activity_id,sport_type,"
                + "activity_name,start_time,distance_m,duration_s,created_at,updated_at) "
                + "VALUES(?,73,'COROS',?,'OUTDOOR_RUN','晨跑','2026-12-26 23:30:00',10000,3000,"
                + "CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", untagged, "ext-" + untagged);
        assertThrows(ApiException.class, () -> routes.share(73, raceId, untagged));
        long noRoute = taggedActivity(73, "半程", false);
        assertThrows(ApiException.class, () -> routes.share(73, raceId, noRoute));
        long others = taggedActivity(74, "半程", true);
        assertThrows(ApiException.class, () -> routes.share(73, raceId, others));
    }

    @Test void shareWhenTaggedToDuplicateRaceRowOrRouteStatusNotAvailable() {
        // Clark 场景：记录已识别横琴半马（21.29km），但标注指向同名重复赛事行，
        // 且轨迹状态不是 AVAILABLE——提交应按日期/距离/起点复核补标到本赛事并进待审核。
        jdbc.update("INSERT INTO race_event(name,race_date,province,city,events) "
            + "VALUES('测试横琴轨迹马拉松','2026-12-27','广东省','珠海','马拉松、半程马拉松')");
        long dupRace = jdbc.queryForObject("SELECT MAX(id) FROM race_event", Long.class);
        long activity = taggedActivity(73, "半程马拉松", true);
        jdbc.update("UPDATE running_activity SET race_event_id=?,race_match_type='AUTO',distance_m=21290,"
            + "start_time='2026-12-27 00:01:00' WHERE id=?", dupRace, activity);
        jdbc.update("UPDATE running_activity_route SET status='PENDING' WHERE activity_id=?", activity);
        long sampleId = routes.share(73, raceId, activity);
        assertEquals("PENDING", jdbc.queryForObject(
            "SELECT status FROM race_route_sample WHERE id=?", String.class, sampleId));
        assertEquals(raceId, jdbc.queryForObject(
            "SELECT race_event_id FROM running_activity WHERE id=?", Long.class, activity).longValue());
        // 候选不按状态枚举过滤
        assertEquals(1, routes.view(73, raceId).categories().get(1).myCandidates().size());
        assertTrue(routes.view(73, raceId).categories().get(1).myCandidates().get(0).hasRoute());
        jdbc.update("DELETE FROM race_route_sample WHERE race_id=?", raceId);
        jdbc.update("DELETE FROM race_event WHERE id=?", dupRace);
    }

    @Test void shareSpecificReasons() {
        long noRoute = taggedActivity(73, "半程", false);
        var e1 = assertThrows(ApiException.class, () -> routes.share(73, raceId, noRoute));
        assertTrue(e1.getMessage().contains("无 GPS 轨迹点"), e1.getMessage());
        // 无轨迹候选也列出并标 hasRoute=false
        var cand = routes.view(73, raceId).categories().get(1).myCandidates();
        assertEquals(1, cand.size());
        assertFalse(cand.get(0).hasRoute());
        long others = taggedActivity(74, "半程", true);
        var e2 = assertThrows(ApiException.class, () -> routes.share(73, raceId, others));
        assertTrue(e2.getMessage().contains("不属于你"), e2.getMessage());
    }
}
