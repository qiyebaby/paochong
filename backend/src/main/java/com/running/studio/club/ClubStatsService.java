package com.running.studio.club;

import com.running.studio.common.ApiException;
import jakarta.validation.constraints.NotEmpty;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 跑团中心 Batch 006：排行榜与数据对比。
 * 统计只用成员授权共享的有效跑步记录（与 Batch 005 动态同一口径）：
 * 他人记录需 share_activity 开、未单次隐藏、只算历史共享范围内的记录；
 * 心率需 share_heart_rate，步频/功率需 share_running_dynamics，VO2max 需 share_detail；
 * 未共享或无真实数据一律返回 null，前端显示「暂无数据」，不推测补齐。
 * 自然周（周一）/自然月按 Asia/Shanghai 计算。
 */
@Service
public class ClubStatsService {
    public record RankRow(int rank, String userId, String nickname, String avatar, String runnerCode,
                          String role, boolean self, long runCount, BigDecimal totalDistanceM,
                          Long totalDurationS, BigDecimal averagePaceSeconds, BigDecimal longestDistanceM) {}
    public record Leaderboard(String period, String metric, Instant from, Instant to, List<RankRow> rows) {}
    public record ActivityOption(String activityId, String label, Instant startTime, BigDecimal distanceM) {}
    public record ComparePerson(String userId, String nickname, String avatar, String runnerCode, boolean self,
                                String activityId, String activityLabel,
                                long runCount, BigDecimal totalDistanceM, BigDecimal averageDistanceM,
                                BigDecimal averagePaceSeconds, BigDecimal averageHeartRate,
                                BigDecimal averagePowerW, BigDecimal averageCadence, BigDecimal vo2max,
                                BigDecimal longestDistanceM, Long best5kSeconds, Long best10kSeconds,
                                Long bestHalfSeconds, Long bestFullSeconds,
                                Long totalDurationS, BigDecimal totalAscentM, BigDecimal calories,
                                List<ActivityOption> availableActivities) {}
    public record CompareResult(String type, Instant from, Instant to, List<ComparePerson> persons) {}
    public record CompareInput(@NotEmpty List<String> userIds, String type, LocalDate startDate, LocalDate endDate,
                               Map<String, String> activityIds) {}

    private record Member(long userId, String nickname, String avatar, String runnerCode, String role,
                          Timestamp joinedAt, boolean shareActivity, boolean shareDetail, boolean shareHr,
                          boolean shareDyn, int shareHistoryDays) {}
    private record Act(long id, long userId, String name, Instant start, BigDecimal distanceM, Integer durationS,
                       Integer heartRate, Integer cadence, BigDecimal vo2max, boolean hidden,
                       BigDecimal powerW, BigDecimal totalAscentM, BigDecimal calories) {}

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String RUN_TYPES = "('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')";
    private final JdbcTemplate jdbc;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final java.nio.file.Path routeRoot;

    public ClubStatsService(JdbcTemplate jdbc, com.fasterxml.jackson.databind.ObjectMapper json,
                            com.running.studio.config.StudioProperties properties) {
        this.jdbc = jdbc; this.json = json;
        this.routeRoot = properties.dataDirectory().toAbsolutePath().normalize().resolve("activity-routes");
    }

    /** 平均功率只存在采样缓存 summary 中（详情页同源），对比从同一处读取保持一致；
     *  心率/步频活动表为空时也回退采样 summary。 */
    private Map<String, Double> sampleSummary(long userId, long activityId) {
        java.nio.file.Path path = routeRoot.resolve(String.valueOf(userId)).resolve(activityId + ".samples.json");
        try {
            if (!java.nio.file.Files.isRegularFile(path) || java.nio.file.Files.size(path) > 4 * 1024 * 1024) return Map.of();
            var node = json.readTree(java.nio.file.Files.readAllBytes(path)).path("summary");
            Map<String, Double> result = new HashMap<>();
            node.fields().forEachRemaining(e -> { if (e.getValue().isNumber()) result.put(e.getKey(), e.getValue().asDouble()); });
            return result;
        } catch (Exception e) { return Map.of(); }
    }

    private String requireMember(Long user, long clubId) {
        var rows = jdbc.queryForList("SELECT role,enabled FROM sys_user WHERE id=?", user);
        if (rows.isEmpty() || !com.running.studio.common.DbValues.bool(rows.get(0).get("enabled")) || !"USER".equals(rows.get(0).get("role")))
            throw new ApiException(403, "当前账号不能使用跑团中心");
        var club = jdbc.queryForList("SELECT id FROM running_club WHERE id=? AND status='ACTIVE' AND deleted=FALSE", clubId);
        if (club.isEmpty()) throw new ApiException(404, "跑团不存在");
        var member = jdbc.queryForList(
                "SELECT role FROM running_club_member WHERE club_id=? AND user_id=? AND status='ACTIVE'", clubId, user);
        if (member.isEmpty()) throw new ApiException(403, "只有跑团成员可以查看排行榜与数据对比");
        return String.valueOf(member.get(0).get("role"));
    }

    private List<Member> members(long clubId) {
        return jdbc.query("""
                SELECT m.user_id,u.nickname,p.avatar,p.runner_code,m.role,m.joined_at,
                  COALESCE(s.share_activity,TRUE) AS share_activity,COALESCE(s.share_detail,FALSE) AS share_detail,
                  COALESCE(s.share_heart_rate,FALSE) AS share_hr,COALESCE(s.share_running_dynamics,FALSE) AS share_dyn,
                  COALESCE(s.share_history_days,30) AS share_history_days
                FROM running_club_member m
                JOIN sys_user u ON u.id=m.user_id AND u.enabled=TRUE
                LEFT JOIN user_profile p ON p.user_id=m.user_id
                LEFT JOIN running_data_sharing s ON s.user_id=m.user_id
                WHERE m.club_id=? AND m.status='ACTIVE'
                ORDER BY CASE m.role WHEN 'OWNER' THEN 0 WHEN 'ADMIN' THEN 1 ELSE 2 END,m.joined_at,m.user_id
                """, (r, i) -> new Member(r.getLong("user_id"), r.getString("nickname"), r.getString("avatar"),
                r.getString("runner_code"), r.getString("role"), r.getTimestamp("joined_at"),
                r.getBoolean("share_activity"), r.getBoolean("share_detail"), r.getBoolean("share_hr"),
                r.getBoolean("share_dyn"), r.getInt("share_history_days")), clubId);
    }

    /** 某成员对查看者可见的共享记录（时间窗可空）；本人看自己全部记录。 */
    private List<Act> visibleActivities(Long viewer, Member member, Instant from, Instant to) {
        return visibleActivities(viewer, member, from, to, 0);
    }

    private List<Act> visibleActivities(Long viewer, Member member, Instant from, Instant to, int limit) {
        return visibleActivities(viewer, member, from, to, limit, true);
    }

    private List<Act> visibleActivities(Long viewer, Member member, Instant from, Instant to, int limit,
                                        boolean needSummary) {
        if (member.userId() != viewer && !member.shareActivity()) return List.of();
        StringBuilder sql = new StringBuilder("""
                SELECT a.id,a.user_id,a.activity_name,a.start_time,a.distance_m,a.duration_s,
                  a.average_heart_rate,a.average_cadence,a.vo2max,a.total_ascent,a.calories,COALESCE(v.hidden,FALSE) AS hidden
                FROM running_activity a
                LEFT JOIN running_activity_visibility v ON v.activity_id=a.id
                WHERE a.user_id=? AND a.deleted=FALSE AND a.sport_type IN %s
                """.formatted(RUN_TYPES));
        List<Object> args = new ArrayList<>(List.of(member.userId()));
        if (from != null) { sql.append(" AND a.start_time>=?"); args.add(Timestamp.from(from)); }
        if (to != null) { sql.append(" AND a.start_time<?"); args.add(Timestamp.from(to)); }
        if (member.userId() != viewer) {
            sql.append(" AND COALESCE(v.hidden,FALSE)=FALSE");
            if (member.shareHistoryDays() > 0) { sql.append(" AND a.start_time>=?"); args.add(Timestamp.from(Instant.now().minus(Duration.ofDays(member.shareHistoryDays())))); }
        }
        sql.append(" ORDER BY a.start_time DESC,a.id DESC");
        if (limit > 0) { sql.append(" LIMIT ?"); args.add(limit); }
        List<Act> all = jdbc.query(sql.toString(), (r, i) -> {
                    long actId = r.getLong("id");
                    Integer hr = com.running.studio.common.DbValues.integer(r.getObject("average_heart_rate"));
                    Integer cad = com.running.studio.common.DbValues.integer(r.getObject("average_cadence"));
                    // 选项列表等不需要心率/步频/功率时不读采样文件（逐行读+解析 JSON 很贵）。
                    Map<String, Double> summary = needSummary ? sampleSummary(member.userId(), actId) : Map.of();
                    if (hr == null && summary.get("averageHeartRate") != null) hr = (int) Math.round(summary.get("averageHeartRate"));
                    if (cad == null && summary.get("averageCadence") != null) cad = (int) Math.round(summary.get("averageCadence"));
                    if (cad != null && cad > 0 && cad < 120) cad = cad * 2; // 单脚步频统一为 spm
                    BigDecimal power = summary.get("averagePowerW") == null ? null
                            : BigDecimal.valueOf(summary.get("averagePowerW"));
                    return new Act(actId, r.getLong("user_id"),
                            r.getString("activity_name"), r.getTimestamp("start_time").toInstant(), r.getBigDecimal("distance_m"),
                            com.running.studio.common.DbValues.integer(r.getObject("duration_s")), hr, cad, r.getBigDecimal("vo2max"), r.getBoolean("hidden"), power,
                            r.getBigDecimal("total_ascent"), r.getBigDecimal("calories"));
                },
                args.toArray());
        return all;
    }

    private Act visibleActivitiesById(Long viewer, Member member, long activityId) {
        if (member.userId() != viewer && !member.shareActivity()) return null;
        StringBuilder sql = new StringBuilder("""
                SELECT a.id,a.user_id,a.activity_name,a.start_time,a.distance_m,a.duration_s,
                  a.average_heart_rate,a.average_cadence,a.vo2max,a.total_ascent,a.calories,COALESCE(v.hidden,FALSE) AS hidden
                FROM running_activity a
                LEFT JOIN running_activity_visibility v ON v.activity_id=a.id
                WHERE a.id=? AND a.user_id=? AND a.deleted=FALSE AND a.sport_type IN %s
                """.formatted(RUN_TYPES));
        List<Object> args = new ArrayList<>(List.of(activityId, member.userId()));
        if (member.userId() != viewer) {
            sql.append(" AND COALESCE(v.hidden,FALSE)=FALSE");
            if (member.shareHistoryDays() > 0) {
                sql.append(" AND a.start_time>=?");
                args.add(Timestamp.from(Instant.now().minus(Duration.ofDays(member.shareHistoryDays()))));
            }
        }
        List<Act> rows = jdbc.query(sql.toString(), (r, i) -> {
            Integer hr = com.running.studio.common.DbValues.integer(r.getObject("average_heart_rate"));
            Integer cad = com.running.studio.common.DbValues.integer(r.getObject("average_cadence"));
            Map<String, Double> summary = sampleSummary(member.userId(), activityId);
            if (hr == null && summary.get("averageHeartRate") != null) hr = (int) Math.round(summary.get("averageHeartRate"));
            if (cad == null && summary.get("averageCadence") != null) cad = (int) Math.round(summary.get("averageCadence"));
            if (cad != null && cad > 0 && cad < 120) cad = cad * 2;
            BigDecimal power = summary.get("averagePowerW") == null ? null
                    : BigDecimal.valueOf(summary.get("averagePowerW"));
            return new Act(activityId, r.getLong("user_id"), r.getString("activity_name"),
                    r.getTimestamp("start_time").toInstant(), r.getBigDecimal("distance_m"),
                    com.running.studio.common.DbValues.integer(r.getObject("duration_s")), hr, cad,
                    r.getBigDecimal("vo2max"), r.getBoolean("hidden"), power,
                    r.getBigDecimal("total_ascent"), r.getBigDecimal("calories"));
        }, args.toArray());
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Instant[] periodRange(String period) {
        LocalDate today = LocalDate.now(ZONE);
        return switch (period == null ? "" : period.toUpperCase()) {
            case "WEEK" -> new Instant[]{today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(ZONE).toInstant(),
                    today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(1).atStartOfDay(ZONE).toInstant()};
            case "MONTH" -> new Instant[]{today.withDayOfMonth(1).atStartOfDay(ZONE).toInstant(),
                    today.withDayOfMonth(1).plusMonths(1).atStartOfDay(ZONE).toInstant()};
            case "TOTAL" -> new Instant[]{null, null};
            default -> throw new ApiException(400, "排行榜周期不正确");
        };
    }

    private static BigDecimal pace(List<Act> acts) {
        BigDecimal distance = BigDecimal.ZERO;
        long duration = 0;
        for (Act a : acts)
            if (a.distanceM() != null && a.distanceM().signum() > 0 && a.durationS() != null && a.durationS() > 0) {
                distance = distance.add(a.distanceM());
                duration += a.durationS();
            }
        if (distance.signum() == 0 || duration == 0) return null;
        return BigDecimal.valueOf(duration).multiply(BigDecimal.valueOf(1000))
                .divide(distance, 1, RoundingMode.HALF_UP);
    }

    private static BigDecimal sumDistance(List<Act> acts) {
        return acts.stream().map(Act::distanceM).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** 排行榜：周/月/累计，多指标排序；无共享记录成员也上榜（跑量 0）。 */
    public Leaderboard leaderboard(Long user, long clubId, String period, String metric) {
        ClubVisibility.require(jdbc, clubId, "leaderboard", requireMember(user, clubId));
        String safePeriod = period == null ? "WEEK" : period.toUpperCase();
        String safeMetric = metric == null ? "DISTANCE" : metric.toUpperCase();
        if (!List.of("DISTANCE", "COUNT", "PACE", "LONGEST", "DURATION").contains(safeMetric))
            throw new ApiException(400, "排行榜排序指标不正确");
        Instant[] range = periodRange(safePeriod);
        // 一条聚合 SQL 算全部成员（旧写法每成员一查询，且每条活动读采样文件，
        // 而排行榜根本不展示心率/步频/功率）。共享口径与 visibleActivities 一致：
        // 本人全部记录；他人需 share_activity、未隐藏、历史共享范围内。
        Map<Long, Object[]> agg = new HashMap<>();
        StringBuilder aggSql = new StringBuilder("""
                SELECT a.user_id,COUNT(*) AS cnt,COALESCE(SUM(a.distance_m),0) AS total,
                  COALESCE(SUM(a.duration_s),0) AS duration,MAX(a.distance_m) AS longest,
                  COALESCE(SUM(CASE WHEN a.distance_m>0 AND a.duration_s>0 THEN a.distance_m END),0) AS pace_distance,
                  COALESCE(SUM(CASE WHEN a.distance_m>0 AND a.duration_s>0 THEN a.duration_s END),0) AS pace_duration
                FROM running_club_member m
                JOIN running_activity a ON a.user_id=m.user_id AND a.deleted=FALSE
                  AND a.sport_type IN %s
                LEFT JOIN running_data_sharing s ON s.user_id=m.user_id
                LEFT JOIN running_activity_visibility v ON v.activity_id=a.id
                WHERE m.club_id=? AND m.status='ACTIVE'
                  AND (m.user_id=? OR (COALESCE(s.share_activity,TRUE)=TRUE
                        AND COALESCE(v.hidden,FALSE)=FALSE
                        AND (COALESCE(s.share_history_days,30)=0
                             OR a.start_time>=DATE_ADD(?,INTERVAL -COALESCE(s.share_history_days,30) DAY))))
                """.formatted(RUN_TYPES));
        List<Object> aggArgs = new ArrayList<>(List.of(clubId, user, Timestamp.from(Instant.now())));
        if (range[0] != null) { aggSql.append(" AND a.start_time>=?"); aggArgs.add(Timestamp.from(range[0])); }
        if (range[1] != null) { aggSql.append(" AND a.start_time<?"); aggArgs.add(Timestamp.from(range[1])); }
        aggSql.append(" GROUP BY a.user_id");
        jdbc.query(aggSql.toString(), (r, i) -> {
            agg.put(r.getLong("user_id"), new Object[]{r.getLong("cnt"), r.getBigDecimal("total"),
                    r.getLong("duration"), r.getBigDecimal("longest"),
                    r.getBigDecimal("pace_distance"), r.getLong("pace_duration")});
            return null;
        }, aggArgs.toArray());
        List<RankRow> rows = new ArrayList<>();
        for (Member member : members(clubId)) {
            Object[] a = agg.get(member.userId());
            long count = a == null ? 0 : (Long) a[0];
            BigDecimal paceDistance = a == null ? BigDecimal.ZERO : (BigDecimal) a[4];
            long paceDuration = a == null ? 0 : (Long) a[5];
            BigDecimal pace = paceDistance.signum() == 0 || paceDuration == 0 ? null
                    : BigDecimal.valueOf(paceDuration).multiply(BigDecimal.valueOf(1000))
                            .divide(paceDistance, 1, RoundingMode.HALF_UP);
            rows.add(new RankRow(0, String.valueOf(member.userId()), member.nickname(), member.avatar(),
                    member.runnerCode(), member.role(), member.userId() == user, count,
                    a == null ? BigDecimal.ZERO : (BigDecimal) a[1],
                    count == 0 ? null : (Long) a[2], pace,
                    a == null ? null : (BigDecimal) a[3]));
        }
        Comparator<RankRow> comparator = switch (safeMetric) {
            case "COUNT" -> Comparator.comparingLong(RankRow::runCount).reversed()
                    .thenComparing(RankRow::totalDistanceM, Comparator.reverseOrder());
            case "PACE" -> Comparator.comparing(RankRow::averagePaceSeconds,
                    Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(RankRow::totalDistanceM, Comparator.reverseOrder());
            case "LONGEST" -> Comparator.comparing(RankRow::longestDistanceM,
                    Comparator.nullsLast(Comparator.reverseOrder()));
            case "DURATION" -> Comparator.comparing(RankRow::totalDurationS,
                    Comparator.nullsLast(Comparator.reverseOrder()));
            default -> Comparator.comparing(RankRow::totalDistanceM, Comparator.reverseOrder())
                    .thenComparing(Comparator.comparingLong(RankRow::runCount).reversed());
        };
        rows.sort(comparator.thenComparing(RankRow::nickname));
        List<RankRow> ranked = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            RankRow r = rows.get(i);
            int rank = i + 1;
            if (i > 0 && sameMetric(rows.get(i - 1), r, safeMetric)) rank = ranked.get(i - 1).rank();
            ranked.add(new RankRow(rank, r.userId(), r.nickname(), r.avatar(), r.runnerCode(), r.role(),
                    r.self(), r.runCount(), r.totalDistanceM(), r.totalDurationS(), r.averagePaceSeconds(),
                    r.longestDistanceM()));
        }
        return new Leaderboard(safePeriod, safeMetric, range[0], range[1], ranked);
    }

    private static boolean sameMetric(RankRow a, RankRow b, String metric) {
        return switch (metric) {
            case "COUNT" -> a.runCount() == b.runCount();
            case "PACE" -> Objects.equals(a.averagePaceSeconds(), b.averagePaceSeconds());
            case "LONGEST" -> Objects.equals(a.longestDistanceM(), b.longestDistanceM());
            case "DURATION" -> Objects.equals(a.totalDurationS(), b.totalDurationS());
            default -> a.totalDistanceM().compareTo(b.totalDistanceM()) == 0;
        };
    }

    private static BigDecimal weightedAverage(List<Act> acts, java.util.function.Function<Act, Integer> value) {
        double weighted = 0;
        long weight = 0;
        for (Act a : acts) {
            Integer v = value.apply(a);
            if (v == null || v <= 0) continue;
            long w = a.durationS() != null && a.durationS() > 0 ? a.durationS() : 1;
            weighted += (double) v * w;
            weight += w;
        }
        return weight == 0 ? null : BigDecimal.valueOf(weighted / weight).setScale(1, RoundingMode.HALF_UP);
    }

    private static BigDecimal weightedPower(List<Act> acts) {
        double weighted = 0; long weight = 0;
        for (Act a : acts) {
            if (a.powerW() == null || a.powerW().signum() <= 0) continue;
            long w = a.durationS() != null && a.durationS() > 0 ? a.durationS() : 1;
            weighted += a.powerW().doubleValue() * w; weight += w;
        }
        return weight == 0 ? null : BigDecimal.valueOf(weighted / weight).setScale(1, RoundingMode.HALF_UP);
    }

    /** 最佳成绩：取距离达到目标的真实记录，按其平均配速折算目标距离用时；无达标记录返回 null。 */
    private static Long bestSeconds(List<Act> acts, double targetM) {
        Long best = null;
        for (Act a : acts) {
            if (a.distanceM() == null || a.durationS() == null || a.durationS() <= 0) continue;
            double distance = a.distanceM().doubleValue();
            if (distance < targetM) continue;
            long seconds = Math.round(a.durationS() * targetM / distance);
            if (best == null || seconds < best) best = seconds;
        }
        return best;
    }

    /** 数据对比：2～4 名成员，单次/周/月/累计/自定义区间；单次可自由选各自记录。 */
    public CompareResult compare(Long user, long clubId, CompareInput input) {
        ClubVisibility.require(jdbc, clubId, "compare", requireMember(user, clubId));
        if (input == null || input.userIds() == null) throw new ApiException(400, "请选择要对比的成员");
        List<Long> ids;
        try {
            ids = input.userIds().stream().filter(Objects::nonNull).map(Long::valueOf).distinct().toList();
        } catch (NumberFormatException e) {
            throw new ApiException(400, "所选成员不正确");
        }
        if (ids.size() < 2 || ids.size() > 4) throw new ApiException(400, "数据对比需选择 2～4 名成员");
        String type = input.type() == null ? "MONTH" : input.type().toUpperCase();
        Instant from = null, to = null;
        switch (type) {
            case "WEEK", "MONTH", "TOTAL" -> { Instant[] range = periodRange(type); from = range[0]; to = range[1]; }
            case "CUSTOM" -> {
                if (input.startDate() == null || input.endDate() == null)
                    throw new ApiException(400, "请选择自定义时间区间");
                if (input.endDate().isBefore(input.startDate()))
                    throw new ApiException(400, "结束日期不能早于开始日期");
                if (input.startDate().plusYears(5).isBefore(input.endDate()))
                    throw new ApiException(400, "自定义区间最长 5 年");
                from = input.startDate().atStartOfDay(ZONE).toInstant();
                to = input.endDate().plusDays(1).atStartOfDay(ZONE).toInstant();
            }
            case "SINGLE" -> { /* 单次不按时间窗 */ }
            default -> throw new ApiException(400, "对比类型不正确");
        }
        Map<Long, Member> byId = new HashMap<>();
        for (Member member : members(clubId)) byId.put(member.userId(), member);
        Map<Long, Long> chosen = new HashMap<>();
        if (input.activityIds() != null) {
            try {
                input.activityIds().forEach((k, v) -> { if (v != null) chosen.put(Long.valueOf(k), Long.valueOf(v)); });
            } catch (NumberFormatException e) {
                throw new ApiException(400, "所选运动记录不正确");
            }
        }
        List<ComparePerson> persons = new ArrayList<>();
        for (Long id : ids) {
            Member member = byId.get(id);
            if (member == null) throw new ApiException(400, "所选用户不是该跑团成员");
            boolean self = member.userId() == user;
            List<ActivityOption> options = visibleActivities(user, member, null, null, 30, false).stream()
                    .map(a -> new ActivityOption(String.valueOf(a.id()),
                            a.name() == null || a.name().isBlank() ? "跑步记录" : a.name(),
                            a.start(), a.distanceM()))
                    .toList();
            List<Act> acts;
            Act single = null;
            if ("SINGLE".equals(type)) {
                Long wanted = chosen.get(id);
                // 单次只取目标一条（旧写法拉全部历史逐行读采样文件再内存挑）。
                single = wanted == null
                        ? visibleActivities(user, member, null, null, 1).stream().findFirst().orElse(null)
                        : visibleActivitiesById(user, member, wanted);
                if (wanted != null && single == null)
                    throw new ApiException(403, "所选运动记录不在共享范围内");
                acts = single == null ? List.of() : List.of(single);
            } else {
                acts = visibleActivities(user, member, from, to);
            }
            BigDecimal total = sumDistance(acts);
            BigDecimal averageDistance = acts.isEmpty() || total.signum() == 0 ? null
                    : total.divide(BigDecimal.valueOf(acts.size()), 0, RoundingMode.HALF_UP);
            BigDecimal vo2 = (self || member.shareDetail())
                    ? acts.stream().map(Act::vo2max).filter(Objects::nonNull)
                            .max(BigDecimal::compareTo).orElse(null)
                    : null;
            long durationSum = acts.stream().map(Act::durationS).filter(Objects::nonNull)
                    .mapToLong(Integer::longValue).sum();
            persons.add(new ComparePerson(String.valueOf(member.userId()), member.nickname(), member.avatar(),
                    member.runnerCode(), self,
                    single == null ? null : String.valueOf(single.id()),
                    single == null ? null : (single.name() == null || single.name().isBlank() ? "跑步记录" : single.name()),
                    acts.size(), acts.isEmpty() ? null : total, averageDistance, pace(acts),
                    (self || member.shareHr()) ? weightedAverage(acts, Act::heartRate) : null,
                    (self || member.shareDyn()) ? weightedPower(acts) : null,
                    (self || member.shareDyn()) ? weightedAverage(acts, Act::cadence) : null,
                    vo2,
                    acts.stream().map(Act::distanceM).filter(Objects::nonNull)
                            .max(BigDecimal::compareTo).orElse(null),
                    bestSeconds(acts, 5000), bestSeconds(acts, 10000),
                    bestSeconds(acts, 21097.5), bestSeconds(acts, 42195),
                    durationSum == 0 ? null : durationSum,
                    acts.stream().map(Act::totalAscentM).filter(Objects::nonNull).reduce(BigDecimal::add).orElse(null),
                    acts.stream().map(Act::calories).filter(Objects::nonNull).reduce(BigDecimal::add).orElse(null),
                    options));
        }
        return new CompareResult(type, from, to, persons);
    }
}
