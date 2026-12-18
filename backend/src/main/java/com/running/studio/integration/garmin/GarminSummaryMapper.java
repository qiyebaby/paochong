package com.running.studio.integration.garmin;

import com.fasterxml.jackson.databind.JsonNode;
import com.running.studio.activity.entity.RunningActivity;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Garmin activity-list units: metres, seconds, watts, steps/minute; stride length is centimetres. */
@Component
public class GarminSummaryMapper {
    public Map<String, BigDecimal> summary(JsonNode row) {
        var values = new LinkedHashMap<String, BigDecimal>();
        put(values, row, "distanceM", 0, 10000000, "distance");
        put(values, row, "durationS", 1, 604800, "duration");
        put(values, row, "movingDurationS", 1, 604800, "movingDuration");
        put(values, row, "averageHeartRate", 1, 300, "averageHR");
        put(values, row, "maxHeartRate", 1, 300, "maxHR");
        put(values, row, "averageCadence", 1, 300, "averageRunningCadenceInStepsPerMinute", "averageBikingCadenceInRevPerMinute");
        put(values, row, "totalAscent", 0, 100000, "elevationGain");
        put(values, row, "totalDescentM", 0, 100000, "elevationLoss");
        put(values, row, "calories", 0, 100000, "calories");
        put(values, row, "vo2max", 1, 100, "vO2MaxValue", "vo2MaxValue");
        put(values, row, "trainingLoadValue", 0, 100000, "activityTrainingLoad");
        put(values, row, "averagePowerW", 0, 10000, "avgPower", "averagePower");
        put(values, row, "averageStrideLengthM", 1, 1000, "avgStrideLength");
        values.computeIfPresent("averageStrideLengthM", (key, value) -> value.movePointLeft(2));
        put(values, row, "aerobicTrainingEffect", 0, 5, "trainingEffect", "aerobicTrainingEffect");
        put(values, row, "anaerobicTrainingEffect", 0, 5, "anaerobicTrainingEffect");
        put(values, row, "averageGroundContactTimeMs", 1, 2000, "avgGroundContactTime");
        put(values, row, "averageVerticalOscillationCm", 0, 50, "avgVerticalOscillation");
        put(values, row, "averageVerticalRatio", 0, 50, "avgVerticalRatio");
        var speed = number(row, 0.01, 100, "averageSpeed");
        if (speed != null) values.put("deviceAveragePaceSeconds", BigDecimal.valueOf(1000).divide(speed, 3, RoundingMode.HALF_UP));
        var moving = values.get("movingDurationS");
        var total = values.get("durationS");
        if (moving != null && total != null && moving.compareTo(total) > 0) values.remove("movingDurationS");
        return Map.copyOf(values);
    }

    private void put(Map<String, BigDecimal> values, JsonNode row, String target, double min, double max, String... names) {
        var value = number(row, min, max, names);
        if (value != null) values.put(target, value);
    }

    private BigDecimal number(JsonNode row, double min, double max, String... names) {
        for (String name : names) {
            var node = row.path(name);
            if (!node.isNumber() && !node.isTextual()) continue;
            try {
                var value = new BigDecimal(node.asText().trim());
                if (value.compareTo(BigDecimal.valueOf(min)) >= 0 && value.compareTo(BigDecimal.valueOf(max)) <= 0) return value;
            } catch (NumberFormatException ignored) { /* Missing or invalid values never erase saved metrics. */ }
        }
        return null;
    }

    public record Training(String code, String label, String english) {}
    public Training training(JsonNode row) {
        String label = row.path("trainingEffectLabel").asText("").toUpperCase(java.util.Locale.ROOT);
        return switch (label) {
            case "RECOVERY" -> new Training("RECOVERY", "恢复", "Recovery");
            case "BASE", "AEROBIC_BASE" -> new Training("BASE", "基础", "Base");
            case "TEMPO", "AEROBIC_TEMPO" -> new Training("TEMPO", "节奏跑", "Tempo");
            case "THRESHOLD", "AEROBIC_THRESHOLD" -> new Training("THRESHOLD", "乳酸阈值", "Threshold");
            case "VO2MAX", "AEROBIC_CAPACITY" -> new Training("VO2MAX", "最大摄氧量训练", "VO₂max");
            case "ANAEROBIC_CAPACITY" -> new Training("ANAEROBIC_POWER", "无氧能力", "Anaerobic Power");
            case "SPEED", "ANAEROBIC_SPEED" -> new Training("SPEED", "速度", "Speed");
            default -> null;
        };
    }

    public void apply(RunningActivity row, Map<String, BigDecimal> values) {
        if (values.containsKey("durationS")) row.setDurationS(values.get("durationS").setScale(0, RoundingMode.HALF_UP).intValue());
        values.forEach((key, value) -> {
            int integer = value.setScale(0, RoundingMode.HALF_UP).intValue();
            switch (key) {
                case "distanceM" -> row.setDistanceM(value);
                case "durationS" -> row.setDurationS(integer);
                case "movingDurationS" -> { if (row.getDurationS() == null || integer <= row.getDurationS()) row.setMovingDurationS(integer); }
                case "averageHeartRate" -> row.setAverageHeartRate(integer);
                case "maxHeartRate" -> row.setMaxHeartRate(integer);
                case "averageCadence" -> row.setAverageCadence(integer);
                case "totalAscent" -> row.setTotalAscent(value);
                case "calories" -> row.setCalories(value);
                case "vo2max" -> row.setVo2max(value);
                case "trainingLoadValue" -> row.setTrainingLoadValue(value);
                default -> { /* Extended metrics remain in the detail snapshot. */ }
            }
        });
    }
}
