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

/** 马历：状态推导、筛选、收藏提醒、管理端 CRUD。 */
@SpringBootTest @ActiveProfiles("test") @ContextConfiguration(initializers = DataDirectoryInitializer.class)
class RaceIntegrationTest {
    static final Path DIRECTORY = TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values) {
        values.add("studio.data-directory", () -> DIRECTORY.toString().replace('\\', '/')); com.running.studio.TestDatabase.register(values, DIRECTORY);
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired RaceService races;

    @BeforeEach void clean() {
        jdbc.update("DELETE FROM race_sync_log");
        jdbc.update("DELETE FROM user_race_favorite");
        jdbc.update("DELETE FROM race_announcement");
        jdbc.update("DELETE FROM race_event WHERE name LIKE '测试%'");
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 7,'race-user','赛事跑者' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=7)");
    }

    private RaceService.RaceInput input(String name, LocalDate date, LocalDate rs, LocalDate re) {
        return new RaceService.RaceInput(name, null, null, date, "07:30", "江苏省", "无锡", null, null,
            null, null, "全程马拉松、半程马拉松", 35000, "金标", "A", null, rs, re, null, null,
            "全马200元", "https://example.com", "https://example.com/reg", null, null, "https://example.com/src", null, null, "沿太湖赛道，平坦快速。", "30-50 m", "3小时15分", null, "无锡马拉松简介一段话。", null, null, null, null);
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

        races.favorite(7L, open);
        assertTrue(races.detail(7L, open).race().favorite());
        assertFalse(races.detail(7L, future).race().favorite());
        var my = races.my(7L);
        assertEquals(1, my.favorites().size());
        assertTrue(my.reminders().stream().anyMatch(r -> r.type().equals("报名截止") && r.daysLeft() == 5));

        // 旧版想跑/已报名收藏行兼容：行存在即已收藏，迁移后 kind 统一为 FAVORITE。
        jdbc.update("INSERT INTO user_race_favorite(user_id,race_id,kind) VALUES(7,?,'REGISTERED')", future);
        assertTrue(races.detail(7L, future).race().favorite());
        assertEquals(2, races.my(7L).favorites().size());
        races.unfavorite(7L, future);
        assertEquals("20", jdbc.queryForObject(
            "SELECT setting_value FROM sys_setting WHERE setting_key='schema.version'", String.class));

        races.adminAddAnnouncement(open, new RaceService.AnnouncementInput("竞赛规程", "测试规程", "https://example.com/rules", "组委会", today, true));
        assertEquals(1, races.detail(7L, open).announcements().size());
        races.adminDelete(open);
        assertEquals(0, races.my(7L).favorites().size());
    }

    @Test void syncChecksLinksAndStatusChanges() {
        LocalDate today = RaceService.today();
        long a = races.adminCreate(input("测试同步马拉松", today.plusDays(60), today.minusDays(5), today.plusDays(5)));
        long b = races.adminCreate(input("测试无链接马拉松", today.plusDays(90), today.plusDays(10), today.plusDays(30)));
        jdbc.update("UPDATE race_event SET official_website='https://ok.example.com',"
            + "registration_url='https://ok.example.com',source_url='https://bad.example.com',"
            + "last_status='未开始' WHERE id=?", a);
        jdbc.update("UPDATE race_event SET official_website=NULL,registration_url=NULL,source_url=NULL,"
            + "last_status='未开始' WHERE id=?", b);
        RaceSyncService sync = new RaceSyncService(jdbc, url -> url.contains("ok.example"));

        var log = sync.sync("MANUAL");
        assertEquals("MANUAL", log.triggerType());
        assertTrue(log.checkedCount() >= 2);
        assertEquals(1, log.reachableCount(), "去重后只有 ok.example.com 可达");
        assertTrue(log.statusChanges() >= 1);
        assertTrue(log.message().contains("测试同步马拉松：未开始→报名中"), log.message());
        assertEquals(Boolean.TRUE, jdbc.queryForObject(
            "SELECT last_link_ok FROM race_event WHERE id=?", Boolean.class, a));
        assertEquals("报名中", jdbc.queryForObject(
            "SELECT last_status FROM race_event WHERE id=?", String.class, a));

        var weekly = sync.sync("WEEKLY");
        assertEquals("WEEKLY", weekly.triggerType());
        var logs = sync.recentLogs(20);
        assertEquals(2, logs.size());
        assertEquals("WEEKLY", logs.get(0).triggerType());

        assertTrue(HttpRaceLinkChecker.isReachable(200));
        assertTrue(HttpRaceLinkChecker.isReachable(403));
        assertFalse(HttpRaceLinkChecker.isReachable(404));
        assertFalse(HttpRaceLinkChecker.isReachable(500));
    }

    @Test void seedRacesPresent() {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM race_event WHERE source_verified_at IS NOT NULL", Integer.class);
        assertTrue(count != null && count >= 130, "种子赛事应至少130场，实际" + count);
        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM race_event WHERE name LIKE '%横琴马拉松%' AND race_date=DATE '2026-12-27'", Integer.class));
        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM race_event WHERE name='2027南京半程马拉松' AND race_date=DATE '2027-03-14'", Integer.class));
    }

    @Test void adminImageRoundTrip() {
        long id = races.adminCreate(new RaceService.RaceInput("测试图片马拉松", null, null,
            RaceService.today().plusDays(30), "07:30", "海南省", "海口", null, null, null, null,
            "全程马拉松", 10000, null, "A", null, null, null, null, null, null, null, null, null, null, null,
            "data:image/jpeg;base64,/9j/2Q==", "骑楼老街", null, null, null, null, null, null, null, null, null));
        org.junit.jupiter.api.Assertions.assertEquals("data:image/jpeg;base64,/9j/2Q==",
            races.detail(7, id).race().imageUrl());
        org.junit.jupiter.api.Assertions.assertEquals("骑楼老街", races.detail(7, id).race().landmark());
    }
}
