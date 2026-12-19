package com.running.studio.integration.fitimport;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.common.ApiException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;

/** Manually imported (FIT/TCX/GPX) activity detail: same normalized shape as the Garmin detail view. */
@Service
public class FitDetailService {
    public record Field(String key, String label, String value, String category) {}
    public record View(String status, Instant fetchedAt, List<Field> fields, List<Object> columns,
                       List<Object> laps, List<Object> series, String paceUnit, List<String> fitUrls,
                       ObjectNode raw, Map<String, BigDecimal> summary, boolean fitCached) {}
    private final ActivityService activities;
    private final ActivityRouteService routes;
    private final ObjectMapper json;

    public FitDetailService(ActivityService activities, ActivityRouteService routes, ObjectMapper json) {
        this.activities = activities; this.routes = routes; this.json = json;
    }

    public View get(Long user, Long id) {
        var row = activities.owned(user, id);
        if (!"FIT_FILE".equals(row.getProviderCode())) throw new ApiException(409, "此记录不是手动导入来源");
        var samples = routes.samples(user, id);
        ObjectNode raw = json.createObjectNode();
        var summary = new LinkedHashMap<String, BigDecimal>();
        if (samples.summary() != null) {
            raw.set("fitSummary", json.valueToTree(samples.summary()));
            samples.summary().forEach((key, value) -> {
                if (value != null && Double.isFinite(value)) summary.put(key, BigDecimal.valueOf(value));
            });
        }
        boolean fit = routes.hasOriginal(user, id);
        List<Field> fields = new ArrayList<>();
        summary.forEach((key, value) -> fields.add(new Field("fitSummary." + key, key, value.toPlainString(), "导入原始数据")));
        List<Object> laps = new ArrayList<>();
        if (samples.laps() != null) samples.laps().forEach(lap -> {
            var lapRow = new LinkedHashMap<String, Object>();
            lapRow.put("distanceM", lap.distanceM()); lapRow.put("time", lap.seconds());
            lapRow.put("avgHr", lap.avgHeartRate()); lapRow.put("maxHr", lap.maxHeartRate());
            lapRow.put("avgCadence", lap.avgCadence()); lapRow.put("avgPower", lap.avgPowerW());
            lapRow.put("intensity", lap.intensity()); lapRow.put("elevGain", lap.totalAscentM());
            lapRow.put("totalDescent", lap.totalDescentM());
            if (lap.distanceM() != null && lap.seconds() != null && lap.distanceM() > 0)
                lapRow.put("avgPace", lap.seconds() / (lap.distanceM() / 1000.0));
            laps.add(lapRow);
        });
        boolean complete = fit || "AVAILABLE".equals(samples.status());
        return new View(complete ? "COMPLETE" : "NOT_FETCHED", samples.fetchedAt(), List.copyOf(fields),
            List.of(), List.copyOf(laps), List.of(), "s/km", List.of(), raw, Map.copyOf(summary), fit);
    }
}
