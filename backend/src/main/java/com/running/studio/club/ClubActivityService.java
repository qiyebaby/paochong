package com.running.studio.club;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 跑团中心 Batch 005：运动数据共享生效。
 * 访问规则（后端强制）：查看者必须是跑团 ACTIVE 成员；记录所有者必须是同团 ACTIVE 成员；
 * 所有者 share_activity 开启（无设置行按默认开）；历史共享范围 share_history_days 之外的记录他人不可见(0=全部)；
 * 单次隐藏的记录不对他人展示；心率/跑步动态/GPS 按对应开关脱敏，GPS 默认隐藏；
 * 详情需 share_detail 开启（本人除外）。退出/被移除后成员身份失效，立即失去访问权。
 */
@Service
public class ClubActivityService {
    public record FeedItem(String activityId, String userId, String nickname, String avatar, String runnerCode,
                           String activityName, String sportType, Instant startTime, BigDecimal distanceM,
                           Integer durationS, Integer averageHeartRate, Integer averageCadence,
                           boolean self, boolean hidden, boolean detailAvailable, boolean gpsShared) {}
    public record FeedPage(List<FeedItem> records, long total, int page, int pageSize) {}
    public record Point(double latitude, double longitude) {}
    public record ActivityDetail(String activityId, String userId, String nickname, String avatar,
                                 String activityName, String sportType, Instant startTime, BigDecimal distanceM,
                                 Integer durationS, Integer movingDurationS, Integer averageHeartRate,
                                 Integer maxHeartRate, Integer averageCadence, BigDecimal totalAscent,
                                 BigDecimal calories, BigDecimal vo2max, boolean self, boolean hidden,
                                 boolean gpsShared, List<List<Point>> routeSegments) {}
    public record HideInput(@NotNull Boolean hidden) {}
    public record HideResult(String activityId, boolean hidden, String message) {}

    private static final String RUN_TYPES = "('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')";
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ClubActivityService(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc = jdbc; this.json = json; }

    private void requireUser(Long user) {
        var rows = jdbc.queryForList("SELECT role,enabled FROM sys_user WHERE id=?", user);
        if (rows.isEmpty() || !com.running.studio.common.DbValues.bool(rows.get(0).get("enabled")) || !"USER".equals(rows.get(0).get("role")))
            throw new ApiException(403, "当前账号不能使用跑团中心");
    }

    /** 查看者必须是该跑团 ACTIVE 成员；退出/被移除后立即失去数据访问权。 */
    private String requireMember(Long user, long clubId) {
        requireUser(user);
        var club = jdbc.queryForList("SELECT id FROM running_club WHERE id=? AND status='ACTIVE' AND deleted=FALSE", clubId);
        if (club.isEmpty()) throw new ApiException(404, "跑团不存在");
        var member = jdbc.queryForList(
                "SELECT role FROM running_club_member WHERE club_id=? AND user_id=? AND status='ACTIVE'", clubId, user);
        if (member.isEmpty()) throw new ApiException(403, "只有跑团成员可以查看跑团动态");
        return String.valueOf(member.get(0).get("role"));
    }

    /** 跑团动态：成员授权共享的最近跑步记录，分页；本人隐藏的记录仅本人可见并带标记。 */
    public FeedPage feed(Long user, long clubId, int page, int pageSize) {
        ClubVisibility.require(jdbc, clubId, "feed", requireMember(user, clubId));
        int safePage = Math.min(100000, Math.max(1, page));
        int safeSize = Math.min(50, Math.max(1, pageSize));
        String where = """
                FROM running_activity a
                JOIN running_club_member m ON m.club_id=? AND m.user_id=a.user_id AND m.status='ACTIVE'
                JOIN sys_user u ON u.id=a.user_id AND u.enabled=TRUE
                LEFT JOIN user_profile p ON p.user_id=a.user_id
                LEFT JOIN running_data_sharing s ON s.user_id=a.user_id
                LEFT JOIN running_activity_visibility v ON v.activity_id=a.id
                WHERE a.deleted=FALSE AND a.sport_type IN %s
                  AND (a.user_id=? OR COALESCE(s.share_activity,TRUE)=TRUE)
                  AND (a.user_id=? OR COALESCE(v.hidden,FALSE)=FALSE)
                  AND (a.user_id=? OR (COALESCE(s.share_history_days,30)=0 OR a.start_time>=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL -COALESCE(s.share_history_days,30) DAY)))
                """.formatted(RUN_TYPES);
        Long total = jdbc.queryForObject("SELECT COUNT(*) " + where, Long.class, clubId, user, user, user);
        List<FeedItem> records = jdbc.query("""
                SELECT a.id,a.user_id,u.nickname,p.avatar,p.runner_code,a.activity_name,a.sport_type,a.start_time,
                  a.distance_m,a.duration_s,
                  CASE WHEN a.user_id=? OR COALESCE(s.share_heart_rate,FALSE)=TRUE THEN a.average_heart_rate END AS hr,
                  CASE WHEN a.user_id=? OR COALESCE(s.share_running_dynamics,FALSE)=TRUE THEN a.average_cadence END AS cadence,
                  COALESCE(v.hidden,FALSE) AS hidden,
                  (a.user_id=? OR COALESCE(s.share_detail,FALSE)=TRUE) AS detail_ok,
                  (a.user_id=? OR COALESCE(s.share_gps,FALSE)=TRUE) AS gps_ok
                """ + where + " ORDER BY a.start_time DESC,a.id DESC LIMIT ? OFFSET ?",
                (r, i) -> new FeedItem(String.valueOf(r.getLong("id")), String.valueOf(r.getLong("user_id")),
                        r.getString("nickname"), r.getString("avatar"), r.getString("runner_code"),
                        r.getString("activity_name"), r.getString("sport_type"),
                        r.getTimestamp("start_time").toInstant(), r.getBigDecimal("distance_m"),
                        com.running.studio.common.DbValues.integer(r.getObject("duration_s")), com.running.studio.common.DbValues.integer(r.getObject("hr")),
                        com.running.studio.common.DbValues.integer(r.getObject("cadence")), r.getLong("user_id") == user,
                        r.getBoolean("hidden"), r.getBoolean("detail_ok"), r.getBoolean("gps_ok")),
                user, user, user, user, clubId, user, user, user, safeSize, (long) (safePage - 1) * safeSize);
        return new FeedPage(records, total == null ? 0 : total, safePage, safeSize);
    }

    /** 成员单次运动详情：全套授权校验，GPS 未共享时不返回任何轨迹点。 */
    public ActivityDetail detail(Long user, long clubId, long activityId) {
        ClubVisibility.require(jdbc, clubId, "feed", requireMember(user, clubId));
        var rows = jdbc.queryForList("""
                SELECT a.id,a.user_id,u.nickname,p.avatar,a.activity_name,a.sport_type,a.start_time,a.distance_m,
                  a.duration_s,a.moving_duration_s,a.average_heart_rate,a.max_heart_rate,a.average_cadence,
                  a.total_ascent,a.calories,a.vo2max,
                  COALESCE(s.share_activity,TRUE) AS share_activity,COALESCE(s.share_detail,FALSE) AS share_detail,
                  COALESCE(s.share_heart_rate,FALSE) AS share_hr,COALESCE(s.share_running_dynamics,FALSE) AS share_dyn,
                  COALESCE(s.share_gps,FALSE) AS share_gps,COALESCE(s.share_history_days,30) AS share_history_days,
                  COALESCE(v.hidden,FALSE) AS hidden,m.joined_at
                FROM running_activity a
                JOIN running_club_member m ON m.club_id=? AND m.user_id=a.user_id AND m.status='ACTIVE'
                JOIN sys_user u ON u.id=a.user_id AND u.enabled=TRUE
                LEFT JOIN user_profile p ON p.user_id=a.user_id
                LEFT JOIN running_data_sharing s ON s.user_id=a.user_id
                LEFT JOIN running_activity_visibility v ON v.activity_id=a.id
                WHERE a.id=? AND a.deleted=FALSE AND a.sport_type IN %s
                """.formatted(RUN_TYPES), clubId, activityId);
        if (rows.isEmpty()) throw new ApiException(404, "运动记录不存在或不在该跑团共享范围内");
        var r = rows.get(0);
        boolean self = ((Number) r.get("user_id")).longValue() == user;
        if (!self) {
            if (!com.running.studio.common.DbValues.bool(r.get("share_activity")) || com.running.studio.common.DbValues.bool(r.get("hidden")))
                throw new ApiException(403, "该成员未共享这条运动记录");
            int historyDays = ((Number) r.get("share_history_days")).intValue();
            if (historyDays > 0 && com.running.studio.common.DbValues.instant(r.get("start_time")).isBefore(Instant.now().minus(Duration.ofDays(historyDays))))
                throw new ApiException(403, "该记录不在该成员的历史共享范围内");
            if (!com.running.studio.common.DbValues.bool(r.get("share_detail")))
                throw new ApiException(403, "该成员未开放运动详情查看");
        }
        boolean hr = self || com.running.studio.common.DbValues.bool(r.get("share_hr"));
        boolean dyn = self || com.running.studio.common.DbValues.bool(r.get("share_dyn"));
        boolean gps = self || com.running.studio.common.DbValues.bool(r.get("share_gps"));
        return new ActivityDetail(String.valueOf(((Number) r.get("id")).longValue()), String.valueOf(((Number) r.get("user_id")).longValue()),
                (String) r.get("nickname"), (String) r.get("avatar"), (String) r.get("activity_name"),
                (String) r.get("sport_type"), com.running.studio.common.DbValues.instant(r.get("start_time")), com.running.studio.common.DbValues.decimal(r.get("distance_m")),
                com.running.studio.common.DbValues.integer(r.get("duration_s")), com.running.studio.common.DbValues.integer(r.get("moving_duration_s")),
                hr ? com.running.studio.common.DbValues.integer(r.get("average_heart_rate")) : null,
                hr ? com.running.studio.common.DbValues.integer(r.get("max_heart_rate")) : null,
                dyn ? com.running.studio.common.DbValues.integer(r.get("average_cadence")) : null,
                com.running.studio.common.DbValues.decimal(r.get("total_ascent")), com.running.studio.common.DbValues.decimal(r.get("calories")), com.running.studio.common.DbValues.decimal(r.get("vo2max")),
                self, com.running.studio.common.DbValues.bool(r.get("hidden")), gps, gps ? route(activityId, ((Number) r.get("user_id")).longValue()) : List.of());
    }

    private List<List<Point>> route(long activityId, long owner) {
        var rows = jdbc.queryForList(
                "SELECT payload_json FROM running_activity_route WHERE activity_id=? AND user_id=? AND status='AVAILABLE'",
                String.class, activityId, owner);
        if (rows.isEmpty() || rows.get(0) == null) return List.of();
        try {
            JsonNode segments = json.readTree(rows.get(0)).path("segments");
            List<List<Point>> result = new ArrayList<>();
            for (JsonNode segment : segments) {
                List<Point> points = new ArrayList<>();
                for (JsonNode point : segment)
                    points.add(new Point(point.path("latitude").asDouble(), point.path("longitude").asDouble()));
                if (!points.isEmpty()) result.add(points);
            }
            return result;
        } catch (Exception e) {
            return List.of();
        }
    }

    /** 单次运动隐藏/取消隐藏：只能操作自己的记录。 */
    @Transactional
    public HideResult setHidden(Long user, long activityId, HideInput input) {
        requireUser(user);
        var rows = jdbc.queryForList("SELECT id FROM running_activity WHERE id=? AND user_id=? AND deleted=FALSE",
                activityId, user);
        if (rows.isEmpty()) throw new ApiException(404, "运动记录不存在");
        int changed = jdbc.update(
                "UPDATE running_activity_visibility SET hidden=?,updated_at=CURRENT_TIMESTAMP WHERE activity_id=? AND user_id=?",
                input.hidden(), activityId, user);
        if (changed == 0)
            jdbc.update("INSERT INTO running_activity_visibility(activity_id,user_id,hidden) VALUES(?,?,?)",
                    activityId, user, input.hidden());
        return new HideResult(String.valueOf(activityId), input.hidden(),
                input.hidden() ? "已隐藏，跑团成员将看不到这条记录" : "已取消隐藏");
    }
}
