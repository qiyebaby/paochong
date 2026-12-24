package com.running.studio.ranking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 全站跑步排行榜：面向全平台普通用户，只公开昵称、头像、跑友编码。
 * 统计口径与跑团共享一致：关闭基础共享（share_activity=FALSE）的用户不进公开榜，
 * 单次隐藏记录不计入；只统计有效跑步记录。自然周/月/年按 Asia/Shanghai。
 * 跑量榜：WEEK/MONTH/YEAR/TOTAL；成绩榜：BEST5K/BEST10K/BEST_HALF/BEST_FULL
 * （取距离达标的真实记录按平均配速折算最佳用时，无达标记录不上榜）。
 * 排名变化与上一周期对比（累计榜无上一周期，为 null）。
 */
@Service
public class GlobalRankingService {
    public record Row(int rank, String userId, String nickname, String avatar, String runnerCode, boolean self,
                      long runCount, BigDecimal totalDistanceM, BigDecimal averagePaceSeconds,
                      BigDecimal longestDistanceM, Long bestSeconds, Integer rankChange) {}
    public record MyRank(String nickname, String avatar, Integer rank, long runCount,
                         BigDecimal totalDistanceM, Long bestSeconds,
                         BigDecimal gapDistanceM, Long gapSeconds) {}
    public record Board(String board, Instant from, Instant to, Instant updatedAt,
                        long participantCount, List<Row> rows, MyRank mine) {}
    public record ProfileActivity(String activityId, String activityName, String sportType, Instant startTime,
                                  BigDecimal distanceM, Integer durationS, Integer averageHeartRate,
                                  Integer averageCadence, boolean hidden, boolean detailAvailable) {}
    /** 公开资料：昵称/头像/编码/签名始终可见；统计与记录仅在对方开启基础共享（或本人）时返回。 */
    public record RunnerProfile(String userId, String nickname, String avatar, String runnerCode, String signature,
                                boolean self, boolean shareActivity, boolean detailAvailable,
                                BigDecimal last30DistanceM, BigDecimal totalDistanceM, Long runCount,
                                List<ProfileActivity> activities) {}
    public record Point(double latitude, double longitude) {}
    public record RunnerActivityDetail(String activityId, String userId, String nickname, String avatar,
                                       String activityName, String sportType, Instant startTime, BigDecimal distanceM,
                                       Integer durationS, Integer movingDurationS, Integer averageHeartRate,
                                       Integer maxHeartRate, Integer averageCadence, BigDecimal totalAscent,
                                       BigDecimal calories, BigDecimal vo2max, boolean gpsShared,
                                       List<List<Point>> routeSegments) {}

    private record User(long id, String nickname, String runnerCode) {}
    private record Stat(User user, long count, BigDecimal total, BigDecimal pace,
                        BigDecimal longest, Long best) {}

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Map<String, Double> BEST_TARGETS = Map.of(
            "BEST5K", 5000.0, "BEST10K", 10000.0, "BEST_HALF", 21097.5, "BEST_FULL", 42195.0);
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public GlobalRankingService(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc = jdbc; this.json = json; }

    private List<User> publicUsers() {
        // 头像 LONGTEXT 不随全量用户拉取，只在榜单定稿后按前 20 名批量取（见 avatars）。
        return jdbc.query("""
                SELECT u.id,u.nickname,p.runner_code
                FROM sys_user u
                LEFT JOIN user_profile p ON p.user_id=u.id
                LEFT JOIN running_data_sharing s ON s.user_id=u.id
                WHERE u.role='USER' AND u.enabled=TRUE AND COALESCE(s.share_activity,TRUE)=TRUE
                """, (r, i) -> new User(r.getLong("id"), r.getString("nickname"),
                r.getString("runner_code")));
    }

    private Map<Long, String> avatars(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        String marks = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        Map<Long, String> result = new HashMap<>();
        jdbc.query("SELECT user_id,avatar FROM user_profile WHERE user_id IN (" + marks + ")",
                (r, i) -> { result.put(r.getLong("user_id"), r.getString("avatar")); return null; },
                ids.toArray());
        return result;
    }

    /**
     * 榜单统计在 SQL 内按 user_id 聚合，只回每人一行；旧写法把周期内全平台活动
     * （TOTAL/成绩榜为全历史）逐行拉进内存再算，当前期+上一期各一遍。
     * best 与旧内存口径一致：距离达标记录按配速折算，FLOOR(x+0.5) 等价 Math.round（正数）。
     */
    private Map<Long, Stat> aggregate(String board, Instant from, Instant to, Map<Long, User> users) {
        Double target = BEST_TARGETS.get(board);
        StringBuilder sql = new StringBuilder("""
                SELECT a.user_id,COUNT(*) AS cnt,
                  COALESCE(SUM(a.distance_m),0) AS total,MAX(a.distance_m) AS longest,
                  COALESCE(SUM(CASE WHEN a.distance_m>0 AND a.duration_s>0 THEN a.distance_m END),0) AS pace_distance,
                  COALESCE(SUM(CASE WHEN a.distance_m>0 AND a.duration_s>0 THEN a.duration_s END),0) AS pace_duration,
                  MIN(CASE WHEN ? IS NOT NULL AND a.distance_m>=? AND a.duration_s>0
                           THEN FLOOR(a.duration_s*?/a.distance_m+0.5) END) AS best
                FROM running_activity a
                JOIN sys_user u ON u.id=a.user_id AND u.role='USER' AND u.enabled=TRUE
                LEFT JOIN running_data_sharing s ON s.user_id=a.user_id
                LEFT JOIN running_activity_visibility v ON v.activity_id=a.id
                WHERE a.deleted=FALSE AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')
                  AND COALESCE(s.share_activity,TRUE)=TRUE AND COALESCE(v.hidden,FALSE)=FALSE
                """);
        List<Object> args = new ArrayList<>(java.util.Arrays.asList(target, target, target));
        if (from != null) { sql.append(" AND a.start_time>=?"); args.add(Timestamp.from(from)); }
        if (to != null) { sql.append(" AND a.start_time<?"); args.add(Timestamp.from(to)); }
        sql.append(" GROUP BY a.user_id");
        Map<Long, Stat> result = new HashMap<>();
        jdbc.query(sql.toString(), (r, i) -> {
            long userId = r.getLong("user_id");
            User user = users.get(userId);
            if (user == null) return null;
            BigDecimal total = r.getBigDecimal("total");
            if (total == null || total.signum() <= 0) return null;
            BigDecimal paceDistance = r.getBigDecimal("pace_distance");
            long paceDuration = r.getLong("pace_duration");
            BigDecimal pace = paceDistance == null || paceDistance.signum() == 0 || paceDuration == 0 ? null
                    : BigDecimal.valueOf(paceDuration).multiply(BigDecimal.valueOf(1000))
                            .divide(paceDistance, 1, RoundingMode.HALF_UP);
            Object bestValue = r.getObject("best");
            Long best = target == null || bestValue == null ? null : ((Number) bestValue).longValue();
            if (target != null && best == null) return null;
            result.put(userId, new Stat(user, r.getLong("cnt"), total, pace,
                    r.getBigDecimal("longest"), best));
            return null;
        }, args.toArray());
        return result;
    }

    private List<Stat> stats(String board, Instant from, Instant to, List<User> users) {
        Map<Long, User> byId = new HashMap<>();
        users.forEach(u -> byId.put(u.id(), u));
        List<Stat> result = new ArrayList<>(aggregate(board, from, to, byId).values());
        boolean performance = BEST_TARGETS.containsKey(board);
        Comparator<Stat> comparator = performance
                ? Comparator.comparing(Stat::best).thenComparing(Stat::total, Comparator.reverseOrder())
                : Comparator.comparing(Stat::total, Comparator.reverseOrder())
                        .thenComparing(Comparator.comparingLong(Stat::count).reversed());
        result.sort(comparator.thenComparing(s -> s.user().nickname()));
        return result;
    }

    private static Map<Long, Integer> ranks(List<Stat> stats, boolean performance) {
        Map<Long, Integer> result = new HashMap<>();
        for (int i = 0; i < stats.size(); i++) {
            int rank = i + 1;
            if (i > 0) {
                Stat prev = stats.get(i - 1), cur = stats.get(i);
                boolean same = performance ? Objects.equals(prev.best(), cur.best())
                        : prev.total().compareTo(cur.total()) == 0;
                if (same) rank = result.get(prev.user().id());
            }
            result.put(stats.get(i).user().id(), rank);
        }
        return result;
    }

    private Instant[] range(String board, int shift) {
        LocalDate today = LocalDate.now(ZONE);
        return switch (board) {
            case "WEEK" -> {
                LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(shift);
                yield new Instant[]{monday.atStartOfDay(ZONE).toInstant(),
                        monday.plusWeeks(1).atStartOfDay(ZONE).toInstant()};
            }
            case "MONTH" -> {
                LocalDate first = today.withDayOfMonth(1).plusMonths(shift);
                yield new Instant[]{first.atStartOfDay(ZONE).toInstant(),
                        first.plusMonths(1).atStartOfDay(ZONE).toInstant()};
            }
            case "YEAR" -> {
                LocalDate first = today.withDayOfYear(1).plusYears(shift);
                yield new Instant[]{first.atStartOfDay(ZONE).toInstant(),
                        first.plusYears(1).atStartOfDay(ZONE).toInstant()};
            }
            default -> new Instant[]{null, null};
        };
    }

    public Board board(Long viewer, String boardInput) {
        String board = boardInput == null ? "MONTH" : boardInput.toUpperCase();
        if (!List.of("WEEK", "MONTH", "YEAR", "TOTAL",
                "BEST5K", "BEST10K", "BEST_HALF", "BEST_FULL").contains(board))
            throw new ApiException(400, "排行榜类型不正确");
        boolean performance = BEST_TARGETS.containsKey(board);
        Instant[] current = range(board, 0);
        List<User> users = publicUsers();
        List<Stat> stats = stats(board, current[0], current[1], users);
        Map<Long, Integer> rankMap = ranks(stats, performance);
        Map<Long, Integer> previousRanks = Map.of();
        if (List.of("WEEK", "MONTH", "YEAR").contains(board)) {
            Instant[] previous = range(board, -1);
            previousRanks = ranks(stats(board, previous[0], previous[1], users), performance);
        } else if (performance) {
            // 成绩榜排名变化：与上月末累计最佳对比（只算上月之前记录）
            Instant cutoff = LocalDate.now(ZONE).withDayOfMonth(1).atStartOfDay(ZONE).toInstant();
            previousRanks = ranks(stats(board, null, cutoff, users), true);
        }
        List<Stat> top = stats.subList(0, Math.min(20, stats.size()));
        Map<Long, String> avatarMap = avatars(top.stream().map(s -> s.user().id()).toList());
        List<Row> rows = new ArrayList<>();
        for (Stat s : top) {
            int rank = rankMap.get(s.user().id());
            Integer previous = previousRanks.get(s.user().id());
            rows.add(new Row(rank, String.valueOf(s.user().id()), s.user().nickname(), avatarMap.get(s.user().id()), s.user().runnerCode(),
                    s.user().id() == viewer, s.count(), s.total(), s.pace(), s.longest(), s.best(),
                    previous == null ? null : previous - rank));
        }
        MyRank mine = myRank(viewer, stats, rankMap, performance);
        return new Board(board, current[0], current[1], Instant.now(), stats.size(), rows, mine);
    }


    private Map<String, Object> profileRow(long target) {
        var rows = jdbc.queryForList("""
                SELECT u.id,u.nickname,p.avatar,p.runner_code,p.signature,
                  COALESCE(s.share_activity,TRUE) AS share_activity,
                  COALESCE(s.share_detail,FALSE) AS share_detail,
                  COALESCE(s.share_heart_rate,FALSE) AS share_hr,
                  COALESCE(s.share_running_dynamics,FALSE) AS share_dyn,
                  COALESCE(s.share_gps,FALSE) AS share_gps,COALESCE(s.share_history_days,30) AS share_history_days,
                  COALESCE(s.homepage_visible,TRUE) AS homepage_visible
                FROM sys_user u
                LEFT JOIN user_profile p ON p.user_id=u.id
                LEFT JOIN running_data_sharing s ON s.user_id=u.id
                WHERE u.id=? AND u.role='USER' AND u.enabled=TRUE
                """, target);
        if (rows.isEmpty()) throw new ApiException(404, "跑友不存在");
        return rows.get(0);
    }

    /** 榜单跑友公开资料；未开放基础共享时只返回公开资料，不返回统计与运动记录。 */
    public RunnerProfile profile(Long viewer, long target) {
        var r = profileRow(target);
        boolean self = viewer == target;
        // 主页关闭时榜单点开也只剩公开资料，不展示统计与记录。
        boolean homepageOpen = self || com.running.studio.common.DbValues.bool(r.get("homepage_visible"));
        boolean share = homepageOpen && (self || com.running.studio.common.DbValues.bool(r.get("share_activity")));
        boolean detail = homepageOpen && (self || com.running.studio.common.DbValues.bool(r.get("share_detail")));
        BigDecimal last30 = null, total = null;
        Long count = null;
        List<ProfileActivity> activities = List.of();
        if (share) {
            Instant since = Instant.now().minusSeconds(30L * 24 * 3600);
            int historyDays = ((Number) r.get("share_history_days")).intValue();
            Timestamp historyCutoff = !self && historyDays > 0
                    ? Timestamp.from(Instant.now().minusSeconds(historyDays * 24L * 3600)) : Timestamp.from(Instant.EPOCH);
            var sums = jdbc.queryForList("""
                    SELECT COALESCE(SUM(CASE WHEN a.start_time>=? THEN a.distance_m END),0) AS last30,
                           COALESCE(SUM(a.distance_m),0) AS total,COUNT(*) AS cnt
                    FROM running_activity a
                    LEFT JOIN running_activity_visibility v ON v.activity_id=a.id
                    WHERE a.user_id=? AND a.deleted=FALSE
                      AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')
                      AND (? OR COALESCE(v.hidden,FALSE)=FALSE) AND a.start_time>=?
                    """, Timestamp.from(since), target, self, historyCutoff);
            last30 = com.running.studio.common.DbValues.decimal(sums.get(0).get("last30"));
            total = com.running.studio.common.DbValues.decimal(sums.get(0).get("total"));
            count = ((Number) sums.get(0).get("cnt")).longValue();
            boolean hr = self || com.running.studio.common.DbValues.bool(r.get("share_hr"));
            boolean dyn = self || com.running.studio.common.DbValues.bool(r.get("share_dyn"));
            activities = jdbc.query("""
                    SELECT a.id,a.activity_name,a.sport_type,a.start_time,a.distance_m,a.duration_s,
                      a.average_heart_rate,a.average_cadence,COALESCE(v.hidden,FALSE) AS hidden
                    FROM running_activity a
                    LEFT JOIN running_activity_visibility v ON v.activity_id=a.id
                    WHERE a.user_id=? AND a.deleted=FALSE
                      AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')
                      AND (? OR COALESCE(v.hidden,FALSE)=FALSE) AND a.start_time>=?
                    ORDER BY a.start_time DESC,a.id DESC LIMIT 20
                    """, (row, i) -> new ProfileActivity(String.valueOf(row.getLong("id")),
                            row.getString("activity_name"), row.getString("sport_type"),
                            row.getTimestamp("start_time").toInstant(), row.getBigDecimal("distance_m"),
                            com.running.studio.common.DbValues.integer(row.getObject("duration_s")),
                            hr ? com.running.studio.common.DbValues.integer(row.getObject("average_heart_rate")) : null,
                            dyn ? com.running.studio.common.DbValues.integer(row.getObject("average_cadence")) : null,
                            row.getBoolean("hidden"), detail), target, self, historyCutoff);
        }
        return new RunnerProfile(String.valueOf(target), (String) r.get("nickname"), (String) r.get("avatar"),
                (String) r.get("runner_code"), (String) r.get("signature"), self,
                com.running.studio.common.DbValues.bool(r.get("share_activity")), detail, last30, total, count, activities);
    }

    /** 跑友单次运动详情：需对方同时开启基础共享与详情共享（本人除外），GPS/心率/动态按各自开关脱敏。 */
    public RunnerActivityDetail activityDetail(Long viewer, long target, long activityId) {
        var profile = profileRow(target);
        boolean self = viewer == target;
        if (!self && !com.running.studio.common.DbValues.bool(profile.get("homepage_visible")))
            throw new ApiException(403, "该跑友已关闭跑友主页");
        if (!self && !com.running.studio.common.DbValues.bool(profile.get("share_activity")))
            throw new ApiException(403, "该跑友未开放运动记录查看");
        if (!self && !com.running.studio.common.DbValues.bool(profile.get("share_detail")))
            throw new ApiException(403, "该跑友未开放运动详情查看");
        var rows = jdbc.queryForList("""
                SELECT a.*,COALESCE(v.hidden,FALSE) AS hidden
                FROM running_activity a
                LEFT JOIN running_activity_visibility v ON v.activity_id=a.id
                WHERE a.id=? AND a.user_id=? AND a.deleted=FALSE
                  AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')
                """, activityId, target);
        if (rows.isEmpty()) throw new ApiException(404, "运动记录不存在");
        var r = rows.get(0);
        if (!self && com.running.studio.common.DbValues.bool(r.get("hidden")))
            throw new ApiException(403, "该跑友未共享这条运动记录");
        int historyDays = ((Number) profile.get("share_history_days")).intValue();
        if (!self && historyDays > 0 && com.running.studio.common.DbValues.instant(r.get("start_time"))
                .isBefore(Instant.now().minusSeconds(historyDays * 24L * 3600)))
            throw new ApiException(403, "该记录不在该跑友的历史共享范围内");
        boolean hr = self || com.running.studio.common.DbValues.bool(profile.get("share_hr"));
        boolean dyn = self || com.running.studio.common.DbValues.bool(profile.get("share_dyn"));
        boolean gps = self || com.running.studio.common.DbValues.bool(profile.get("share_gps"));
        return new RunnerActivityDetail(String.valueOf(activityId), String.valueOf(target),
                (String) profile.get("nickname"), (String) profile.get("avatar"),
                (String) r.get("activity_name"), (String) r.get("sport_type"),
                com.running.studio.common.DbValues.instant(r.get("start_time")), com.running.studio.common.DbValues.decimal(r.get("distance_m")),
                com.running.studio.common.DbValues.integer(r.get("duration_s")), com.running.studio.common.DbValues.integer(r.get("moving_duration_s")),
                hr ? com.running.studio.common.DbValues.integer(r.get("average_heart_rate")) : null,
                hr ? com.running.studio.common.DbValues.integer(r.get("max_heart_rate")) : null,
                dyn ? com.running.studio.common.DbValues.integer(r.get("average_cadence")) : null,
                com.running.studio.common.DbValues.decimal(r.get("total_ascent")), com.running.studio.common.DbValues.decimal(r.get("calories")),
                com.running.studio.common.DbValues.decimal(r.get("vo2max")), gps, gps ? route(activityId, target) : List.of());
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

    private MyRank myRank(Long viewer, List<Stat> stats, Map<Long, Integer> rankMap, boolean performance) {
        var me = jdbc.queryForList("""
                SELECT u.nickname,p.avatar FROM sys_user u
                LEFT JOIN user_profile p ON p.user_id=u.id WHERE u.id=?
                """, viewer);
        String nickname = me.isEmpty() ? "" : String.valueOf(me.get(0).get("nickname"));
        String avatar = me.isEmpty() ? null : (String) me.get(0).get("avatar");
        for (int i = 0; i < stats.size(); i++) {
            Stat s = stats.get(i);
            if (s.user().id() != viewer) continue;
            BigDecimal gapDistance = null;
            Long gapSeconds = null;
            if (i > 0) {
                Stat ahead = stats.get(i - 1);
                if (performance) gapSeconds = s.best() - ahead.best();
                else gapDistance = ahead.total().subtract(s.total());
            }
            return new MyRank(nickname, avatar, rankMap.get(viewer), s.count(), s.total(),
                    s.best(), gapDistance, gapSeconds);
        }
        return new MyRank(nickname, avatar, null, 0, BigDecimal.ZERO, null, null, null);
    }
}
