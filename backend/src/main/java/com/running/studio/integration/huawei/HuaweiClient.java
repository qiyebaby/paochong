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
    public record Session(long startMs, long endMs, int sportType, long distanceM, long steps,
                          double kcal, long durationMin, Integer avgHr, Integer cadence) {}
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

    /** 拉取 [start,end] 运动分段并重建为运动记录；ByTime 窗口上限 10 天。 */
    public List<Session> fetchSessions(Tokens tokens, LocalDate start, LocalDate end) {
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
        return reconstruct(records);
    }

    /** 分钟分段重建：同分钟多设备只取最完整一条，间隔 15 分钟内拼成一次运动。 */
    static List<Session> reconstruct(List<JsonNode> records) {
        record Seg(long start, long end, JsonNode basic, long weight) {}
        var byType = new java.util.TreeMap<Integer, java.util.TreeMap<Long, Seg>>();
        for (var r : records) {
            long start = r.path("startTime").asLong(0), end = r.path("endTime").asLong(0);
            if (start <= 0 || end <= 0) continue;
            var basic = r.path("sportBasicInfos").path(0);
            long weight = basic.path("distance").asLong(0) * 1000 + basic.path("steps").asLong(0);
            var minutes = byType.computeIfAbsent(r.path("sportType").asInt(0), k -> new java.util.TreeMap<>());
            long key = start / 60000;
            var old = minutes.get(key);
            if (old == null || weight > old.weight()) minutes.put(key, new Seg(start, end, basic, weight));
        }
        List<Session> out = new ArrayList<>();
        byType.forEach((type, minutes) -> {
            Session cur = null; long hrSum = 0, hrCnt = 0, cadSum = 0, cadCnt = 0;
            for (var seg : minutes.values()) {
                var b = seg.basic();
                long dist = b.path("distance").asLong(0), steps = b.path("steps").asLong(0);
                double kcal = b.path("calorie").asDouble(0) / 1000.0;
                long dur = b.path("duration").asLong(0);
                Integer hr = firstPositive(b, "avgHeartRate", "heartRate", "avgHr");
                Integer cad = firstPositive(b, "avgCadence", "cadence", "stepFrequency");
                if (cur != null && seg.start() - cur.endMs() <= 15 * 60000) {
                    cur = new Session(cur.startMs(), Math.max(cur.endMs(), seg.end()), type,
                        cur.distanceM() + dist, cur.steps() + steps, cur.kcal() + kcal,
                        cur.durationMin() + dur, null, null);
                } else {
                    if (cur != null) out.add(withAvg(cur, hrSum, hrCnt, cadSum, cadCnt));
                    hrSum = hrCnt = cadSum = cadCnt = 0;
                    cur = new Session(seg.start(), seg.end(), type, dist, steps, kcal, dur, null, null);
                }
                if (hr != null) { hrSum += hr; hrCnt++; }
                if (cad != null) { cadSum += cad; cadCnt++; }
            }
            if (cur != null) out.add(withAvg(cur, hrSum, hrCnt, cadSum, cadCnt));
        });
        out.sort(java.util.Comparator.comparingLong(Session::startMs));
        return out;
    }

    private static Session withAvg(Session s, long hrSum, long hrCnt, long cadSum, long cadCnt) {
        return new Session(s.startMs(), s.endMs(), s.sportType(), s.distanceM(), s.steps(), s.kcal(),
            s.durationMin(), hrCnt > 0 ? (int) (hrSum / hrCnt) : null,
            cadCnt > 0 ? (int) (cadSum / cadCnt) : null);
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
        catch (Exception e) { throw new ApiException(502, "连接华为服务失败，请检查网络后重试"); }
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
