package com.running.studio.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.running.studio.ai.AiModelSettingsService.Config;
import com.running.studio.common.ApiException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 统一大模型对话：OpenAI 兼容（POST /v1/chat/completions，Bearer）与
 * Anthropic（POST /v1/messages，x-api-key + anthropic-version + Bearer 双带兼容中转站）。
 * 超时/5xx/429/IO 按配置重试；结构化 JSON 提取容忍代码块包裹与前后闲聊文字。
 * API Key 只进请求头，绝不进日志与响应。Transport 可注入 mock 做单元测试。
 */
@Service
public class AiModelService {
    private static final Logger log = LoggerFactory.getLogger(AiModelService.class);
    static final int MAX_TOKENS = 8192;

    public record Message(String role, String content) {
        public static Message system(String content) { return new Message("system", content); }
        public static Message user(String content) { return new Message("user", content); }
        public static Message assistant(String content) { return new Message("assistant", content); }
    }

    /** HTTP 传输抽象：生产走 HttpClient，测试注入 mock。 */
    public interface Transport {
        Response send(Request request) throws Exception;
    }
    public record Request(String url, Map<String, String> headers, String body, int timeoutSeconds) {}
    public record Response(int status, String body) {}

    private final Supplier<Config> configSupplier;
    private final ObjectMapper json;
    private final Transport transport;

    @Autowired
    public AiModelService(AiModelSettingsService settings, ObjectMapper json) {
        this(settings::config, json, new HttpTransport());
    }

    AiModelService(Supplier<Config> configSupplier, ObjectMapper json, Transport transport) {
        this.configSupplier = configSupplier;
        this.json = json;
        this.transport = transport;
    }

    /** 对话返回纯文本；json=true 时要求模型只输出 JSON（OpenAI 形式带 response_format，中转站不支持时自动降级重试）。 */
    public String chat(List<Message> messages, boolean jsonMode) {
        Config config = configSupplier.get();
        if (config == null || !config.configured())
            throw new ApiException(503, "AI 模型未配置（"
                + (config == null ? "尚未填写接口地址、API Key 与模型名称" : config.missingReason())
                + "），请先在系统配置的「AI 模型」里填写后再用");
        boolean useResponseFormat = jsonMode;
        int maxAttempts = config.maxRetries() + 1;
        Exception lastError = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            Request request = buildRequest(config, messages, useResponseFormat, json);
            Response response;
            try {
                response = transport.send(request);
            } catch (Exception error) {
                lastError = error;
                log.warn("AI 模型请求失败（第 {}/{} 次）: {}", attempt, maxAttempts, describe(error));
                sleepBeforeRetry(attempt, maxAttempts);
                continue;
            }
            int status = response.status();
            if (status >= 200 && status < 300) {
                String text = parseResponse(config.format(), response.body(), json);
                if (text == null || text.isBlank())
                    throw new ApiException(502, "AI 模型返回了空内容，请重试或检查模型名称");
                return text;
            }
            String detail = errorDetail(response.body(), json);
            // 部分中转站/模型不支持 response_format=json_object（400），降级为纯提示词约束再试一次，不消耗重试语义之外的次数。
            if (status == 400 && useResponseFormat) {
                useResponseFormat = false;
                log.warn("AI 模型接口不支持 response_format，降级为提示词约束 JSON 后重试");
                continue;
            }
            if ((status >= 500 || status == 429) && attempt < maxAttempts) {
                log.warn("AI 模型接口返回 HTTP {}（第 {}/{} 次），重试中", status, attempt, maxAttempts);
                sleepBeforeRetry(attempt, maxAttempts);
                continue;
            }
            throw new ApiException(502, "AI 模型接口返回 HTTP " + status
                + (detail.isBlank() ? "" : "：" + detail)
                + "，请检查接口地址、API Key 与模型名称");
        }
        throw new ApiException(502, "AI 模型请求失败（已重试 " + config.maxRetries() + " 次）："
            + describe(lastError) + "，请检查网络与接口地址");
    }

    /** 对话并把返回解析为 JSON（容忍代码块包裹）；解析失败明确报错，不猜。 */
    public JsonNode chatJson(List<Message> messages) {
        String text = chat(messages, true);
        String extracted = extractJson(text);
        if (extracted == null)
            throw new ApiException(502, "AI 模型未返回可解析的 JSON，请重试（返回开头："
                + abbreviate(text, 80) + "）");
        try {
            return json.readTree(extracted);
        } catch (Exception error) {
            throw new ApiException(502, "AI 模型返回的 JSON 格式不合法，请重试");
        }
    }

    // ---- 请求构造（静态可测） ----

    static String endpoint(String baseUrl, String format) {
        String base = AiModelSettingsService.normalizeBase(baseUrl);
        return base + (AiModelSettingsService.FORMAT_ANTHROPIC.equals(format)
            ? "/v1/messages" : "/v1/chat/completions");
    }

    static Request buildRequest(Config config, List<Message> messages, boolean jsonMode, ObjectMapper json) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        ObjectNode body = json.createObjectNode();
        body.put("model", config.model());
        body.put("temperature", config.temperature());
        if (AiModelSettingsService.FORMAT_ANTHROPIC.equals(config.format())) {
            // 双带兼容中转站：官方认 x-api-key，不少中转只认 Bearer。
            headers.put("x-api-key", config.apiKey());
            headers.put("Authorization", "Bearer " + config.apiKey());
            headers.put("anthropic-version", "2023-06-01");
            body.put("max_tokens", MAX_TOKENS);
            StringBuilder system = new StringBuilder();
            ArrayNode arr = body.putArray("messages");
            String lastRole = null;
            for (Message m : messages) {
                if (m == null || m.content() == null) continue;
                if ("system".equals(m.role())) {
                    if (!system.isEmpty()) system.append("\n\n");
                    system.append(m.content());
                    continue;
                }
                String role = "assistant".equals(m.role()) ? "assistant" : "user";
                // Anthropic 要求 user/assistant 交替：连续同角色合并，首条必须是 user。
                if (role.equals(lastRole) && arr.size() > 0) {
                    ObjectNode last = (ObjectNode) arr.get(arr.size() - 1);
                    last.put("content", last.get("content").asText() + "\n\n" + m.content());
                } else if ("assistant".equals(role) && arr.isEmpty()) {
                    continue;
                } else {
                    arr.addObject().put("role", role).put("content", m.content());
                    lastRole = role;
                }
            }
            if (!system.isEmpty()) body.put("system", system.toString());
            if (arr.isEmpty()) arr.addObject().put("role", "user").put("content", "");
        } else {
            headers.put("Authorization", "Bearer " + config.apiKey());
            ArrayNode arr = body.putArray("messages");
            for (Message m : messages) {
                if (m == null || m.content() == null) continue;
                String role = switch (m.role() == null ? "user" : m.role()) {
                    case "system", "assistant" -> m.role();
                    default -> "user";
                };
                arr.addObject().put("role", role).put("content", m.content());
            }
            if (jsonMode) body.putObject("response_format").put("type", "json_object");
        }
        try {
            return new Request(endpoint(config.baseUrl(), config.format()), headers,
                json.writeValueAsString(body), config.timeoutSeconds());
        } catch (Exception error) {
            throw new ApiException(500, "AI 模型请求构造失败");
        }
    }

    // ---- 响应解析（静态可测） ----

    static String parseResponse(String format, String body, ObjectMapper json) {
        if (body == null || body.isBlank()) return null;
        JsonNode root;
        try { root = json.readTree(body); }
        catch (Exception error) { throw new ApiException(502, "AI 模型返回内容无法解析，请检查接口地址是否为模型接口"); }
        if (AiModelSettingsService.FORMAT_ANTHROPIC.equals(format)) {
            JsonNode content = root.path("content");
            if (content.isArray()) {
                StringBuilder text = new StringBuilder();
                for (JsonNode part : content)
                    if ("text".equals(part.path("type").asText()) || part.has("text"))
                        text.append(part.path("text").asText(""));
                return text.toString();
            }
            return null;
        }
        JsonNode message = root.path("choices").path(0).path("message");
        JsonNode content = message.path("content");
        if (content.isTextual()) return content.asText();
        if (content.isArray()) {
            StringBuilder text = new StringBuilder();
            for (JsonNode part : content) text.append(part.path("text").asText(""));
            return text.toString();
        }
        return null;
    }

    /** 从模型文本里提取第一段完整 JSON（对象或数组），容忍 ```json 代码块与前后闲聊文字。 */
    static String extractJson(String text) {
        if (text == null) return null;
        String value = text.trim();
        // 去掉代码块围栏后仍走括号配平扫描，围栏内外的闲聊文字一并跳过。
        int start = -1;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '{' || c == '[') { start = i; break; }
        }
        if (start < 0) return null;
        int depth = 0;
        boolean inString = false, escaped = false;
        for (int i = start; i < value.length(); i++) {
            char c = value.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
                continue;
            }
            if (c == '"') inString = true;
            else if (c == '{' || c == '[') depth++;
            else if (c == '}' || c == ']') {
                depth--;
                if (depth == 0) return value.substring(start, i + 1);
            }
        }
        return null;
    }

    private static String errorDetail(String body, ObjectMapper json) {
        if (body == null || body.isBlank()) return "";
        try {
            JsonNode root = json.readTree(body);
            String message = root.path("error").path("message").asText("");
            if (message.isBlank()) message = root.path("message").asText("");
            return abbreviate(message, 160);
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String describe(Exception error) {
        if (error == null) return "未知错误";
        String message = error.getMessage() == null ? "" : error.getMessage();
        return error.getClass().getSimpleName() + (message.isBlank() ? "" : ": " + abbreviate(message, 100));
    }

    static String abbreviate(String value, int max) {
        if (value == null) return "";
        String text = value.replaceAll("\\s+", " ").trim();
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private static void sleepBeforeRetry(int attempt, int maxAttempts) {
        if (attempt >= maxAttempts) return;
        try { Thread.sleep(600L * attempt); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    static final class HttpTransport implements Transport {
        @Override public Response send(Request request) throws Exception {
            HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.min(15, request.timeoutSeconds())))
                .build();
            var builder = HttpRequest.newBuilder(URI.create(request.url()))
                .timeout(Duration.ofSeconds(request.timeoutSeconds()))
                .header("Accept", "application/json");
            request.headers().forEach(builder::header);
            HttpResponse<String> response = client.send(
                builder.POST(HttpRequest.BodyPublishers.ofString(request.body(), StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new Response(response.statusCode(), response.body());
        }
    }

    /** 供上层拼上下文时估算长度用。 */
    static List<Message> truncate(List<Message> messages, int maxCount, int maxChars) {
        List<Message> kept = new ArrayList<>();
        int total = 0;
        for (int i = messages.size() - 1; i >= 0 && kept.size() < maxCount; i--) {
            Message m = messages.get(i);
            if (m == null || m.content() == null || m.content().isBlank()) continue;
            String content = m.content().length() > 4000 ? m.content().substring(0, 4000) : m.content();
            if (total + content.length() > maxChars && !kept.isEmpty()) break;
            total += content.length();
            kept.add(0, new Message(m.role(), content));
        }
        return kept;
    }
}
