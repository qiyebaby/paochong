package com.running.studio.imagegen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.running.studio.common.ApiException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 通用 AI 生图：OpenAI 兼容 POST {base}/v1/images/generations（Bearer Key，async:true）。
 * 已按 image.mlgb7.com 实测对齐：async 返回 202 {id,task_id,status:queued,poll_url}，
 * 轮询 poll_url 返回 {items:[{status:running/success,results:[{url,b64_json}]}]}；
 * 该站 Cloudflare 拦截无浏览器 UA 的请求（403/1010），所有请求必须带浏览器 User-Agent。
 * 同时兼容同步返回 data[0].url / data[0].b64_json，以及无 poll_url 时兜底轮询
 * /api/image-tasks?ids=、/v1/images/generations/{id}、/v1/tasks/{id}。
 * 生成约数十秒到数分钟，调用方走异步任务（ImageGenerationJobService）不阻塞前端。
 * 错误信息透传服务商 message；Key 只进 Authorization 头，不写日志。
 */
@Service
public class ImageGenerationService {
    static final String BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
        + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration GENERATE_TIMEOUT = Duration.ofMinutes(6);
    private static final Duration POLL_DEADLINE = Duration.ofMinutes(9);
    private static final long POLL_INTERVAL_MS = 3000;
    private static final int MAX_IMAGE_BYTES = 25 * 1024 * 1024;
    private static final Set<String> DONE = Set.of("succeeded", "success", "completed", "complete", "done", "finished");
    private static final Set<String> FAILED = Set.of("failed", "failure", "error", "cancelled", "canceled", "rejected");

    /** HTTP 传输抽象：生产走 HttpClient，测试注入进程内 mock（云端沙箱拦截 Java 出站 TCP）。 */
    public interface Transport {
        record Reply(int status, byte[] body) {}
        Reply send(String method, String url, Map<String, String> headers, String jsonBody, Duration timeout);
    }

    private final ImageGenerationSettingsService settings;
    private final ObjectMapper json;
    private final Transport transport;

    @Autowired
    public ImageGenerationService(ImageGenerationSettingsService settings, ObjectMapper json) {
        this(settings, json, httpTransport());
    }

    ImageGenerationService(ImageGenerationSettingsService settings, ObjectMapper json, Transport transport) {
        this.settings = settings;
        this.json = json;
        this.transport = transport;
    }

    private static Transport httpTransport() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL).build();
        return (method, url, headers, jsonBody, timeout) -> {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(timeout);
            headers.forEach(builder::header);
            if ("POST".equals(method)) builder.POST(HttpRequest.BodyPublishers.ofString(jsonBody));
            else builder.GET();
            try {
                HttpResponse<byte[]> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
                return new Transport.Reply(response.statusCode(), response.body());
            } catch (java.net.http.HttpTimeoutException e) {
                throw new ApiException(504, "生图请求超时，服务商可能仍在生成，请稍后重试");
            } catch (ApiException e) {
                throw e;
            } catch (Exception e) {
                throw new ApiException(502, "连接生图服务失败，请检查接口 URL 与网络后重试");
            }
        };
    }

    /** 生成一张图，返回图片字节。未配置 Key 时抛 409 并明确提示去系统配置填写。 */
    public byte[] generate(String prompt) {
        if (prompt == null || prompt.isBlank()) throw new ApiException(400, "提示词不能为空");
        ImageGenerationSettingsService.Config config = settings.config();
        if (!config.configured())
            throw new ApiException(409, "尚未配置 AI 生图 Key，请先到「系统配置 → AI 生图」填写后再生成");
        JsonNode reply = submit(config, prompt.trim(), true);
        byte[] image = extractImage(reply);
        if (image != null) return image;
        String taskId = extractTaskId(reply);
        String pollUrl = text(reply, "poll_url", "pollUrl");
        if (taskId != null || pollUrl != null) return pollTask(config, taskId, pollUrl);
        throw new ApiException(502, "生图服务返回中没有图片：" + abbreviate(reply.toString()));
    }

    private JsonNode submit(ImageGenerationSettingsService.Config config, String prompt, boolean async) {
        ObjectNode body = json.createObjectNode();
        body.put("model", config.model());
        body.put("prompt", prompt);
        body.put("n", 1);
        body.put("size", config.size());
        body.put("response_format", "url");
        if (!"auto".equals(config.quality())) body.put("quality", config.quality());
        if (async) body.put("async", true);
        Transport.Reply response = transport.send("POST", config.baseUrl() + "/v1/images/generations",
            headers(config), body.toString(), GENERATE_TIMEOUT);
        if (response.status() / 100 != 2) {
            String message = providerMessage(response.body());
            // 个别服务商不认 async 字段：去掉重试一次，其余错误直接透传。
            if (async && response.status() == 400 && message != null
                    && message.toLowerCase().contains("async"))
                return submit(config, prompt, false);
            throw providerError(response.status(), message);
        }
        return parse(response.body());
    }

    private byte[] pollTask(ImageGenerationSettingsService.Config config, String taskId, String pollUrl) {
        List<String> urls = new ArrayList<>();
        if (pollUrl != null && !pollUrl.isBlank())
            urls.add(pollUrl.startsWith("http") ? pollUrl : config.baseUrl() + pollUrl);
        if (taskId != null) {
            urls.add(config.baseUrl() + "/api/image-tasks?ids=" + encode(taskId));
            urls.add(config.baseUrl() + "/v1/images/generations/" + encode(taskId));
            urls.add(config.baseUrl() + "/v1/tasks/" + encode(taskId));
        }
        long deadline = System.nanoTime() + POLL_DEADLINE.toNanos();
        String workingUrl = null;
        while (System.nanoTime() < deadline) {
            sleep();
            for (String url : urls) {
                if (workingUrl != null && !workingUrl.equals(url)) continue;
                Transport.Reply response;
                try {
                    response = transport.send("GET", url, headers(config), null, Duration.ofSeconds(30));
                } catch (ApiException e) {
                    if (workingUrl != null) throw e;
                    continue;
                }
                if (response.status() == 404 && workingUrl == null) continue;
                if (response.status() / 100 != 2)
                    throw providerError(response.status(), providerMessage(response.body()));
                workingUrl = url;
                JsonNode node = parse(response.body());
                byte[] image = extractImage(node);
                if (image != null) return image;
                String status = taskStatus(node);
                if (status != null && FAILED.contains(status.toLowerCase()))
                    throw new ApiException(502, "生图任务失败：" + firstNonBlank(
                        providerMessage(response.body()), "服务商未给出原因"));
                if (status != null && DONE.contains(status.toLowerCase()))
                    throw new ApiException(502, "生图任务已完成但返回中没有图片：" + abbreviate(node.toString()));
                break;
            }
        }
        throw new ApiException(504, "生图超时（等待超过 " + POLL_DEADLINE.toMinutes() + " 分钟），请稍后重试");
    }

    private Map<String, String> headers(ImageGenerationSettingsService.Config config) {
        return Map.of("Authorization", "Bearer " + config.apiKey(),
            "Content-Type", "application/json",
            "Accept", "application/json",
            "User-Agent", BROWSER_UA);
    }

    /**
     * 从各种返回形态里找图片：items[0].results[0] / data[0] / data / results[0] / 顶层，
     * 字段 url / image_url（下载）或 b64_json / base64（解码，空字符串忽略）。
     * 找不到返回 null（可能是异步任务还在跑）。
     */
    private byte[] extractImage(JsonNode node) {
        List<JsonNode> candidates = new ArrayList<>();
        JsonNode items = node.get("items");
        if (items != null && items.isArray() && !items.isEmpty()) {
            candidates.add(firstOf(items.get(0).get("results")));
            candidates.add(items.get(0));
        }
        JsonNode data = node.get("data");
        if (data != null && data.isArray() && !data.isEmpty()) candidates.add(data.get(0));
        else if (data != null && data.isObject()) candidates.add(data);
        candidates.add(firstOf(node.get("results")));
        candidates.add(node);
        for (JsonNode candidate : candidates) {
            if (candidate == null) continue;
            String b64 = text(candidate, "b64_json", "base64");
            if (b64 != null && !b64.isBlank()) {
                try { return Base64.getDecoder().decode(b64.replaceAll("\\s", "")); }
                catch (IllegalArgumentException e) { throw new ApiException(502, "生图服务返回的图片数据无法解码"); }
            }
            String url = text(candidate, "url", "image_url");
            if (url != null && (url.startsWith("https://") || url.startsWith("http://")))
                return download(url);
        }
        return null;
    }

    private byte[] download(String url) {
        Transport.Reply response = transport.send("GET", url,
            Map.of("Accept", "image/*", "User-Agent", BROWSER_UA), null, Duration.ofMinutes(2));
        if (response.status() / 100 != 2 || response.body().length == 0)
            throw new ApiException(502, "生成图片下载失败（HTTP " + response.status() + "），请重试");
        if (response.body().length > MAX_IMAGE_BYTES)
            throw new ApiException(502, "生成图片过大，已放弃保存");
        return response.body();
    }

    private JsonNode parse(byte[] body) {
        try { return json.readTree(body == null || body.length == 0 ? "{}" : new String(body, java.nio.charset.StandardCharsets.UTF_8)); }
        catch (Exception e) { throw new ApiException(502, "生图服务返回无法解析：" + abbreviate(new String(body, java.nio.charset.StandardCharsets.UTF_8))); }
    }

    static String extractTaskId(JsonNode node) {
        String id = text(node, "task_id", "taskId", "id");
        if (id == null && node.get("data") != null && node.get("data").isObject())
            id = text(node.get("data"), "task_id", "taskId", "id");
        return id == null || id.isBlank() ? null : id;
    }

    private static String taskStatus(JsonNode node) {
        JsonNode items = node.get("items");
        if (items != null && items.isArray() && !items.isEmpty()) {
            String status = text(items.get(0), "status", "state");
            if (status != null) return status;
        }
        return text(node, "status", "state");
    }

    /** 服务商错误信息：error.message / message / error 字符串 / items[0] 里的 message。 */
    static String providerMessage(byte[] body) {
        if (body == null || body.length == 0) return null;
        try {
            JsonNode node = new ObjectMapper().readTree(body);
            JsonNode error = node.get("error");
            if (error != null && error.isObject()) {
                String message = text(error, "message", "detail");
                if (message != null) return message;
            }
            if (error != null && error.isTextual()) return error.asText();
            String message = text(node, "message", "detail");
            if (message != null) return message;
            JsonNode items = node.get("items");
            if (items != null && items.isArray() && !items.isEmpty())
                return text(items.get(0), "message", "error_message", "detail");
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private ApiException providerError(int status, String message) {
        return new ApiException(502, "生图服务返回错误（HTTP " + status + "）"
            + (message == null || message.isBlank() ? "" : "：" + abbreviate(message)));
    }

    private static JsonNode firstOf(JsonNode array) {
        return array != null && array.isArray() && !array.isEmpty() ? array.get(0) : null;
    }
    private static String text(JsonNode node, String... fields) {
        if (node == null) return null;
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value != null && (value.isTextual() || value.isNumber())) return value.asText();
        }
        return null;
    }
    private static String firstNonBlank(String a, String b) { return a == null || a.isBlank() ? b : a; }
    private static String abbreviate(String value) {
        if (value == null) return "";
        String flat = value.replaceAll("\\s+", " ").trim();
        return flat.length() > 300 ? flat.substring(0, 300) + "…" : flat;
    }
    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
    }
    private static void sleep() {
        try { Thread.sleep(Long.getLong("studio.imagegen.poll-ms", POLL_INTERVAL_MS)); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new ApiException(502, "生图等待被中断"); }
    }
}
