package com.running.studio.club;

import com.running.studio.common.ApiException;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 跑团中心 Batch 002：跑友唯一编码、跑友资料/搜索、数据共享设置基础能力。
 * 编码存 user_profile.runner_code（唯一索引），自动生成、不可修改；
 * 跑量只统计未删除的跑步类运动（与数据分析口径一致）。
 */
@Service
public class ClubService {
    /** shareHistoryDays：历史共享范围天数，3/7/30/90/180/365，0=全部，默认30；shareHistory 为兼容旧客户端的布尔位。 */
    public record Sharing(@NotNull Boolean shareActivity, @NotNull Boolean shareDetail,
                          @NotNull Boolean shareHeartRate, @NotNull Boolean shareRunningDynamics,
                          @NotNull Boolean shareGps, @NotNull Boolean shareHistory, Integer shareHistoryDays,
                          Boolean homepageVisible, String gpsDisplayMode) {
        public Sharing(Boolean a, Boolean d, Boolean h, Boolean dyn, Boolean gps, Boolean history) {
            this(a, d, h, dyn, gps, history, null, null, null);
        }
        public Sharing(Boolean a, Boolean d, Boolean h, Boolean dyn, Boolean gps, Boolean history, Integer days) {
            this(a, d, h, dyn, gps, history, days, null, null);
        }
        public Sharing(Boolean a, Boolean d, Boolean h, Boolean dyn, Boolean gps, Boolean history, Integer days, Boolean home) {
            this(a, d, h, dyn, gps, history, days, home, null);
        }
    }
    public static final java.util.Set<String> GPS_DISPLAY_MODES = java.util.Set.of("DEFAULT", "ROUTE_ONLY", "WITH_MAP");
    public static final java.util.Set<Integer> HISTORY_DAY_OPTIONS = java.util.Set.of(0, 3, 7, 30, 90, 180, 365);
    public record Me(String userId, String nickname, String avatar, String runnerCode,
                     BigDecimal last30DistanceM, BigDecimal totalDistanceM,
                     long joinedClubCount, long createdClubCount, Sharing sharing) {}
    public record Runner(String userId, String nickname, String avatar, String runnerCode,
                         BigDecimal last30DistanceM, long clubCount, boolean self) {}

    private static final String RUN_TYPES = "('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')";
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    public ClubService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private void requireUser(Long user) {
        var rows = jdbc.queryForList("SELECT role,enabled FROM sys_user WHERE id=?", user);
        if (rows.isEmpty() || !com.running.studio.common.DbValues.bool(rows.get(0).get("enabled")) || !"USER".equals(rows.get(0).get("role")))
            throw new ApiException(403, "当前账号不能使用跑团中心");
    }

    private String newCode() {
        byte[] bytes = new byte[4];
        random.nextBytes(bytes);
        return "PC-" + HexFormat.of().withUpperCase().formatHex(bytes);
    }

    /** 确保用户拥有跑友编码：已生成则原样返回（不可改），未生成则随机生成，唯一冲突自动重试。 */
    @Transactional
    public String ensureRunnerCode(Long user) {
        requireUser(user);
        try {
            jdbc.update("INSERT IGNORE INTO user_profile(user_id) VALUES(?)", user);
        } catch (DuplicateKeyException ignored) { /* 并发建档，行已存在 */ }
        for (int attempt = 0; attempt < 20; attempt++) {
            String existing = jdbc.queryForObject("SELECT runner_code FROM user_profile WHERE user_id=?", String.class, user);
            if (existing != null) return existing;
            String code = newCode();
            try {
                int changed = jdbc.update("UPDATE user_profile SET runner_code=?,runner_code_created_at=CURRENT_TIMESTAMP WHERE user_id=? AND runner_code IS NULL", code, user);
                if (changed == 1) return code;
            } catch (DuplicateKeyException collision) {
                // 编码撞上他人唯一索引，换一个重试；本用户编码仍为空。
            }
        }
        throw new ApiException(503, "跑友编码生成失败，请稍后重试");
    }

    /** 启动时给存量普通用户回填编码，保证可被搜索；已有编码不动。 */
    public int backfillRunnerCodes() {
        int created = 0;
        for (Long user : jdbc.queryForList("SELECT id FROM sys_user WHERE role='USER' AND enabled=TRUE ORDER BY id", Long.class)) {
            var rows = jdbc.queryForList("SELECT runner_code FROM user_profile WHERE user_id=?", user);
            if (rows.isEmpty() || rows.get(0).get("runner_code") == null) created++;
            ensureRunnerCode(user);
        }
        return created;
    }

    private BigDecimal distance(Long user, Instant from) {
        String sql = "SELECT COALESCE(SUM(distance_m),0) FROM running_activity WHERE user_id=? AND deleted=FALSE AND sport_type IN " + RUN_TYPES
                + (from == null ? "" : " AND start_time>=?");
        BigDecimal value = from == null
                ? jdbc.queryForObject(sql, BigDecimal.class, user)
                : jdbc.queryForObject(sql, BigDecimal.class, user, Timestamp.from(from));
        return value == null ? BigDecimal.ZERO : value;
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    public Me me(Long user) {
        String code = ensureRunnerCode(user);
        var account = jdbc.queryForMap("SELECT u.nickname,p.avatar FROM sys_user u LEFT JOIN user_profile p ON p.user_id=u.id WHERE u.id=?", user);
        Instant from = Instant.now().minus(Duration.ofDays(30));
        return new Me(user.toString(), String.valueOf(account.get("nickname")), (String) account.get("avatar"), code,
                distance(user, from), distance(user, null),
                count("SELECT COUNT(*) FROM running_club_member WHERE user_id=? AND status='ACTIVE'", user),
                count("SELECT COUNT(*) FROM running_club WHERE owner_user_id=? AND status='ACTIVE' AND deleted=FALSE", user),
                sharing(user));
    }

    /** 按跑友编码（精确、不分大小写）或昵称（模糊）搜索；只返回公开字段。 */
    public List<Runner> search(Long user, String keyword) {
        requireUser(user);
        String term = keyword == null ? "" : keyword.trim();
        if (term.isEmpty() || term.length() > 100 || term.chars().anyMatch(Character::isISOControl))
            throw new ApiException(400, "请输入跑友编码或昵称");
        String like = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        Timestamp from = Timestamp.from(Instant.now().minus(Duration.ofDays(30)));
        return jdbc.query("""
                SELECT u.id,u.nickname,p.avatar,p.runner_code,
                  (SELECT COALESCE(SUM(a.distance_m),0) FROM running_activity a
                     LEFT JOIN running_data_sharing s ON s.user_id=a.user_id
                     WHERE a.user_id=u.id AND a.deleted=FALSE
                     AND (a.user_id=? OR (COALESCE(s.share_activity,TRUE)=TRUE
                       AND NOT EXISTS(SELECT 1 FROM running_activity_visibility vis WHERE vis.activity_id=a.id AND vis.hidden=TRUE)))
                     AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN') AND a.start_time>=?) AS last30,
                  (SELECT COUNT(*) FROM running_club_member m WHERE m.user_id=u.id AND m.status='ACTIVE') AS clubs
                FROM sys_user u JOIN user_profile p ON p.user_id=u.id
                WHERE u.role='USER' AND u.enabled=TRUE AND p.runner_code IS NOT NULL
                  AND (p.runner_code=? OR u.nickname LIKE ? ESCAPE '\\\\')
                ORDER BY CASE WHEN p.runner_code=? THEN 0 ELSE 1 END,u.id LIMIT 20
                """, (row, index) -> new Runner(String.valueOf(row.getLong("id")), row.getString("nickname"),
                        row.getString("avatar"), row.getString("runner_code"), row.getBigDecimal("last30"),
                        row.getLong("clubs"), row.getLong("id") == user),
                user, from, term.toUpperCase(Locale.ROOT), like, term.toUpperCase(Locale.ROOT));
    }

    /** 读取共享设置；首次访问按默认值建行（真人基础共享、GPS 隐藏；AI 用户 GPS 开启、纯轨迹）。 */
    @Transactional
    public Sharing sharing(Long user) {
        requireUser(user);
        try {
            // 仅首次建行时按 AI/真人给初始默认，已有设置行不覆盖（AI 自行修改后尊重其设置）。
            jdbc.update("INSERT IGNORE INTO running_data_sharing(user_id,share_activity,share_detail,share_heart_rate,share_running_dynamics,share_gps,share_history,share_history_days,gps_display_mode) "
                    + "SELECT id,TRUE,is_ai,is_ai,is_ai,is_ai,TRUE,30,CASE WHEN is_ai THEN 'ROUTE_ONLY' ELSE 'DEFAULT' END FROM sys_user WHERE id=?", user);
        } catch (DuplicateKeyException ignored) { /* 并发建行 */ }
        return jdbc.queryForObject("SELECT share_activity,share_detail,share_heart_rate,share_running_dynamics,share_gps,share_history,COALESCE(share_history_days,30),COALESCE(homepage_visible,TRUE),COALESCE(gps_display_mode,'DEFAULT') FROM running_data_sharing WHERE user_id=?",
                (row, index) -> new Sharing(row.getBoolean(1), row.getBoolean(2), row.getBoolean(3), row.getBoolean(4), row.getBoolean(5), row.getBoolean(6), row.getInt(7), row.getBoolean(8), row.getString(9)), user);
    }

    @Transactional
    public Sharing updateSharing(Long user, Sharing input) {
        Sharing current = sharing(user);
        // 旧客户端不传天数时保持当前范围（新用户默认30天），不能因布尔位 shareHistory=true 翻成全部历史。
        int days = input.shareHistoryDays() == null
                ? (current.shareHistoryDays() == null ? 30 : current.shareHistoryDays()) : input.shareHistoryDays();
        if (!HISTORY_DAY_OPTIONS.contains(days))
            throw new ApiException(400, "历史共享范围只能选择 3天、7天、30天、90天、半年、1年或全部");
        // 旧客户端不传 homepageVisible 时保持当前值（默认开启）。
        boolean homepageVisible = input.homepageVisible() == null
                ? !Boolean.FALSE.equals(current.homepageVisible()) : input.homepageVisible();
        // GPS 显示形式：旧客户端不传保持当前值（默认跟随后台）。
        String gpsMode = input.gpsDisplayMode() == null
                ? (current.gpsDisplayMode() == null ? "DEFAULT" : current.gpsDisplayMode()) : input.gpsDisplayMode();
        if (!GPS_DISPLAY_MODES.contains(gpsMode))
            throw new ApiException(400, "GPS 显示形式只能选择跟随后台默认、纯轨迹或带地图");
        jdbc.update("UPDATE running_data_sharing SET share_activity=?,share_detail=?,share_heart_rate=?,share_running_dynamics=?,share_gps=?,share_history=TRUE,share_history_days=?,homepage_visible=?,gps_display_mode=?,updated_at=CURRENT_TIMESTAMP WHERE user_id=?",
                input.shareActivity(), input.shareDetail(), input.shareHeartRate(), input.shareRunningDynamics(), input.shareGps(), days, homepageVisible, gpsMode, user);
        return sharing(user);
    }
}
