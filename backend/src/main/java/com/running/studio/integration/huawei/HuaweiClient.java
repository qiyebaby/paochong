package com.running.studio.integration.huawei;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * 华为运动健康实验同步客户端（非官方）：借用华为运动健康 App 身份走中国区 OAuth，
 * 参考开源实现 and7ey/huawei_health 的协议：授权链接登录同意 → 粘贴回调 code →
 * healthcommon 换 token → healthdata 拉 sports_detail 分钟分段并重建运动记录。
 * 华为改协议即可能失效；不索要账号密码。
 */
@Component
public class HuaweiClient {
    static final String OAUTH_BASE = "https://oauth-login.cloud.huawei.com.cn/oauth2";
    static final String SESSION_HOST = "https://healthcommon.dbankcloud.cn";
    static final String APP_HOST = "https://healthdata.dbankcloud.cn";
    static final String HMS_APP_ID = "10414141";
    static final String APP_ID = "com.huawei.health";
    static final String APP_VERSION = "and_health_16.1.6.320";
    static final String REDIRECT_URI = "hms://redirect_url";
    static final String SCOPES = "https://www.huawei.com/auth/account/base.profile"
        + " https://www.huawei.com/healthkit/step.both"
        + " https://www.huawei.com/healthkit/activityrecord.both";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    public record Tokens(String accessToken, String refreshToken, String uid, String siteId,
                         long expiresAtMs, long refreshExpiresAtMs) {}
    public record Segment(long startMs, long endMs, long distanceM, long steps, double kcal,
                          Integer heartRate, Double latitude, Double longitude, Double altitudeM) {}
    public record HrPoint(long timeMs, int heartRate) {}
    public record Session(long startMs, long endMs, int sportType, long distanceM, long steps,
                          double kcal, long durationMin, Integer avgHr, Integer maxHr, Integer cadence,
                          Double totalAscentM, List<Segment> segments, List<HrPoint> heartRates) {}
    public record FetchResult(List<Session> sessions, String warning) {}
    public static class AuthExpired extends RuntimeException {}

    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    public HuaweiClient(ObjectMapper json) { this.json = json; }

    public String authorizationUrl() {
        return OAUTH_BASE + "/v3/authorize?client_id=" + HMS_APP_ID
            + "&response_type=code&access_type=offline&display=touch"
            + "&scope=" + URLEncoder.encode(SCOPES, StandardCharsets.UTF_8)
            + "&redirect_uri=" + URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8)
            + "&state=" + UUID.randomUUID().toString().substring(0, 8)
            + "&lang=zh&prompt=consent";
    }

    /** 从粘贴内容提取 code：完整 hms:// 回调、浏览器报错行或裸 code 均可。 */
    public static String extractCode(String answer) {
        if (answer == null) return null;
        String text = answer.trim().replaceAll("^[\"']|[\"']$", "");
        int idx = text.indexOf("code=");
        if (idx >= 0) {
            String tail = text.substring(idx + 5).split("[&'\"\\s]")[0];
            if (!tail.isEmpty()) return java.net.URLDecoder.decode(tail, StandardCharsets.UTF_8);
        }
        if (text.contains("://") || text.contains(" ") || text.isEmpty()) return null;
        return java.net.URLDecoder.decode(text, StandardCharsets.UTF_8);
    }

    public Tokens exchangeCode(String code) {
        var body = Map.of("authorizationCode", code, "appId", HMS_APP_ID);
        var resp = post(SESSION_HOST + "/commonAbility/userAccessToken/obtain", body, sessionHeaders(null));
        return applyTokens(resp, null);
    }

    public Tokens refresh(Tokens tokens) {
        if (tokens.refreshToken() == null || tokens.refreshToken().isEmpty()) throw new AuthExpired();
        if (tokens.refreshExpiresAtMs() > 0 && System.currentTimeMillis() > tokens.refreshExpiresAtMs())
            throw new AuthExpired();
        var body = Map.of("refreshToken", tokens.refreshToken(), "appId", HMS_APP_ID);
        var resp = post(SESSION_HOST + "/commonAbility/userAccessToken/refresh", body, sessionHeaders(tokens.uid()));
        return applyTokens(resp, tokens);
    }

    private Tokens applyTokens(JsonNode resp, Tokens prior) {
        ensureOk(resp);
        String access = resp.path("accessToken").asText("");
        if (access.isEmpty()) throw new ApiException(502, "华为授权失败：未返回访问令牌，请重新生成授权链接再试");
        long expireMs = resp.path("accessTokenExpireTime").asLong(0);
        if (expireMs <= 0) expireMs = System.currentTimeMillis() + 1800_000;
        String refresh = resp.path("refreshToken").asText("");
        long refreshExpire = prior != null ? prior.refreshExpiresAtMs() : 0;
        if (!refresh.isEmpty() && (prior == null || !refresh.equals(prior.refreshToken())))
            refreshExpire = System.currentTimeMillis() + 180L * 24 * 3600 * 1000;
        if (refresh.isEmpty() && prior != null) refresh = prior.refreshToken();
        String uid = resp.path("uid").asText(prior != null ? prior.uid() : "");
        String siteId = resp.hasNonNull("siteId") ? resp.path("siteId").asText()
            : (prior != null ? prior.siteId() : "");
        return new Tokens(access, refresh, uid, siteId, expireMs, refreshExpire);
    }

    /** 拉取 [start,end] 运动分段并重建为运动记录；ByTime 窗口上限 10 天。
     *  sports_detail 的 sportBasicInfos 只有距离/步数/卡路里/时长，没有心率与 GPS；
     *  心率另从 getHealthData type=7（动态心率，运动中约 1 分钟一个采样）按时间窗对齐。 */
    public FetchResult fetchSessions(Tokens tokens, LocalDate start, LocalDate end) {
        List<JsonNode> records = new ArrayList<>();
        var seen = new java.util.HashSet<String>();
        for (LocalDate w = start; !w.isAfter(end); w = w.plusDays(10)) {
            LocalDate wEnd = w.plusDays(9).isAfter(end) ? end : w.plusDays(9);
            var extra = new LinkedHashMap<String, Object>();
            extra.put("startTime", Integer.parseInt(w.format(DAY)));
            extra.put("endTime", Integer.parseInt(wEnd.format(DAY)));
            extra.put("queryType", 1); extra.put("dataType", 2);
            extra.put("sportTypes", List.of(1, 2, 3, 4, 9, 10, 14));
            var resp = dataPost(tokens, "/dataQuery/sport/getSportsDataByTime", extra);
            var data = resp.path("data");
            if (data.isObject()) data.forEach(rows -> {
                if (rows.isArray()) rows.forEach(r -> {
                    String id = r.path("dataId").asText("");
                    if (id.isEmpty() || seen.add(id)) records.add(r);
                });
            });
        }
        var sessions = reconstruct(records);
        String warning = null;
        try {
            var hr = fetchHeartRates(tokens, start, end);
            sessions = sessions.stream().map(sess -> withHeartRates(sess, hr)).toList();
            if (hr.isEmpty() && !sessions.isEmpty())
                warning = "华为云端未返回心率采样（getHealthData type=7 为空），本次只有距离/时长/卡路里/步频";
        } catch (AuthExpired e) { throw e; }
        catch (Exception e) {
            warning = "心率采样拉取失败：" + (e instanceof ApiException api ? api.getMessage() : "华为接口异常")
                + "；本次只有距离/时长/卡路里/步频";
        }
        return new FetchResult(sessions, warning);
    }

    /** getHealthData type=7 动态心率采样，10 天窗口；结构容错递归解析。 */
    List<HrPoint> fetchHeartRates(Tokens tokens, LocalDate start, LocalDate end) {
        var points = new java.util.TreeMap<Long, Integer>();
        for (LocalDate w = start; !w.isAfter(end); w = w.plusDays(10)) {
            LocalDate wEnd = w.plusDays(9).isAfter(end) ? end : w.plusDays(9);
            var extra = new LinkedHashMap<String, Object>();
            extra.put("startTime", Integer.parseInt(w.format(DAY)));
            extra.put("endTime", Integer.parseInt(wEnd.format(DAY)));
            extra.put("type", 7); extra.put("queryType", 1); extra.put("dataType", 2);
            var resp = dataPost(tokens, "/dataQuery/health/getHealthData", extra);
            collectHeartRates(resp.path("data"), points, 0);
        }
        return points.entrySet().stream().map(e -> new HrPoint(e.getKey(), e.getValue())).toList();
    }

    /** 容错解析：任意层级对象只要同时有时间字段与心率字段即视为采样点。 */
    static void collectHeartRates(JsonNode node, java.util.TreeMap<Long, Integer> out, int depth) {
        if (node == null || depth > 8) return;
        if (node.isArray()) { node.forEach(n -> collectHeartRates(n, out, depth + 1)); return; }
        if (!node.isObject()) return;
        long time = firstLong(node, "startTime", "time", "timestamp", "recordTime", "sampleTime", "endTime");
        Integer hr = firstPositive(node, "heartRate", "avgHeartRate", "dynamicHeartRate", "value", "hr");
        // value 太泛：仅当同级有心率语义键时才用 value
        if (hr != null && !node.hasNonNull("heartRate") && !node.hasNonNull("avgHeartRate")
            && !node.hasNonNull("dynamicHeartRate") && !node.hasNonNull("hr")) hr = null;
        if (time > 0 && hr != null && hr >= 30 && hr <= 230) {
            long ms = time < 10_000_000_000L ? time * 1000 : time;
            out.put(ms, hr);
        }
        node.forEach(n -> collectHeartRates(n, out, depth + 1));
    }
    private static long firstLong(JsonNode b, String... fields) {
        for (String f : fields) { long v = b.path(f).asLong(0); if (v > 0) return v; }
        return 0;
    }

    static Session withHeartRates(Session s, List<HrPoint> all) {
        var inside = all.stream().filter(h -> h.timeMs() >= s.startMs() - 60_000 && h.timeMs() <= s.endMs() + 60_000).toList();
        if (inside.isEmpty()) return s;
        int avg = (int) Math.round(inside.stream().mapToInt(HrPoint::heartRate).average().orElse(0));
        int max = inside.stream().mapToInt(HrPoint::heartRate).max().orElse(0);
        return new Session(s.startMs(), s.endMs(), s.sportType(), s.distanceM(), s.steps(), s.kcal(),
            s.durationMin(), s.avgHr() != null ? s.avgHr() : avg,
            s.maxHr() != null ? Math.max(s.maxHr(), max) : max, s.cadence(), s.totalAscentM(),
            s.segments(), inside);
    }

    /** 分钟分段重建：同分钟多设备只取最完整一条，间隔 15 分钟内拼成一次运动。
     *  保留每分钟分段（距离/步数）供采样曲线与公里分圈；步频=步数/分钟推导；
     *  basic 里若带心率/海拔/经纬度（部分设备）一并解析。 */
    static List<Session> reconstruct(List<JsonNode> records) {
        record Seg(long start, long end, JsonNode basic, JsonNode record, long weight) {}
        var byType = new java.util.TreeMap<Integer, java.util.TreeMap<Long, Seg>>();
        for (var r : records) {
            long start = r.path("startTime").asLong(0), end = r.path("endTime").asLong(0);
            if (start <= 0 || end <= 0) continue;
            var basic = r.path("sportBasicInfos").path(0);
            long weight = basic.path("distance").asLong(0) * 1000 + basic.path("steps").asLong(0);
            var minutes = byType.computeIfAbsent(r.path("sportType").asInt(0), k -> new java.util.TreeMap<>());
            long key = start / 60000;
            var old = minutes.get(key);
            if (old == null || weight > old.weight()) minutes.put(key, new Seg(start, end, basic, r, weight));
        }
        List<Session> out = new ArrayList<>();
        byType.forEach((type, minutes) -> {
            List<Segment> segs = new ArrayList<>();
            long startMs = 0, endMs = 0;
            for (var seg : minutes.values()) {
                if (!segs.isEmpty() && seg.start() - endMs > 15 * 60000) {
                    out.add(build(type, startMs, endMs, segs)); segs = new ArrayList<>();
                }
                if (segs.isEmpty()) startMs = seg.start();
                endMs = Math.max(endMs, seg.end());
                var b = seg.basic();
                Integer hr = firstPositive(b, "avgHeartRate", "heartRate", "avgHr");
                if (hr == null) hr = firstPositive(seg.record(), "avgHeartRate", "heartRate");
                segs.add(new Segment(seg.start(), seg.end(), b.path("distance").asLong(0),
                    b.path("steps").asLong(0), b.path("calorie").asDouble(0) / 1000.0, hr,
                    firstDouble(b, seg.record(), "latitude", "lat", "startLatitude"),
                    firstDouble(b, seg.record(), "longitude", "lon", "lng", "startLongitude"),
                    firstDouble(b, seg.record(), "altitude", "elevation", "height")));
            }
            if (!segs.isEmpty()) out.add(build(type, startMs, endMs, segs));
        });
        out.sort(java.util.Comparator.comparingLong(Session::startMs));
        return out;
    }

    private static Session build(int type, long startMs, long endMs, List<Segment> segs) {
        long dist = segs.stream().mapToLong(Segment::distanceM).sum();
        long steps = segs.stream().mapToLong(Segment::steps).sum();
        double kcal = segs.stream().mapToDouble(Segment::kcal).sum();
        long durMin = Math.max(1, Math.round((endMs - startMs) / 60000.0));
        var hrs = segs.stream().map(Segment::heartRate).filter(java.util.Objects::nonNull).toList();
        Integer avgHr = hrs.isEmpty() ? null : (int) Math.round(hrs.stream().mapToInt(Integer::intValue).average().orElse(0));
        Integer maxHr = hrs.isEmpty() ? null : hrs.stream().mapToInt(Integer::intValue).max().orElse(0);
        // 步频：总步数/运动分钟（华为 basic 无步频字段，分钟步数即 spm 口径）
        Integer cadence = steps > 0 ? (int) Math.round((double) steps / durMin) : null;
        if (cadence != null && (cadence < 40 || cadence > 260)) cadence = null;
        Double ascent = null;
        var alts = segs.stream().map(Segment::altitudeM).filter(java.util.Objects::nonNull).toList();
        if (alts.size() > 1) {
            double sum = 0;
            for (int i = 1; i < alts.size(); i++) sum += Math.max(0, alts.get(i) - alts.get(i - 1));
            ascent = Math.round(sum * 10) / 10.0;
        }
        return new Session(startMs, endMs, type, dist, steps, kcal, durMin, avgHr, maxHr,
            cadence, ascent, List.copyOf(segs), List.of());
    }
    private static Double firstDouble(JsonNode a, JsonNode b, String... fields) {
        for (String f : fields) {
            if (a.hasNonNull(f) && a.path(f).asDouble(0) != 0) return a.path(f).asDouble();
            if (b.hasNonNull(f) && b.path(f).asDouble(0) != 0) return b.path(f).asDouble();
        }
        return null;
    }
    private static Integer firstPositive(JsonNode b, String... fields) {
        for (String f : fields) { int v = b.path(f).asInt(0); if (v > 0) return v; }
        return null;
    }

    private JsonNode dataPost(Tokens tokens, String path, Map<String, Object> extra) {
        var body = new LinkedHashMap<String, Object>();
        body.put("token", tokens.accessToken()); body.put("tokenType", 2);
        body.put("appId", APP_ID); body.put("ts", System.currentTimeMillis()); body.put("source", 1);
        if (tokens.siteId() != null && !tokens.siteId().isEmpty()) {
            try { body.put("siteId", Long.parseLong(tokens.siteId())); }
            catch (NumberFormatException e) { body.put("siteId", tokens.siteId()); }
        }
        body.putAll(extra);
        var headers = new LinkedHashMap<String, String>();
        headers.put("Authorization", "Bearer " + tokens.accessToken());
        headers.put("x-token", tokens.accessToken());
        headers.put("x-token-type", "2"); headers.put("x-version", APP_VERSION);
        if (tokens.uid() != null && !tokens.uid().isEmpty()) headers.put("x-huid", tokens.uid());
        var resp = post(APP_HOST + path, body, headers);
        int code = resultCode(resp);
        if (code == 1002 || code == 1004 || code == 1005) throw new AuthExpired();
        ensureOk(resp);
        return resp;
    }

    private Map<String, String> sessionHeaders(String uid) {
        var h = new LinkedHashMap<String, String>();
        h.put("x-ts", String.valueOf(System.currentTimeMillis()));
        h.put("x-version", APP_VERSION);
        if (uid != null && !uid.isEmpty()) h.put("x-huid", uid);
        return h;
    }

    private JsonNode post(String url, Object body, Map<String, String> headers) {
        try {
            var builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json;charset=UTF-8")
                .header("Accept", "application/json")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 12) huawei-health-sync/1.0")
                .header("x-request-id", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
            headers.forEach(builder::header);
            var resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (resp.body() == null || resp.body().isBlank())
                throw new ApiException(502, "华为服务无响应，请稍后重试");
            return json.readTree(resp.body());
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(502, "连接华为失败，请检查网络/VPN后重试"); }
    }

    private static int resultCode(JsonNode resp) {
        for (String k : List.of("resultCode", "code", "retCode"))
            if (resp.hasNonNull(k)) return resp.path(k).asInt(0);
        return 0;
    }
    private static void ensureOk(JsonNode resp) {
        int code = resultCode(resp);
        if (code == 0) return;
        if (code == 20020001) throw new ApiException(400, "授权码无效或已过期，请重新生成授权链接完成授权后尽快粘贴");
        if (code == 20020003 || code == 1002 || code == 1004 || code == 1005) throw new AuthExpired();
        String desc = resp.path("resultDesc").asText(resp.path("errorMsg").asText(""));
        throw new ApiException(502, "华为接口返回错误 " + code + (desc.isEmpty() ? "" : "：" + desc));
    }
}
