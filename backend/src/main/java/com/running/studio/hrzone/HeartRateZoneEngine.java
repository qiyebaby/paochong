package com.running.studio.hrzone;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一心率分区计算引擎（纯计算，无 IO）。
 *
 * 模型优先级：LTHR（乳酸阈值）&gt; HRR（储备心率，最大+静息）&gt; HRMAX（最大心率百分比）
 * &gt; 年龄估算最大心率（220-年龄，来源 AGE_ESTIMATE，低可信度）&gt; 无参数不可生成。
 * 5/6/7 区各维护独立的比例规则（上界比例），规则可由数据库配置覆盖（见 heart_rate_zone_rule），
 * 此处 DEFAULT_RULES 仅为种子默认值。6/7 区 HRMAX 比例沿用现有实现
 * （最大心率 192 时边界 152/171/179/184/192 与 140/159/171/177/184/192），不写死 bpm。
 */
public final class HeartRateZoneEngine {
    private HeartRateZoneEngine() {}

    public enum Model { LTHR, HRR, HRMAX, NONE }

    /** 用户生理参数；source 为参数来源（USER/COROS/AGE_ESTIMATE 等）。 */
    public record Params(Integer age, Integer maxHeartRate, Integer restingHeartRate,
                         Integer lactateThresholdHeartRate, String source) {
        public Params(Integer age, Integer maxHeartRate, Integer restingHeartRate, Integer lthr) {
            this(age, maxHeartRate, restingHeartRate, lthr, "USER");
        }
    }

    /** 单区规则：upperRatio 为上界比例，最后一区为 null（无上界）。 */
    public record Rule(String name, Double upperRatio) {}

    public record Zone(int number, String name, Integer minHeartRate, Integer maxHeartRate,
                       Double lowerRatio, Double upperRatio, double seconds, double percent) {}

    public record ZoneSet(int zoneCount, List<Zone> zones) {}

    public record Result(boolean available, String message, Model model, String modelLabel,
                         Integer age, Integer maxHeartRate, Integer restingHeartRate,
                         Integer lactateThresholdHeartRate, String source, String confidence,
                         double validSeconds, double excludedSeconds, List<ZoneSet> sets) {}

    public record Sample(Instant timestamp, Integer heartRate) {}
    public record Pause(Instant start, Instant end) {}

    /** 采样间隔超过此秒数视为缺失/暂停，超出部分不计入（不无限延续上一条心率）。 */
    public static final double MAX_GAP_SECONDS = 30;
    static final int MIN_VALID_HR = 30;
    static final int MAX_VALID_HR = 240;

    private static List<Rule> rules(String[] names, double... uppers) {
        List<Rule> out = new ArrayList<>();
        for (int i = 0; i < names.length; i++)
            out.add(new Rule(names[i], i < uppers.length ? uppers[i] : null));
        return List.copyOf(out);
    }

    private static final String[] NAMES5 = {"恢复区", "有氧基础区", "有氧动力区", "无氧阈值区", "最大摄氧量区"};
    private static final String[] NAMES6 = {"积极恢复区", "有氧耐力区", "有氧动力区", "乳酸阈区", "速度耐力区", "无氧动力区"};
    private static final String[] NAMES7 = {"恢复/热身 (W)", "轻松跑 (E)", "马拉松配速 (M)", "乳酸阈值 (T)", "无氧耐力 (A)", "最大摄氧 (I)", "爆发力训练 (R)"};

    /** 默认比例规则（种子值，可被 heart_rate_zone_rule 表覆盖）。键：模型 -> 区数 -> 规则。 */
    public static final Map<Model, Map<Integer, List<Rule>>> DEFAULT_RULES = Map.of(
        Model.HRMAX, Map.of(
            5, rules(NAMES5, 0.741, 0.806, 0.871, 0.935),
            6, rules(NAMES6, 0.79, 0.89, 0.93, 0.96, 1.0),
            7, rules(NAMES7, 0.73, 0.83, 0.89, 0.92, 0.96, 1.0)),
        Model.HRR, Map.of(
            5, rules(NAMES5, 0.60, 0.70, 0.80, 0.90),
            6, rules(NAMES6, 0.60, 0.70, 0.80, 0.88, 0.94),
            7, rules(NAMES7, 0.55, 0.65, 0.75, 0.82, 0.88, 0.94)),
        Model.LTHR, Map.of(
            5, rules(NAMES5, 0.85, 0.90, 0.95, 1.02),
            6, rules(NAMES6, 0.85, 0.90, 0.95, 1.00, 1.06),
            7, rules(NAMES7, 0.82, 0.88, 0.92, 0.97, 1.00, 1.05)));

    private static Integer valid(Integer v, int min, int max) {
        return v != null && v >= min && v <= max ? v : null;
    }

    /** 选模型并生成三套分区边界（不含时长统计，seconds/percent 为 0）。 */
    public static Result calculateZones(Params p, Map<Model, Map<Integer, List<Rule>>> rules) {
        Integer age = valid(p.age(), 1, 120);
        Integer max = valid(p.maxHeartRate(), 120, 230);
        Integer rest = valid(p.restingHeartRate(), 30, 120);
        Integer lthr = valid(p.lactateThresholdHeartRate(), 100, 220);
        if (max != null && rest != null && rest >= max) rest = null;
        if (max != null && lthr != null && lthr > max) lthr = null;
        if (rest != null && lthr != null && lthr <= rest) lthr = null;

        Model model; String label, source, confidence; Integer effectiveMax = max;
        if (lthr != null) {
            model = Model.LTHR; label = "LTHR 乳酸阈值心率"; confidence = "HIGH";
            source = p.source() == null ? "USER" : p.source();
        } else if (max != null && rest != null) {
            model = Model.HRR; label = "HRR 储备心率"; confidence = "HIGH";
            source = p.source() == null ? "USER" : p.source();
        } else if (max != null) {
            model = Model.HRMAX; label = "HRMAX 最大心率百分比"; confidence = "MEDIUM";
            source = p.source() == null ? "USER" : p.source();
        } else if (age != null) {
            model = Model.HRMAX; label = "HRMAX 最大心率百分比（年龄估算）";
            effectiveMax = 220 - age; source = "AGE_ESTIMATE"; confidence = "LOW";
        } else {
            return new Result(false, "缺少最大心率、静息心率、乳酸阈值心率和年龄，无法生成可靠心率分区，请在个人资料中填写。",
                    Model.NONE, "无可用参数", age, null, rest, null, null, "NONE", 0, 0, List.of());
        }

        Map<Integer, List<Rule>> byCount = rules.getOrDefault(model, DEFAULT_RULES.get(model));
        List<ZoneSet> sets = new ArrayList<>();
        for (int count : new int[]{5, 6, 7}) {
            List<Rule> rs = byCount.getOrDefault(count, DEFAULT_RULES.get(model).get(count));
            sets.add(new ZoneSet(count, boundaries(model, rs, effectiveMax, rest, lthr)));
        }
        return new Result(true, null, model, label, age, effectiveMax, rest, lthr, source, confidence, 0, 0, sets);
    }

    private static List<Zone> boundaries(Model model, List<Rule> rs, Integer max, Integer rest, Integer lthr) {
        List<Zone> zones = new ArrayList<>();
        Integer prevMax = null; Double prevRatio = null;
        for (int i = 0; i < rs.size(); i++) {
            Rule r = rs.get(i);
            Integer upper = null;
            if (r.upperRatio() != null) {
                double v = switch (model) {
                    case LTHR -> lthr * r.upperRatio();
                    case HRR -> rest + (max - rest) * r.upperRatio();
                    default -> max * r.upperRatio();
                };
                upper = (int) Math.round(v);
                if (prevMax != null && upper <= prevMax) upper = prevMax + 1; // 保证连续、严格递增
            }
            zones.add(new Zone(i + 1, r.name(), prevMax == null ? null : prevMax + 1, upper,
                    prevRatio, r.upperRatio(), 0, 0));
            prevMax = upper; prevRatio = r.upperRatio();
        }
        return zones;
    }

    /**
     * 按相邻采样时间差统计各区时长。处理：乱序排序、重复时间戳去重（保留最后一条有效值）、
     * null/0/异常心率（&lt;30 或 &gt;240）不参与、长间隔超出 MAX_GAP_SECONDS 的部分排除、
     * 暂停区间扣除、末点按前一间隔（封顶）计、单点计 1 秒。心率超过最大心率仍计入最高区。
     */
    public static Result withDistribution(Result base, List<Sample> samples, List<Pause> pauses) {
        if (!base.available()) return base;
        Map<Instant, Integer> dedup = new LinkedHashMap<>();
        if (samples != null) for (Sample s : samples) {
            if (s == null || s.timestamp() == null) continue;
            Integer hr = s.heartRate();
            if (hr == null || hr < MIN_VALID_HR || hr > MAX_VALID_HR) continue;
            dedup.put(s.timestamp(), hr);
        }
        List<Sample> points = dedup.entrySet().stream()
                .map(e -> new Sample(e.getKey(), e.getValue()))
                .sorted(Comparator.comparing(Sample::timestamp)).toList();
        List<Pause> pauseList = pauses == null ? List.of() : pauses;

        double[] durations = new double[points.size()];
        double excluded = 0;
        for (int i = 0; i < points.size(); i++) {
            Instant start = points.get(i).timestamp();
            double span;
            if (i + 1 < points.size()) {
                double dt = (points.get(i + 1).timestamp().toEpochMilli() - start.toEpochMilli()) / 1000.0;
                span = Math.min(dt, MAX_GAP_SECONDS);
                excluded += Math.max(0, dt - MAX_GAP_SECONDS);
            } else if (i > 0) {
                double dt = (start.toEpochMilli() - points.get(i - 1).timestamp().toEpochMilli()) / 1000.0;
                span = Math.min(Math.max(dt, 0), MAX_GAP_SECONDS);
            } else {
                span = 1;
            }
            double paused = 0;
            Instant end = start.plusMillis(Math.round(span * 1000));
            for (Pause pause : pauseList) {
                if (pause == null || pause.start() == null || pause.end() == null) continue;
                long overlapMs = Math.min(end.toEpochMilli(), pause.end().toEpochMilli())
                        - Math.max(start.toEpochMilli(), pause.start().toEpochMilli());
                if (overlapMs > 0) paused += overlapMs / 1000.0;
            }
            durations[i] = Math.max(0, span - paused);
            excluded += Math.min(span, paused);
        }
        double valid = 0; for (double d : durations) valid += d;

        List<ZoneSet> sets = new ArrayList<>();
        for (ZoneSet set : base.sets()) {
            double[] seconds = new double[set.zones().size()];
            for (int i = 0; i < points.size(); i++) {
                int hr = points.get(i).heartRate();
                int idx = set.zones().size() - 1;
                for (int z = 0; z < set.zones().size(); z++) {
                    Integer up = set.zones().get(z).maxHeartRate();
                    if (up == null || hr <= up) { idx = z; break; }
                }
                seconds[idx] += durations[i];
            }
            double[] percents = largestRemainderPercents(seconds, valid);
            List<Zone> zones = new ArrayList<>();
            for (int z = 0; z < set.zones().size(); z++) {
                Zone zone = set.zones().get(z);
                zones.add(new Zone(zone.number(), zone.name(), zone.minHeartRate(), zone.maxHeartRate(),
                        zone.lowerRatio(), zone.upperRatio(), seconds[z], percents[z]));
            }
            sets.add(new ZoneSet(set.zoneCount(), zones));
        }
        return new Result(true, base.message(), base.model(), base.modelLabel(), base.age(),
                base.maxHeartRate(), base.restingHeartRate(), base.lactateThresholdHeartRate(),
                base.source(), base.confidence(), valid, excluded, sets);
    }

    private static double[] largestRemainderPercents(double[] seconds, double total) {
        double[] out = new double[seconds.length];
        if (total <= 0) return out;
        double[] raw = new double[seconds.length];
        int remain = 1000;
        for (int i = 0; i < seconds.length; i++) {
            raw[i] = seconds[i] / total * 100;
            out[i] = Math.floor(raw[i] * 10) / 10;
            remain -= (int) Math.round(out[i] * 10);
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < seconds.length; i++) order.add(i);
        order.sort((a, b) -> Double.compare(raw[b] * 10 - Math.floor(raw[b] * 10),
                raw[a] * 10 - Math.floor(raw[a] * 10)));
        for (int i : order) {
            if (remain <= 0) break;
            if (seconds[i] <= 0) continue;
            out[i] = Math.round((out[i] + 0.1) * 10) / 10.0;
            remain--;
        }
        return out;
    }
}
