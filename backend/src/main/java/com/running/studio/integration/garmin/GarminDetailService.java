package com.running.studio.integration.garmin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.common.ApiException;
import com.running.studio.config.StudioProperties;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;

/** Local activity-list snapshots and FIT summaries; detail reads do not call Garmin. */
@Service
public class GarminDetailService {
    public record Field(String key, String label, String value, String category) {}
    public record View(String status, Instant fetchedAt, List<Field> fields, List<Object> columns,
                       List<Object> laps, List<Object> series, String paceUnit, List<String> fitUrls,
                       ObjectNode raw, Map<String, BigDecimal> summary, boolean fitCached) {}
    private record Snapshot(Instant fetchedAt, ObjectNode activity) {}
    private final ActivityService activities;
    private final ActivityRouteService routes;
    private final GarminSummaryMapper mapper;
    private final ObjectMapper json;
    private final Path root;

    public GarminDetailService(ActivityService activities, ActivityRouteService routes,
                               GarminSummaryMapper mapper, ObjectMapper json, StudioProperties properties) {
        this.activities = activities; this.routes = routes; this.mapper = mapper; this.json = json;
        root = properties.dataDirectory().toAbsolutePath().normalize().resolve("activity-routes");
    }

    private Path file(Long user, Long id) { return root.resolve(user.toString()).resolve(id + ".garmin.json"); }
    private void owned(Long user, Long id) {
        if (!"GARMIN".equals(activities.owned(user, id).getProviderCode())) throw new ApiException(409, "此记录不是佳明来源");
    }
    private Snapshot read(Long user, Long id) throws Exception {
        Path path = file(user, id);
        if (!Files.isRegularFile(path)) return null;
        if (Files.size(path) > 2 * 1024 * 1024) throw new IllegalArgumentException("Snapshot too large");
        return json.readValue(Files.readAllBytes(path), Snapshot.class);
    }

    public synchronized void save(Long user, Long id, JsonNode activity) {
        owned(user, id);
        Path target = file(user, id), temp = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + ".tmp");
        try {
            Snapshot previous = read(user, id);
            ObjectNode raw = previous == null ? json.createObjectNode() : previous.activity().deepCopy();
            activity.properties().forEach(entry -> { if (!entry.getValue().isNull()) raw.set(entry.getKey(), entry.getValue()); });
            Files.createDirectories(target.getParent());
            Files.write(temp, json.writeValueAsBytes(new Snapshot(Instant.now(), raw)), StandardOpenOption.CREATE_NEW);
            try { Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING); }
        } catch (Exception error) { throw new ApiException(503, "佳明原始数据保存失败"); }
        finally { try { Files.deleteIfExists(temp); } catch (Exception ignored) {} }
    }

    public View get(Long user, Long id) {
        owned(user, id);
        try {
            Snapshot saved = read(user, id);
            ObjectNode raw = json.createObjectNode();
            var summary = new LinkedHashMap<String, BigDecimal>();
            var samples = routes.samples(user, id);
            if (saved != null) {
                raw.set("activityList", saved.activity());
                summary.putAll(mapper.summary(saved.activity()));
            }
            if (samples.summary() != null) {
                raw.set("fitSummary", json.valueToTree(samples.summary()));
                samples.summary().forEach((key, value) -> { if (value != null && Double.isFinite(value)) summary.putIfAbsent(key, BigDecimal.valueOf(value)); });
            }
            boolean fit = routes.hasOriginal(user, id);
            String status = saved == null && !fit ? "NOT_FETCHED" : fit ? "COMPLETE" : "PARTIAL";
            List<Field> fields = new ArrayList<>();
            flatten(raw, "garmin", fields);
            List<Object> laps = new ArrayList<>();
            if (samples.laps() != null) samples.laps().forEach(lap -> {
                var row = new LinkedHashMap<String, Object>();
                row.put("distanceM", lap.distanceM()); row.put("time", lap.seconds());
                row.put("avgHr", lap.avgHeartRate()); row.put("maxHr", lap.maxHeartRate());
                row.put("avgCadence", lap.avgCadence()); row.put("avgPower", lap.avgPowerW());
                row.put("intensity", lap.intensity()); row.put("elevGain", lap.totalAscentM()); row.put("totalDescent", lap.totalDescentM());
                if (lap.distanceM() != null && lap.seconds() != null && lap.distanceM() > 0)
                    row.put("avgPace", lap.seconds() / (lap.distanceM() / 1000.0));
                laps.add(row);
            });
            return new View(status, saved == null ? samples.fetchedAt() : saved.fetchedAt(), List.copyOf(fields),
                List.of(), List.copyOf(laps), List.of(), "s/km", List.of(), raw, Map.copyOf(summary), fit);
        } catch (ApiException error) { throw error; }
        catch (Exception error) { throw new ApiException(503, "佳明详情缓存暂时无法读取，请稍后重试"); }
    }

    private void flatten(JsonNode node, String path, List<Field> fields) {
        if (fields.size() >= 500 || node.isNull()) return;
        if (node.isObject()) node.properties().forEach(entry -> flatten(entry.getValue(), path + "." + entry.getKey(), fields));
        else if (node.isValueNode()) fields.add(new Field(path, path.substring(path.lastIndexOf('.') + 1), node.asText(), "佳明原始数据"));
    }
}
