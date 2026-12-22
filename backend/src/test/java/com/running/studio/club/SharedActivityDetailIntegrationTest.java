package com.running.studio.club;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.TestDatabase;
import com.running.studio.config.DatabasePathInitializer;
import java.nio.file.Path;
import java.time.Instant;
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

/** 跑友共享详情复用本人详情形状：详细/心率/动态/GPS 开关组合脱敏。 */
@SpringBootTest @ActiveProfiles("test") @ContextConfiguration(initializers=DatabasePathInitializer.class)
class SharedActivityDetailIntegrationTest {
    static final Path DIRECTORY = TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values) {
        values.add("studio.data-directory", () -> DIRECTORY.toString().replace('\\', '/'));
        values.add("spring.datasource.password", () -> "isolated-shared-detail-tests");
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired SharedActivityDetailService shared;
    @Autowired ClubService club;
    @Autowired PasswordEncoder passwords;

    @BeforeEach void clean() {
        for (String table : List.of("running_activity_route", "running_activity_visibility",
                "running_data_sharing", "running_activity", "user_profile"))
            jdbc.update("DELETE FROM " + table);
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 2,'shared-other','晨跑者' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=2)");
        for (long id : List.of(1L, 2L))
            jdbc.update("UPDATE sys_user SET password_hash=?,enabled=TRUE,role='USER',permissions_custom=FALSE WHERE id=?",
                    passwords.encode("shared-password"), id);
        jdbc.update("UPDATE sys_user SET nickname='晨跑者' WHERE id=2");
        club.ensureRunnerCode(1L); club.ensureRunnerCode(2L);
        jdbc.update("""
                INSERT INTO running_activity(id,user_id,provider_code,external_activity_id,sport_type,activity_name,
                  start_time,distance_m,duration_s,moving_duration_s,average_heart_rate,max_heart_rate,
                  average_cadence,total_ascent,calories,vo2max,notes,route_status,created_at,updated_at)
                VALUES(41,2,'FIT_FILE','shared-41','OUTDOOR_RUN','晨跑',?,10000,3000,2950,150,175,176,80,600,48.5,
                  '私人备注','AVAILABLE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, java.sql.Timestamp.from(Instant.now()));
        jdbc.update("""
                INSERT INTO running_activity_route(activity_id,user_id,status,payload_json,point_count,fetched_at)
                VALUES(41,2,'AVAILABLE',?,2,CURRENT_TIMESTAMP)
                """, "{\"status\":\"AVAILABLE\",\"message\":\"ok\",\"coordinateSystem\":\"WGS84\","
                        + "\"segments\":[[{\"latitude\":31.2,\"longitude\":121.4},{\"latitude\":31.21,\"longitude\":121.41}]],"
                        + "\"pointCount\":2,\"fetchedAt\":null,\"retryAfter\":null}");
    }

    void sharing(boolean detail, boolean hr, boolean dyn, boolean gps) {
        jdbc.update("DELETE FROM running_data_sharing WHERE user_id=2");
        jdbc.update("INSERT INTO running_data_sharing(user_id,share_activity,share_detail,share_heart_rate,"
                + "share_running_dynamics,share_gps,share_history_days) VALUES(2,TRUE,?,?,?,?,0)",
                detail, hr, dyn, gps);
    }

    @Test void detailOffGivesBasicOnly() {
        sharing(false, true, true, false);
        var full = shared.fullDetail(1L, 2L, 41L);
        assertFalse(full.sharing().detail());
        assertEquals(10000, full.activity().distanceM().longValue());
        assertEquals(150, full.activity().averageHeartRate());
        assertNull(full.activity().vo2max());
        assertNull(full.activity().notes());
        assertFalse(full.activity().editable());
        assertNull(full.providerDetail());
        assertNull(full.samples());
        assertEquals("NOT_SHARED", full.route().status());
        assertTrue(full.route().segments().isEmpty());
    }

    @Test void detailOnScrubsHeartDynamicsGps() {
        sharing(true, false, false, false);
        var full = shared.fullDetail(1L, 2L, 41L);
        assertNull(full.activity().averageHeartRate());
        assertNull(full.activity().maxHeartRate());
        assertNull(full.ownerMaxHeartRate());
        assertNull(full.ownerRestingHeartRate());
        assertNull(full.activity().averageCadence());
        assertNotNull(full.activity().vo2max());
        assertNotNull(full.samples());
        assertNull(full.samples().maxHeartRate());
        assertTrue(full.route().segments().isEmpty());
        String provider = full.providerDetail() == null ? "" : full.providerDetail().toString().toLowerCase();
        assertFalse(provider.contains("heartrate"));
        assertFalse(provider.contains("cadence"));
        assertFalse(provider.contains("fiturls"));
    }

    @Test void allOpenMatchesOwnDetail() {
        jdbc.update("UPDATE user_profile SET max_heart_rate=186,resting_heart_rate=52 WHERE user_id=2");
        sharing(true, true, true, true);
        var full = shared.fullDetail(1L, 2L, 41L);
        assertEquals(150, full.activity().averageHeartRate());
        assertEquals(176, full.activity().averageCadence());
        // 跑步分区用记录主人自己的最大/静息心率
        assertEquals(186, full.ownerMaxHeartRate());
        assertEquals(52, full.ownerRestingHeartRate());
        assertEquals(1, full.route().segments().size());
        assertEquals(2, full.route().segments().get(0).size());
        // 本人查看不受共享开关影响
        sharing(false, false, false, false);
        var self = shared.fullDetail(2L, 2L, 41L);
        assertTrue(self.self());
        assertEquals(150, self.activity().averageHeartRate());
        assertEquals(1, self.route().segments().size());
    }

    @Test void shareActivityOffRejected() {
        jdbc.update("INSERT INTO running_data_sharing(user_id,share_activity,share_detail) VALUES(2,FALSE,TRUE)");
        assertThrows(Exception.class, () -> shared.fullDetail(1L, 2L, 41L));
    }
}
