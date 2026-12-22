package com.running.studio.hrzone;

import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.activity.service.ActivityService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 心率分区服务层：从个人资料/历史快照取生理参数，从 heart_rate_zone_rule 取可配置比例，
 * 用统一引擎生成 5/6/7 分区并按 FIT 采样时长统计。
 * 历史运动使用运动开始时生效的参数快照，用户改参数不改变历史详情分区。
 */
@Service
public class HeartRateZoneService {
    private final JdbcTemplate jdbc;
    private final ActivityService activities;
    private final ActivityRouteService routes;

    public HeartRateZoneService(JdbcTemplate jdbc, ActivityService activities, ActivityRouteService routes) {
        this.jdbc = jdbc; this.activities = activities; this.routes = routes;
    }

    /** 本人运动详情分区。 */
    public HeartRateZoneEngine.Result forActivity(Long user, Long activityId) {
        var row = activities.owned(user, activityId);
        Instant start = row.getStartTime() == null ? Instant.now()
                : row.getStartTime().toInstant(java.time.ZoneOffset.UTC);
        List<HeartRateZoneEngine.Sample> samples = List.of();
        try {
            var cached = routes.samples(user, activityId);
            if (cached != null && cached.samples() != null)
                samples = cached.samples().stream()
                        .map(s -> new HeartRateZoneEngine.Sample(s.timestamp(), s.heartRate())).toList();
        } catch (Exception ignored) { /* 无采样时只给分区边界 */ }
        return compute(user, start, samples);
    }

    /** 他人共享详情分区：用记录主人的参数与（已脱敏的）采样。 */
    public HeartRateZoneEngine.Result forSharedActivity(long owner, Instant activityStart,
                                                          List<HeartRateZoneEngine.Sample> samples) {
        return compute(owner, activityStart == null ? Instant.now() : activityStart,
                samples == null ? List.of() : samples);
    }

    private HeartRateZoneEngine.Result compute(long user, Instant activityStart,
                                               List<HeartRateZoneEngine.Sample> samples) {
        var params = paramsAt(user, activityStart);
        var base = HeartRateZoneEngine.calculateZones(params, rules());
        return HeartRateZoneEngine.withDistribution(base, samples, List.of());
    }

    /** 参数快照：优先取运动开始前最后一次快照；无快照时用当前资料并补记一份。 */
    HeartRateZoneEngine.Params paramsAt(long user, Instant at) {
        var snapshot = jdbc.queryForList(
                "SELECT age,max_heart_rate,resting_heart_rate,lactate_threshold_heart_rate,source "
                        + "FROM user_hr_param_history WHERE user_id=? AND effective_at<=? "
                        + "ORDER BY effective_at DESC,id DESC LIMIT 1",
                user, Timestamp.from(at));
        if (!snapshot.isEmpty()) return toParams(snapshot.get(0));
        var current = currentParams(user);
        recordSnapshot(user, current, Instant.now());
        return current;
    }

    public HeartRateZoneEngine.Params currentParams(long user) {
        var rows = jdbc.queryForList(
                "SELECT age,birth_date,max_heart_rate,resting_heart_rate,lactate_threshold_heart_rate,sources_json "
                        + "FROM user_profile WHERE user_id=?", user);
        if (rows.isEmpty()) return new HeartRateZoneEngine.Params(null, null, null, null, "USER");
        var row = rows.get(0);
        Integer age = row.get("age") instanceof Number n ? n.intValue() : null;
        if (age == null && row.get("birth_date") instanceof java.sql.Date date) {
            int years = Period.between(date.toLocalDate(), LocalDate.now(ZoneId.of("Asia/Shanghai"))).getYears();
            if (years >= 1 && years <= 120) age = years;
        }
        String sources = String.valueOf(row.getOrDefault("sources_json", "{}"));
        String source = sources.contains("COROS") && !sources.contains("USER") ? "COROS" : "USER";
        return new HeartRateZoneEngine.Params(age, num(row, "max_heart_rate"),
                num(row, "resting_heart_rate"), num(row, "lactate_threshold_heart_rate"), source);
    }

    private HeartRateZoneEngine.Params toParams(Map<String, Object> row) {
        return new HeartRateZoneEngine.Params(num(row, "age"), num(row, "max_heart_rate"),
                num(row, "resting_heart_rate"), num(row, "lactate_threshold_heart_rate"),
                row.get("source") == null ? "USER" : row.get("source").toString());
    }

    private static Integer num(Map<String, Object> row, String key) {
        return row.get(key) instanceof Number n ? n.intValue() : null;
    }

    /** 参数变更时记快照（与上一份相同则跳过）。 */
    public void recordSnapshot(long user, HeartRateZoneEngine.Params p, Instant effectiveAt) {
        var last = jdbc.queryForList(
                "SELECT age,max_heart_rate,resting_heart_rate,lactate_threshold_heart_rate "
                        + "FROM user_hr_param_history WHERE user_id=? ORDER BY effective_at DESC,id DESC LIMIT 1", user);
        if (!last.isEmpty()) {
            var prev = toParams(last.get(0));
            if (java.util.Objects.equals(prev.age(), p.age())
                    && java.util.Objects.equals(prev.maxHeartRate(), p.maxHeartRate())
                    && java.util.Objects.equals(prev.restingHeartRate(), p.restingHeartRate())
                    && java.util.Objects.equals(prev.lactateThresholdHeartRate(), p.lactateThresholdHeartRate()))
                return;
        }
        var probe = HeartRateZoneEngine.calculateZones(p, HeartRateZoneEngine.DEFAULT_RULES);
        jdbc.update("INSERT INTO user_hr_param_history(user_id,age,max_heart_rate,resting_heart_rate,"
                        + "lactate_threshold_heart_rate,zone_model,source,data_confidence,effective_at) "
                        + "VALUES(?,?,?,?,?,?,?,?,?)",
                user, p.age(), p.maxHeartRate(), p.restingHeartRate(), p.lactateThresholdHeartRate(),
                probe.model().name(), probe.source(), probe.confidence(), Timestamp.from(effectiveAt));
    }

    /** 比例规则：数据库配置优先，缺失/不完整时回退默认种子规则。 */
    Map<HeartRateZoneEngine.Model, Map<Integer, List<HeartRateZoneEngine.Rule>>> rules() {
        Map<HeartRateZoneEngine.Model, Map<Integer, List<HeartRateZoneEngine.Rule>>> out =
                new EnumMap<>(HeartRateZoneEngine.Model.class);
        HeartRateZoneEngine.DEFAULT_RULES.forEach((m, byCount) -> out.put(m, new HashMap<>(byCount)));
        try {
            var rows = jdbc.queryForList(
                    "SELECT zone_model,zone_count,zone_number,zone_name,upper_ratio "
                            + "FROM heart_rate_zone_rule WHERE enabled=TRUE "
                            + "ORDER BY zone_model,zone_count,zone_number");
            Map<String, List<HeartRateZoneEngine.Rule>> grouped = new HashMap<>();
            for (var row : rows) {
                String key = row.get("zone_model") + ":" + row.get("zone_count");
                Double ratio = row.get("upper_ratio") instanceof Number n ? n.doubleValue() : null;
                grouped.computeIfAbsent(key, k -> new ArrayList<>())
                        .add(new HeartRateZoneEngine.Rule(String.valueOf(row.get("zone_name")), ratio));
            }
            grouped.forEach((key, list) -> {
                String[] parts = key.split(":");
                try {
                    var model = HeartRateZoneEngine.Model.valueOf(parts[0]);
                    int count = Integer.parseInt(parts[1]);
                    if (list.size() == count)
                        out.computeIfAbsent(model, m -> new HashMap<>()).put(count, List.copyOf(list));
                } catch (Exception ignored) { /* 配置行异常时保留默认 */ }
            });
        } catch (Exception ignored) { /* 表未建时用默认规则 */ }
        return out;
    }
}
