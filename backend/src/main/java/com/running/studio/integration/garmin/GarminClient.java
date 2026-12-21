package com.running.studio.integration.garmin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipInputStream;
import org.springframework.stereotype.Component;

/**
 * Garmin Connect Personal API 官方客户端。
 * key 在 Garmin Connect Web 自助创建（30/90/180/365 天），POST token 接口换 24h Bearer JWT（纯文本）。
 * 区域不互通：佳明中国 personal.connectapi.garmin.cn，佳明国际 personal.connectapi.garmin.com。
 * 活动：GET /activitylist-service/activities/search/activities?start&limit&startDate&endDate
 * FIT：GET /download-service/files/activity/{id} 返回 ZIP，内含 .fit。
 */
@Component
public class GarminClient {
    public static class AuthFailed extends RuntimeException {
        public AuthFailed(String m) { super(m); }
    }
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    public GarminClient(ObjectMapper json) { this.json = json; }

    public static String base(String region) {
        return "CN".equals(region) ? "https://personal.connectapi.garmin.cn"
                                    : "https://personal.connectapi.garmin.com";
    }
    public static String normalizeRegion(String region) {
        return region != null && region.trim().equalsIgnoreCase("GLOBAL") ? "GLOBAL" : "CN";
    }

    /** 用 key 换 24h token。401/403=key 无效或区域不对。 */
    public String exchangeToken(String region, String apiKey) {
        try {
            var req = HttpRequest.newBuilder(URI.create(base(region)
                    + "/personalapitoken-service/personal-api/personal-api-key/token"))
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "ApiKey " + apiKey.trim())
                .POST(HttpRequest.BodyPublishers.noBody()).build();
            var resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 401 || resp.statusCode() == 403)
                throw new AuthFailed("佳明密钥验证失败：请确认密钥未过期、复制完整，且区域与账号一致（佳明中国账号选佳明中国，佳明国际账号选佳明国际）");
            if (resp.statusCode() < 200 || resp.statusCode() >= 300)
                throw new ApiException(502, "连接佳明失败，请检查网络/VPN后重试（HTTP " + resp.statusCode() + "），请稍后重试");
            String body = resp.body() == null ? "" : resp.body().trim();
            // 官方返回纯文本 JWT；兼容 JSON 包裹
            if (body.startsWith("{")) {
                JsonNode node = json.readTree(body);
                for (String f : List.of("access_token", "accessToken", "token"))
                    if (node.hasNonNull(f)) return node.get(f).asText();
                throw new ApiException(502, "佳明 token 响应格式异常");
            }
            if (body.isEmpty()) throw new ApiException(502, "佳明 token 响应为空");
            return body;
        } catch (AuthFailed | ApiException e) { throw e; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new ApiException(503, "连接佳明被中断，请重试"); }
        catch (Exception e) { throw new ApiException(503, "连接佳明失败，请检查网络/VPN后重试"); }
    }

    private HttpResponse<byte[]> get(String region, String token, String path) { return get(region, token, path, "application/json"); }
    private HttpResponse<byte[]> get(String region, String token, String path, String accept) {
        try {
            var req = HttpRequest.newBuilder(URI.create(base(region) + path))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + token)
                .header("Accept", accept)
                .GET().build();
            var resp = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() == 401 || resp.statusCode() == 403)
                throw new AuthFailed("佳明授权已失效：密钥可能已过期，请在佳明网页版重新创建密钥后更新");
            if (resp.statusCode() == 429)
                throw new ApiException(429, "佳明接口限流，请稍后再同步");
            return resp;
        } catch (AuthFailed | ApiException e) { throw e; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new ApiException(503, "连接佳明被中断，请重试"); }
        catch (Exception e) { throw new ApiException(503, "连接佳明失败，请检查网络/VPN后重试"); }
    }

    /** 分页拉取活动列表（start/limit），日期范围可选。 */
    public List<JsonNode> searchActivities(String region, String token, String startDate, String endDate, int max) {
        List<JsonNode> all = new ArrayList<>();
        int pageSize = 100;
        for (int start = 0; all.size() < max; start += pageSize) {
            StringBuilder path = new StringBuilder("/activitylist-service/activities/search/activities?start=")
                .append(start).append("&limit=").append(pageSize);
            if (startDate != null) path.append("&startDate=").append(URLEncoder.encode(startDate, StandardCharsets.UTF_8));
            if (endDate != null) path.append("&endDate=").append(URLEncoder.encode(endDate, StandardCharsets.UTF_8));
            var resp = get(region, token, path.toString());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300)
                throw new ApiException(502, "佳明活动列表拉取失败（HTTP " + resp.statusCode() + "）");
            try {
                JsonNode root = json.readTree(resp.body());
                JsonNode list = root.isArray() ? root : root.path("activities");
                if (!list.isArray()) throw new ApiException(502, "佳明活动列表格式异常");
                if (list.isEmpty()) break;
                list.forEach(all::add);
                if (list.size() < pageSize) break;
            } catch (ApiException e) { throw e; }
            catch (Exception e) { throw new ApiException(502, "佳明活动列表格式异常"); }
        }
        return all.size() > max ? all.subList(0, max) : all;
    }

    /** 下载活动原始文件 ZIP 并取出 .fit；无 FIT 返回 null。 */
    public byte[] downloadFit(String region, String token, String activityId) {
        // FIT 下载必须带 zip Accept，application/json 或单独 application/zip 会被佳明以 406 拒绝
        var resp = get(region, token, "/download-service/files/activity/" + activityId,
            "application/zip, application/x-zip-compressed, application/octet-stream");
        if (resp.statusCode() == 404) return null;
        if (resp.statusCode() < 200 || resp.statusCode() >= 300)
            throw new ApiException(502, "佳明 FIT 下载失败（HTTP " + resp.statusCode() + "）");
        byte[] bytes = resp.body();
        if (bytes.length >= 2 && bytes[0] == 'P' && bytes[1] == 'K') {
            try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
                for (int n = 0; n < 32; n++) {
                    var entry = zip.getNextEntry();
                    if (entry == null) break;
                    byte[] part = zip.readAllBytes();
                    if (!entry.isDirectory() && entry.getName().toLowerCase(Locale.ROOT).endsWith(".fit"))
                        return part;
                }
            } catch (Exception e) { throw new ApiException(502, "佳明 FIT 压缩包解析失败"); }
            return null;
        }
        return bytes;
    }
}
