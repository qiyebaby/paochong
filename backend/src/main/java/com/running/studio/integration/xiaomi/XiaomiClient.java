package com.running.studio.integration.xiaomi;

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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * 小米运动健康非官方云协议客户端（实验）。小米未向个人开放官方 API，
 * 本实现参考开源项目 mifit / mi-fitness-mcp-cn 的中国区协议说明：
 * 扫码登录（account.xiaomi.com longPolling）→ STS 换 miothealth 服务 token →
 * 签名加密请求 hlth.io.mi.com 运动记录接口。协议随时可能被小米变更而失效。
 * 凭证只在本机后端流转，不写日志、不回传前端。
 */
@Component
public class XiaomiClient {
    static final String SID = "miothealth";
    private static final String ACCOUNT = "https://account.xiaomi.com";
    private static final String HEALTH_HOST = "https://hlth.io.mi.com/";
    private static final String SPORT_PATH = "/app/v1/data/get_sport_records_by_time";
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();

    public XiaomiClient(ObjectMapper json) { this.json = json; }

    public record QrChallenge(String loginUrl, String qrPayload, String lpUrl, String deviceId) {}
    public record Session(String userId, String cUserId, String serviceToken, String ssecurity,
                          String passToken, String deviceId) {}
    public static class AuthExpired extends RuntimeException {
        AuthExpired(String m) { super(m); }
    }

    private HttpResponse<String> get(String url, Map<String, String> cookies, Duration timeout) {
        var builder = HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36");
        if (cookies != null && !cookies.isEmpty()) {
            builder.header("Cookie", cookies.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("; ")));
        }
        try {
            return http.send(builder.GET().build(), HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new ApiException(502, "无法连接小米服务器，请检查网络后重试");
        }
    }

    private JsonNode parseAccountBody(String body, String what) {
        String text = body == null ? "" : body.trim();
        if (text.startsWith("&&&START&&&")) text = text.substring(11);
        try {
            var node = json.readTree(text);
            if (!node.isObject()) throw new IllegalArgumentException();
            return node;
        } catch (Exception e) {
            throw new ApiException(502, what + "返回了无法识别的数据，小米协议可能已变更");
        }
    }

    private static String text(JsonNode node, String field) {
        var v = node.get(field);
        return v == null || v.isNull() ? "" : v.asText("").trim();
    }

    private static Map<String, String> responseCookies(HttpResponse<String> response) {
        var cookies = new LinkedHashMap<String, String>();
        for (String header : response.headers().allValues("set-cookie")) {
            String pair = header.split(";", 2)[0];
            int eq = pair.indexOf('=');
            if (eq > 0) cookies.putIfAbsent(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
        }
        return cookies;
    }

    /** 申请扫码登录会话，返回给前端展示的二维码内容与后端长轮询地址。 */
    public QrChallenge requestQr() {
        String deviceId = Long.toHexString(new java.security.SecureRandom().nextLong()).toUpperCase();
        if (deviceId.length() > 16) deviceId = deviceId.substring(0, 16);
        var response = get(ACCOUNT + "/longPolling/loginUrl?sid=" + SID + "&_json=true",
            Map.of("deviceId", deviceId), Duration.ofSeconds(30));
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new ApiException(502, "小米扫码登录申请失败（HTTP " + response.statusCode() + "）");
        var payload = parseAccountBody(response.body(), "小米扫码登录");
        if (payload.path("code").asInt(-1) != 0)
            throw new ApiException(502, "小米拒绝了扫码登录申请，请稍后重试");
        String loginUrl = text(payload, "loginUrl"), qr = text(payload, "qr"), lp = text(payload, "lp");
        if (loginUrl.isEmpty() || qr.isEmpty() || lp.isEmpty())
            throw new ApiException(502, "小米扫码登录响应不完整，协议可能已变更");
        return new QrChallenge(loginUrl, qr, lp, deviceId);
    }

    /** 长轮询等待用户确认：小米票据有效期 300 秒，lp 可能提前返回空/超时，循环续挂至票据过期。 */
    public Session pollQr(QrChallenge challenge) {
        long deadline = System.currentTimeMillis() + 290_000;
        while (true) {
            long remain = deadline - System.currentTimeMillis();
            if (remain <= 0) throw new ApiException(409, "二维码已过期，请重新生成");
            try {
                var response = get(challenge.lpUrl(), Map.of("deviceId", challenge.deviceId()),
                    Duration.ofMillis(Math.min(remain, 130_000)));
                String body = response.body() == null ? "" : response.body().trim();
                if (body.isEmpty() || body.equals("&&&START&&&")) continue;
                return loginResult(response, Map.of(), challenge.deviceId(), "扫码登录");
            } catch (ApiException e) {
                if (e.getMessage() != null && e.getMessage().contains("无法连接小米服务器")
                        && System.currentTimeMillis() < deadline) continue;
                throw e;
            }
        }
    }

    /** 用保存的 passToken 续期服务 token，免重新扫码。 */
    public Session renew(Session old) {
        if (old.passToken() == null || old.passToken().isBlank() || old.userId() == null)
            throw new AuthExpired("小米登录已失效，请重新扫码");
        var cookies = new LinkedHashMap<String, String>();
        cookies.put("userId", old.userId());
        cookies.put("passToken", old.passToken());
        if (old.deviceId() != null && !old.deviceId().isBlank()) cookies.put("deviceId", old.deviceId());
        var response = get(ACCOUNT + "/pass/serviceLogin?sid=" + SID + "&_json=true", cookies, Duration.ofSeconds(30));
        try {
            return loginResult(response, Map.of("userId", old.userId(), "passToken", old.passToken()),
                old.deviceId(), "小米登录续期");
        } catch (ApiException e) {
            throw new AuthExpired("小米登录已失效，请重新扫码");
        }
    }

    private Session loginResult(HttpResponse<String> response, Map<String, String> known, String deviceId, String what) {
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new ApiException(502, what + "失败（HTTP " + response.statusCode() + "）");
        var payload = parseAccountBody(response.body(), what);
        if (payload.path("code").asInt(-1) != 0)
            throw new ApiException(502, what + "被小米拒绝，请重新扫码");
        if (payload.path("securityStatus").asInt(0) != 0)
            throw new ApiException(409, "小米要求额外安全确认，请在手机上完成确认后重新扫码");
        var cookies = responseCookies(response);
        java.util.function.Function<String, String> pick = name -> {
            String v = text(payload, name);
            if (v.isEmpty()) v = cookies.getOrDefault(name, "");
            if (v.isEmpty()) v = known.getOrDefault(name, "");
            return v;
        };
        String userId = pick.apply("userId"), passToken = pick.apply("passToken"), cUserId = pick.apply("cUserId");
        String ssecurity = text(payload, "ssecurity"), location = text(payload, "location");
        String nonce = text(payload, "nonce");
        if (nonce.isEmpty() && payload.has("nonce")) nonce = String.valueOf(payload.path("nonce").asLong());
        if (userId.isEmpty() || passToken.isEmpty() || cUserId.isEmpty() || ssecurity.isEmpty()
                || location.isEmpty() || nonce.isEmpty() || nonce.equals("0"))
            throw new ApiException(502, what + "响应不完整，协议可能已变更");
        return exchangeSts(userId, cUserId, passToken, ssecurity, nonce, location, deviceId);
    }

    private Session exchangeSts(String userId, String cUserId, String passToken, String ssecurity,
                                String nonce, String location, String deviceId) {
        if (!location.startsWith("https://"))
            throw new ApiException(502, "小米登录跳转地址异常，已拒绝");
        String url = location + (location.contains("?") ? "&" : "?")
            + "clientSign=" + URLEncoder.encode(XiaomiCrypto.clientSign(nonce, ssecurity), StandardCharsets.UTF_8)
            + "&_userIdNeedEncrypt=true";
        var response = get(url, Map.of(), Duration.ofSeconds(30));
        if (response.statusCode() != 200 && response.statusCode() != 302)
            throw new ApiException(502, "小米服务授权失败（HTTP " + response.statusCode() + "）");
        var cookies = responseCookies(response);
        String token = cookies.getOrDefault(SID + "_serviceToken", cookies.getOrDefault("serviceToken", ""));
        if (token.isEmpty()) throw new ApiException(502, "小米服务授权未返回令牌，协议可能已变更");
        return new Session(userId, cUserId, token, ssecurity, passToken, deviceId);
    }

    /**
     * 拉取时间窗内运动记录（中国区）。返回每条记录的 value 对象（已二次解码），
     * 附带外层 time。401 时抛 AuthExpired，由上层续期后重试一次。
     */
    public List<JsonNode> fetchSportRecords(Session session, long startEpochS, long endEpochS) {
        var rows = new ArrayList<JsonNode>();
        String nextKey = null;
        for (int page = 0; page < 20; page++) {
            var data = new LinkedHashMap<String, Object>();
            data.put("start_time", startEpochS - 1);
            data.put("end_time", endEpochS);
            data.put("reverse", true);
            data.put("limit", 50);
            if (nextKey != null) data.put("next_key", nextKey);
            JsonNode payload = signedGet(session, SPORT_PATH, data);
            JsonNode result = payload.has("result") ? payload.get("result") : payload;
            JsonNode list = result.path("sport_records");
            if (list.isArray()) {
                for (JsonNode entry : list) {
                    long outer = entry.path("time").asLong(0);
                    if (outer < startEpochS || outer > endEpochS) continue;
                    if (entry.path("deleted").asBoolean(false)) continue;
                    String value = text(entry, "value");
                    if (value.isEmpty()) continue;
                    try {
                        var decoded = json.readTree(value);
                        if (decoded.isObject()) rows.add(decoded);
                    } catch (Exception ignored) { /* 单条损坏跳过，不拖垮整批 */ }
                }
            }
            if (!result.path("has_more").asBoolean(false)) break;
            String nk = text(result, "next_key");
            if (nk.isEmpty() || nk.equals(nextKey)) break;
            nextKey = nk;
        }
        return rows;
    }

    private JsonNode signedGet(Session session, String path, Map<String, Object> data) {
        String nonce = XiaomiCrypto.generateNonce();
        String dataJson;
        try { dataJson = json.writeValueAsString(data); }
        catch (Exception e) { throw new IllegalStateException(e); }
        var params = XiaomiCrypto.encryptParams("GET", path, Map.of("data", dataJson), nonce, session.ssecurity());
        String query = params.entrySet().stream()
            .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
            .collect(Collectors.joining("&"));
        var cookies = new LinkedHashMap<String, String>();
        cookies.put("serviceToken", session.serviceToken());
        cookies.put("cUserId", session.cUserId());
        if (session.userId() != null) cookies.put("userId", session.userId());
        var builder = HttpRequest.newBuilder(URI.create(HEALTH_HOST + path.substring(1) + "?" + query))
            .timeout(Duration.ofSeconds(30))
            .header("Cookie", cookies.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("; ")))
            .header("region_tag", "cn");
        HttpResponse<String> response;
        try {
            response = http.send(builder.GET().build(), HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new ApiException(502, "无法连接小米运动健康服务器，请检查网络后重试");
        }
        if (response.statusCode() == 401) throw new AuthExpired("小米登录已失效");
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new ApiException(502, "小米运动数据请求失败（HTTP " + response.statusCode() + "）");
        try {
            var payload = json.readTree(XiaomiCrypto.decryptBody(response.body(), nonce, session.ssecurity()));
            if (payload.path("code").asInt(-1) != 0)
                throw new ApiException(502, "小米运动数据接口返回错误，协议可能已变更");
            return payload;
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(502, "小米运动数据解密失败，协议可能已变更"); }
    }
}
