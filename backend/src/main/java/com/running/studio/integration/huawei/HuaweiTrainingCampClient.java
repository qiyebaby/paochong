package com.running.studio.integration.huawei;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Component;

/**
 * 华为训练营（health.cloud.huawei.com/TrainingCamp）网页端数据接口。
 * 接口与字段契约参考开源项目 huawei-training-camp-mcp-connector 已验证的真实 API：
 * POST hihealthbase-drcn.things.dbankcloud.cn/healthrunninggroup/v1/activityRecord:query
 * 列表与详情同端点（详情带 activityType/detailDataType），顶层返回 list，
 * 记录级时间毫秒、采样点时间纳秒。认证为网页登录会话的 Authorization + x-client-id。
 * 非官方接口，可能被华为变更；失败明确抛错不静默。
 */
@Component
public class HuaweiTrainingCampClient {
    static final String BASE = "https://hihealthbase-drcn.things.dbankcloud.cn/healthrunninggroup/v1";
    static final List<String> DETAIL_TYPES = List.of(
        "com.huawei.instantaneous.exercise_heart_rate",
        "com.huawei.instantaneous.steps.rate",
        "com.huawei.instantaneous.speed",
        "com.huawei.instantaneous.altitude",
        "com.huawei.instantaneous.location.sample",
        "com.huawei.continuous.run.posture",
        "com.huawei.analog_power",
        "com.huawei.instantaneous.power.sample");
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    public HuaweiTrainingCampClient(ObjectMapper json) { this.json = json; }

    public record Credentials(String authorization, String clientId, String version, String cookie, String refreshToken) {
        public Credentials(String authorization, String clientId, String version, String cookie) {
            this(authorization, clientId, version, cookie, null);
        }
    }
    public record TcRecord(String activityId, int activityType, long startMs, long endMs, Long activeSeconds,
                           Double distanceM, Double calories, Double ascentM, Double descentM, Long steps,
                           Integer avgHr, Integer maxHr, Double avgPace, Double vo2Max, Double trainingLoad, Double avgPowerW) {
        public TcRecord(String activityId, int activityType, long startMs, long endMs, Long activeSeconds,
                        Double distanceM, Double calories, Double ascentM, Double descentM, Long steps,
                        Integer avgHr, Integer maxHr, Double avgPace, Double vo2Max, Double trainingLoad) {
            this(activityId, activityType, startMs, endMs, activeSeconds, distanceM, calories, ascentM,
                descentM, steps, avgHr, maxHr, avgPace, vo2Max, trainingLoad, null);
        }
    }
    public record Point(long timeMs, Map<String, Double> values) {}
    public static class AuthExpired extends RuntimeException { AuthExpired(String m) { super(m); } }
    public static class TcError extends RuntimeException { TcError(String m) { super(m); } }

    /** 从粘贴的请求头文本（整段复制或逐行 name: value）提取所需头；缺失返回 null 字段由调用方提示。 */
    public static Credentials parseHeaders(String text) {
        if (text == null) return new Credentials(null, null, null, null);
        Map<String, String> map = new HashMap<>();
        for (String line : text.split("\\R")) {
            int i = line.indexOf(':');
            if (i <= 0) continue;
            String name = line.substring(0, i).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(i + 1).trim();
            if (!value.isEmpty()) map.put(name, value);
        }
        String auth = map.get("authorization");
        if (auth == null) {
            // 也接受只粘贴 Bearer token 本身
            String t = text.trim();
            if (t.regionMatches(true, 0, "Bearer ", 0, 7) && !t.contains("\n")) auth = t;
        }
        return new Credentials(auth, map.get("x-client-id"), map.get("x-version"), map.get("cookie"),
            map.getOrDefault("x-refresh-token", map.get("refresh-token")));
    }

    private JsonNode post(Credentials cred, Map<String, Object> payload) {
        try {
            var builder = HttpRequest.newBuilder(URI.create(BASE + "/activityRecord:query"))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .header("Authorization", cred.authorization())
                .header("x-client-id", cred.clientId());
            if (cred.version() != null) builder.header("x-version", cred.version());
            if (cred.cookie() != null) builder.header("Cookie", cred.cookie());
            var response = http.send(builder.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build(),
                HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 401 || response.statusCode() == 403)
                throw new AuthExpired("训练营登录已失效（HTTP " + response.statusCode() + "），请重新登录训练营并粘贴新的请求头");
            if (response.statusCode() >= 400)
                throw new TcError("训练营接口返回 HTTP " + response.statusCode() + "：" + truncate(response.body()));
            var root = json.readTree(response.body());
            validateBody(root);
            return root;
        } catch (AuthExpired | TcError e) { throw e; }
        catch (Exception e) { throw new TcError("训练营接口请求失败：" + e.getMessage()); }
    }
    /** 华为接口常以 HTTP 200 + 业务错误码返回，须校验否则无效凭证也会误报连接成功。 */
    static void validateBody(JsonNode root) {
        if (root == null || !root.isObject()) return;
        for (String field : List.of("code", "resultCode", "errorCode", "retCode", "statusCode")) {
            JsonNode v = root.get(field);
            if (v == null || v.isNull()) continue;
            String code = v.asText("").trim();
            if (code.isEmpty() || code.equals("0") || code.equalsIgnoreCase("success") || code.equals("200")) continue;
            String msg = root.path("message").asText(root.path("errorMessage").asText(root.path("msg").asText("")));
            if (code.equals("401") || code.equals("403") || msg.toLowerCase(Locale.ROOT).contains("token")
                    || msg.contains("失效") || msg.contains("未登录") || msg.contains("授权"))
                throw new AuthExpired("训练营登录已失效，请重新登录训练营后再连接" + (msg.isBlank() ? "" : "：" + msg));
            throw new TcError("训练营接口返回错误 " + code + (msg.isBlank() ? "" : "：" + msg));
        }
    }
    private static String truncate(String s) { return s == null ? "" : s.substring(0, Math.min(200, s.length())); }

    public List<TcRecord> queryRecords(Credentials cred, long startMs, long endMs, int limit) {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("startTime", String.valueOf(startMs));
        payload.put("endTime", String.valueOf(endMs));
        payload.put("limit", limit);
        payload.put("order", "endTimeDesc");
        return parseRecords(post(cred, payload));
    }

    /** 单条详情采样：返回 dataType -> 点列表（时间已换算毫秒）。 */
    public Map<String, List<Point>> queryDetail(Credentials cred, TcRecord record) {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("startTime", String.valueOf(record.startMs()));
        payload.put("endTime", String.valueOf(record.endMs()));
        payload.put("activityType", String.valueOf(record.activityType()));
        payload.put("detailDataType", DETAIL_TYPES);
        payload.put("highFreqDetailsPreferred", true);
        return parseDetail(post(cred, payload));
    }

    static List<TcRecord> parseRecords(JsonNode root) {
        JsonNode list = root;
        if (root != null && root.isObject()) {
            for (String key : List.of("activityRecords", "records", "activityRecordList", "list", "data"))
                if (root.path(key).isArray()) { list = root.path(key); break; }
        }
        List<TcRecord> out = new ArrayList<>();
        if (list == null || !list.isArray()) return out;
        for (JsonNode raw : list) {
            long start = raw.path("startTime").asLong(0);
            if (start <= 0) continue;
            JsonNode summary = raw.path("activitySummary");
            JsonNode dataSummary = summary.has("dataSummary") ? summary.path("dataSummary") : raw.path("dataSummary");
            Map<String, Map<String, Double>> stats = summaryMap(dataSummary);
            JsonNode perf = summary.has("performanceSummary") ? summary.path("performanceSummary") : raw.path("performanceSummary");
            JsonNode pace = summary.path("paceSummary");
            long end = raw.path("endTime").asLong(start);
            Long active = raw.hasNonNull("activeTime") ? raw.path("activeTime").asLong() : null;
            // activeTime 真实契约为毫秒（大值）或秒（小值），按量级归一
            Long activeSeconds = active == null ? null : (active > 100_000 ? active / 1000 : active);
            out.add(new TcRecord(
                textOrNull(raw, "activityId", "id"),
                raw.path("activityType").asInt(raw.path("type").asInt(0)),
                start, end, activeSeconds,
                field(stats, "com.huawei.continuous.distance.total", "distance", "totalDistance", "value", "sum"),
                field(stats, "com.huawei.continuous.calories.burnt.total", "calories_total", "caloriesTotal", "totalCalories"),
                field(stats, "com.huawei.continuous.altitude.statistics", "ascent_total", "ascentTotal", "totalAscent", "ascent"),
                field(stats, "com.huawei.continuous.altitude.statistics", "descent_total", "descentTotal", "totalDescent", "descent"),
                longField(stats, "com.huawei.continuous.steps.total", "steps", "stepCount", "totalSteps"),
                intField(stats, "com.huawei.continuous.heart_rate.statistics", "averageHeartRate", "avgHeartRate", "average", "avg"),
                intField(stats, "com.huawei.continuous.heart_rate.statistics", "maxHeartRate", "max"),
                pace.hasNonNull("avgPace") ? pace.path("avgPace").asDouble() : null,
                perf.hasNonNull("vo2Max") ? perf.path("vo2Max").asDouble() : null,
                perf.hasNonNull("aerobicTrainingStress") ? perf.path("aerobicTrainingStress").asDouble() : null,
                avgPower(stats)));
        }
        return out;
    }

    static Map<String, List<Point>> parseDetail(JsonNode root) {
        Map<String, List<Point>> out = new LinkedHashMap<>();
        JsonNode detail = root;
        if (root != null && root.isArray()) detail = root.isEmpty() ? null : root.get(0);
        if (detail == null) return out;
        JsonNode collectors = detail.has("details") ? detail.path("details") : detail.path("detailData");
        if (!collectors.isArray()) return out;
        for (JsonNode collector : collectors) {
            for (JsonNode sp : collector.path("samplePoints")) {
                String type = sp.path("dataTypeName").asText("");
                long ns = sp.path("startTime").asLong(0);
                if (type.isEmpty() || ns <= 0) continue;
                Map<String, Double> values = new LinkedHashMap<>();
                for (JsonNode v : sp.path("value")) {
                    String name = v.path("fieldName").asText("");
                    if (name.isEmpty()) continue;
                    for (String key : List.of("floatValue", "integerValue", "longValue", "doubleValue"))
                        if (v.hasNonNull(key)) { values.put(name, v.path(key).asDouble()); break; }
                }
                if (!values.isEmpty())
                    out.computeIfAbsent(type, k -> new ArrayList<>()).add(new Point(ns / 1_000_000, values));
            }
        }
        out.values().forEach(l -> l.sort(Comparator.comparingLong(Point::timeMs)));
        return out;
    }

    /** 平均功率概要：模拟功率统计（avgAnalogPower）优先，其次功率统计；跑步记录可能没有。 */
    private static Double avgPower(Map<String, Map<String, Double>> stats) {
        Double v = field(stats, "com.huawei.analog_power.statistics", "avgAnalogPower", "averageAnalogPower", "avgPower", "average");
        if (v == null) v = field(stats, "com.huawei.continuous.power.statistics",
            "avgPower", "averagePower", "avgAnalogPower", "average");
        return v != null && v > 0 && v <= 2000 ? v : null;
    }
    /** JWT exp（秒）解析：无 exp/非 JWT 返回 null。只读时间戳不验签。 */
    public static Long jwtExpiresAtMs(String authorization) {
        try {
            String token = authorization == null ? "" : authorization.replaceFirst("(?i)^Bearer\\s+", "").trim();
            String[] parts = token.split("\\.");
            if (parts.length < 2) return null;
            var payload = new ObjectMapper().readTree(java.util.Base64.getUrlDecoder().decode(parts[1]));
            long exp = payload.path("exp").asLong(0);
            return exp > 0 ? exp * 1000 : null;
        } catch (Exception e) { return null; }
    }
    /**
     * 尽力刷新会话：书签捕获到 refresh token 时尝试华为 OAuth 刷新端点（公开客户端方式）。
     * 训练营 client 是否允许无 secret 刷新未经真实账号验证，失败返回 null 由调用方保活/提醒兜底，
     * 不索要账号密码、不绕过验证码。
     */
    public Credentials tryRefresh(Credentials cred) {
        if (cred.refreshToken() == null || cred.refreshToken().isBlank()) return null;
        for (String endpoint : List.of(
                "https://oauth-login.cloud.huawei.com/oauth2/v3/token",
                "https://oauth-login.cloud.huawei.com/oauth2/v2/token")) {
            try {
                String form = "grant_type=refresh_token&refresh_token="
                    + java.net.URLEncoder.encode(cred.refreshToken(), java.nio.charset.StandardCharsets.UTF_8)
                    + "&client_id=" + java.net.URLEncoder.encode(cred.clientId(), java.nio.charset.StandardCharsets.UTF_8);
                var request = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form)).build();
                var response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 400) continue;
                var root = json.readTree(response.body());
                String access = root.path("access_token").asText("");
                if (access.isBlank()) continue;
                String refresh = root.path("refresh_token").asText("");
                return new Credentials("Bearer " + access, cred.clientId(), cred.version(), cred.cookie(),
                    refresh.isBlank() ? cred.refreshToken() : refresh);
            } catch (Exception ignored) { /* 尝试下一端点 */ }
        }
        return null;
    }
    private static Map<String, Map<String, Double>> summaryMap(JsonNode dataSummary) {
        Map<String, Map<String, Double>> result = new HashMap<>();
        if (dataSummary == null) return result;
        if (dataSummary.isObject()) dataSummary.properties().forEach(e -> result.put(e.getKey(), fieldsOf(e.getValue())));
        else if (dataSummary.isArray()) for (JsonNode item : dataSummary) {
            String name = item.path("dataTypeName").asText("");
            if (!name.isEmpty()) result.put(name, fieldsOf(item));
        }
        return result;
    }
    private static Map<String, Double> fieldsOf(JsonNode item) {
        Map<String, Double> fields = new HashMap<>();
        for (JsonNode v : item.path("value")) {
            String name = v.path("fieldName").asText("");
            if (name.isEmpty()) continue;
            for (String key : List.of("floatValue", "integerValue", "longValue", "doubleValue"))
                if (v.hasNonNull(key)) { fields.put(name, v.path(key).asDouble()); break; }
        }
        return fields;
    }
    private static Double field(Map<String, Map<String, Double>> stats, String type, String... names) {
        var fields = stats.getOrDefault(type, Map.of());
        for (String n : names) if (fields.containsKey(n)) return fields.get(n);
        return null;
    }
    private static Integer intField(Map<String, Map<String, Double>> stats, String type, String... names) {
        Double v = field(stats, type, names); return v == null ? null : (int) Math.round(v);
    }
    private static Long longField(Map<String, Map<String, Double>> stats, String type, String... names) {
        Double v = field(stats, type, names); return v == null ? null : Math.round(v);
    }
    private static String textOrNull(JsonNode node, String... keys) {
        for (String k : keys) if (node.hasNonNull(k) && !node.path(k).asText().isEmpty()) return node.path(k).asText();
        return null;
    }
}
