package com.running.studio.integration.huawei;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.activity.route.FitRouteParser;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.common.ApiException;
import com.running.studio.config.StudioProperties;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * 华为详情：同步时把分钟分段+心率采样落盘，并构建采样曲线与公里分圈缓存。
 * 华为云端 sports_detail 无 GPS 轨迹端点（轨迹只在 App/HiTrack 与官方导出里），
 * 无经纬度时轨迹明确 NO_GPS 并说明，不静默空白。
 */
@Service
public class HuaweiDetailService {
    public record Field(String key, String label, String value, String category) {}
    public record View(String status, Instant fetchedAt, List<Field> fields, List<Object> columns,
                       List<Object> laps, List<Object> series, String paceUnit, List<String> fitUrls,
                       ObjectNode raw, Map<String, BigDecimal> summary, boolean fitCached) {}
    private record Snapshot(Instant fetchedAt, ObjectNode data) {}
    private final ActivityService activities;
    private final ActivityRouteService routes;
    private final ObjectMapper json;
    private final Path root;

    public HuaweiDetailService(ActivityService activities, ActivityRouteService routes,
                               ObjectMapper json, StudioProperties properties) {
        this.activities = activities; this.routes = routes; this.json = json;
        root = properties.dataDirectory().toAbsolutePath().normalize().resolve("activity-routes");
    }

    private Path file(Long user, Long id) { return root.resolve(user.toString()).resolve(id + ".huawei.json"); }
    private void owned(Long user, Long id) {
        if (!"HUAWEI".equals(activities.owned(user, id).getProviderCode()))
            throw new ApiException(409, "此记录不是华为来源");
    }

    /** 同步入库后调用：落盘原始分段，构建采样（分钟级）与公里分圈。 */
    public synchronized void save(Long user, Long id, HuaweiClient.Session s) {
        owned(user, id);
        try {
            ObjectNode data = json.createObjectNode();
            data.put("provider", "HUAWEI");
            data.put("startMs", s.startMs()); data.put("endMs", s.endMs());
            data.put("distanceM", s.distanceM()); data.put("steps", s.steps());
            data.put("kcal", s.kcal()); data.put("durationMin", s.durationMin());
            if (s.avgHr() != null) data.put("averageHeartRate", s.avgHr());
            if (s.maxHr() != null) data.put("maxHeartRate", s.maxHr());
            if (s.cadence() != null) data.put("averageCadence", s.cadence());
            data.set("segments", json.valueToTree(s.segments()));
            data.set("heartRates", json.valueToTree(s.heartRates()));
            boolean gps = s.segments().stream().anyMatch(x -> x.latitude() != null && x.longitude() != null);
            data.put("gpsAvailable", gps);
            if (!gps) data.put("gpsNote", "华为云端接口不提供GPS轨迹（轨迹仅在华为运动健康App与官方数据导出中），心率/步频/分圈已按分钟分段补齐");
            Path target = file(user, id);
            Files.createDirectories(target.getParent());
            Path temp = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + ".tmp");
            Files.write(temp, json.writeValueAsBytes(new Snapshot(Instant.now(), data)), StandardOpenOption.CREATE_NEW);
            try { Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING); }

            var samples = buildSamples(s);
            var laps = buildLaps(s, samples);
            var summary = new LinkedHashMap<String, Double>();
            if (s.avgHr() != null) summary.put("averageHeartRate", (double) s.avgHr());
            if (s.maxHr() != null) summary.put("maxHeartRate", (double) s.maxHr());
            if (s.cadence() != null) summary.put("averageCadence", (double) s.cadence());
            if (s.totalAscentM() != null) summary.put("totalAscentM", s.totalAscentM());
            if (s.steps() > 0 && s.distanceM() > 0)
                summary.put("averageStrideLengthM", Math.round((double) s.distanceM() / s.steps() * 100) / 100.0);
            routes.persistExternal(user, id, "华为运动健康", samples, laps, summary,
                "华为云端接口不提供GPS轨迹（轨迹仅在App与官方导出中），已补齐心率/步频/分圈");
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(503, "华为详情保存失败"); }
    }

    /** 分钟分段 → 采样点：累计距离、该分钟配速、心率（分段或心率采样就近）、步频=该分钟步数。 */
    static List<FitRouteParser.Sample> buildSamples(HuaweiClient.Session s) {
        List<FitRouteParser.Sample> out = new ArrayList<>();
        long cum = 0;
        for (var seg : s.segments()) {
            cum += seg.distanceM();
            long durS = Math.max(1, (seg.endMs() - seg.startMs()) / 1000);
            Double pace = seg.distanceM() > 0 ? durS / (seg.distanceM() / 1000.0) : null;
            Integer hr = seg.heartRate();
            if (hr == null && !s.heartRates().isEmpty()) {
                long mid = (seg.startMs() + seg.endMs()) / 2;
                hr = s.heartRates().stream()
                    .min(Comparator.comparingLong(h -> Math.abs(h.timeMs() - mid)))
                    .filter(h -> Math.abs(h.timeMs() - mid) <= 120_000)
                    .map(HuaweiClient.HrPoint::heartRate).orElse(null);
            }
            Integer cad = seg.steps() > 0 ? (int) Math.round(seg.steps() * 60.0 / durS) : null;
            if (cad != null && (cad < 40 || cad > 260)) cad = null;
            out.add(new FitRouteParser.Sample(Instant.ofEpochMilli(seg.endMs()), (double) cum, pace,
                hr, cad, seg.altitudeM(), seg.latitude(), seg.longitude(), null, null));
        }
        return out;
    }

    /** 按公里从分钟分段插值构建分圈（尾巴 <200m 合并上一圈）。 */
    static List<FitRouteParser.Lap> buildLaps(HuaweiClient.Session s, List<FitRouteParser.Sample> samples) {
        if (samples.isEmpty() || s.distanceM() <= 0) return List.of();
        List<FitRouteParser.Lap> laps = new ArrayList<>();
        double totalKm = s.distanceM() / 1000.0;
        int full = (int) Math.floor(totalKm);
        double prevDist = 0; long prevTime = s.startMs();
        for (int km = 1; km <= full; km++) {
            double target = km * 1000.0;
            long t = timeAtDistance(samples, target, s.endMs());
            laps.add(lap(laps.size() + 1, prevTime, t, target - prevDist, samples, prevDist, target));
            prevDist = target; prevTime = t;
        }
        double tail = s.distanceM() - prevDist;
        if (tail >= 200) {
            laps.add(lap(laps.size() + 1, prevTime, s.endMs(), tail, samples, prevDist, s.distanceM()));
        } else if (tail > 0 && !laps.isEmpty()) {
            var last = laps.remove(laps.size() - 1);
            laps.add(lap(last.index(), last.startTime().toEpochMilli(), s.endMs(),
                last.distanceM() + tail, samples, prevDist - last.distanceM(), s.distanceM()));
        }
        return laps;
    }
    private static long timeAtDistance(List<FitRouteParser.Sample> samples, double target, long fallback) {
        double prevD = 0; long prevT = samples.get(0).timestamp().toEpochMilli();
        for (var x : samples) {
            double d = x.distanceM() == null ? prevD : x.distanceM();
            long t = x.timestamp().toEpochMilli();
            if (d >= target) {
                if (d == prevD) return t;
                return prevT + Math.round((t - prevT) * (target - prevD) / (d - prevD));
            }
            prevD = d; prevT = t;
        }
        return fallback;
    }
    private static FitRouteParser.Lap lap(int index, long startMs, long endMs, double distM,
                                          List<FitRouteParser.Sample> samples, double fromD, double toD) {
        var inside = samples.stream().filter(x -> x.distanceM() != null
            && x.distanceM() > fromD && x.distanceM() <= toD + 1).toList();
        var hrs = inside.stream().map(FitRouteParser.Sample::heartRate).filter(Objects::nonNull).toList();
        var cads = inside.stream().map(FitRouteParser.Sample::cadence).filter(Objects::nonNull).toList();
        return new FitRouteParser.Lap(index, Instant.ofEpochMilli(startMs), Instant.ofEpochMilli(endMs),
            distM, (endMs - startMs) / 1000.0, 0,
            hrs.isEmpty() ? null : (int) Math.round(hrs.stream().mapToInt(Integer::intValue).average().orElse(0)),
            hrs.isEmpty() ? null : hrs.stream().mapToInt(Integer::intValue).max().orElse(0),
            cads.isEmpty() ? null : (int) Math.round(cads.stream().mapToInt(Integer::intValue).average().orElse(0)),
            null, null, null);
    }

    public View get(Long user, Long id) {
        owned(user, id);
        try {
            Path path = file(user, id);
            ObjectNode raw = json.createObjectNode();
            Instant fetched = null;
            if (Files.isRegularFile(path) && Files.size(path) <= 2 * 1024 * 1024) {
                var snap = json.readValue(Files.readAllBytes(path), Snapshot.class);
                raw.set("huawei", snap.data()); fetched = snap.fetchedAt();
            }
            var samples = routes.samples(user, id);
            var summary = new LinkedHashMap<String, BigDecimal>();
            if (samples.summary() != null) samples.summary().forEach((k, v) -> {
                if (v != null && Double.isFinite(v)) summary.put(k, BigDecimal.valueOf(v));
            });
            List<Field> fields = new ArrayList<>();
            flatten(raw, "huawei", fields);
            List<Object> laps = new ArrayList<>();
            if (samples.laps() != null) samples.laps().forEach(l -> {
                var row = new LinkedHashMap<String, Object>();
                row.put("distanceM", l.distanceM()); row.put("time", l.seconds());
                row.put("avgHr", l.avgHeartRate()); row.put("maxHr", l.maxHeartRate());
                row.put("avgCadence", l.avgCadence()); row.put("intensity", l.intensity());
                if (l.distanceM() != null && l.seconds() != null && l.distanceM() > 0)
                    row.put("avgPace", l.seconds() / (l.distanceM() / 1000.0));
                laps.add(row);
            });
            String status = fetched == null ? "NOT_FETCHED" : "PARTIAL";
            return new View(status, fetched == null ? samples.fetchedAt() : fetched, List.copyOf(fields),
                List.of(), List.copyOf(laps), List.of(), "s/km", List.of(), raw, Map.copyOf(summary), false);
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(503, "华为详情缓存暂时无法读取，请稍后重试"); }
    }
    private void flatten(com.fasterxml.jackson.databind.JsonNode node, String path, List<Field> fields) {
        if (fields.size() >= 500 || node.isNull()) return;
        if (node.isObject()) node.properties().forEach(e -> flatten(e.getValue(), path + "." + e.getKey(), fields));
        else if (node.isValueNode()) fields.add(new Field(path, path.substring(path.lastIndexOf('.') + 1), node.asText(), "华为原始数据"));
    }
}
