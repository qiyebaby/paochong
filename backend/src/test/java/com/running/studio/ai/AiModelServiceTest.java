package com.running.studio.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.ai.AiModelService.Message;
import com.running.studio.ai.AiModelService.Request;
import com.running.studio.ai.AiModelService.Response;
import com.running.studio.ai.AiModelSettingsService.Config;
import com.running.studio.common.ApiException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** AI 模型层：两种接口形式请求构造/响应解析（mock transport）、JSON 提取容错、未配置报错、重试。 */
class AiModelServiceTest {
    private final ObjectMapper json = new ObjectMapper();

    private Config openAi(String baseUrl) {
        return new Config("OPENAI", baseUrl, "sk-test", "gpt-x", 30, 2, 0.2);
    }
    private Config anthropic(String baseUrl) {
        return new Config("ANTHROPIC", baseUrl, "sk-ant-test", "claude-x", 30, 1, 0.2);
    }

    @Test void openAiRequestAndResponse() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(() -> openAi("https://relay.example.com/v1"), json,
            request -> {
                sent.add(request);
                return new Response(200,
                    "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"ok\\\":true}\"}}]}");
            });
        var node = service.chatJson(List.of(Message.system("只输出JSON"), Message.user("hi")));
        assertTrue(node.path("ok").asBoolean());
        assertEquals(1, sent.size());
        Request req = sent.get(0);
        assertEquals("https://relay.example.com/v1/chat/completions", req.url(),
            "baseUrl 填到 /v1 应归一化后拼接口路径");
        assertEquals("Bearer sk-test", req.headers().get("Authorization"));
        var body = json.readTree(req.body());
        assertEquals("gpt-x", body.path("model").asText());
        assertEquals("json_object", body.path("response_format").path("type").asText());
        assertEquals("system", body.path("messages").path(0).path("role").asText());
    }

    @Test void baseUrlFullPathTolerated() {
        assertEquals("https://api.openai.com/v1/chat/completions",
            AiModelService.endpoint("https://api.openai.com/v1/chat/completions", "OPENAI"));
        assertEquals("https://api.openai.com/v1/chat/completions",
            AiModelService.endpoint("https://api.openai.com/", "OPENAI"));
        assertEquals("https://api.anthropic.com/v1/messages",
            AiModelService.endpoint("https://api.anthropic.com/v1/messages", "ANTHROPIC"));
        assertEquals("https://relay.example.com/api/v1/messages",
            AiModelService.endpoint("https://relay.example.com/api/v1", "ANTHROPIC"),
            "中转站路径前缀应保留");
    }

    @Test void anthropicRequestAndResponse() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(() -> anthropic("https://api.anthropic.com"), json,
            request -> {
                sent.add(request);
                return new Response(200,
                    "{\"content\":[{\"type\":\"text\",\"text\":\"你好\"},{\"type\":\"text\",\"text\":\"世界\"}]}");
            });
        String text = service.chat(List.of(
            Message.system("你是助手"), Message.user("一"), Message.user("二"),
            Message.assistant("答"), Message.user("三")), false);
        assertEquals("你好世界", text);
        Request req = sent.get(0);
        assertEquals("https://api.anthropic.com/v1/messages", req.url());
        assertEquals("sk-ant-test", req.headers().get("x-api-key"));
        assertEquals("Bearer sk-ant-test", req.headers().get("Authorization"), "双带兼容中转站");
        assertEquals("2023-06-01", req.headers().get("anthropic-version"));
        var body = json.readTree(req.body());
        assertEquals("你是助手", body.path("system").asText());
        assertTrue(body.path("max_tokens").asInt() > 0);
        assertEquals(3, body.path("messages").size(), "连续同角色应合并为交替序列");
        assertEquals("一\n\n二", body.path("messages").path(0).path("content").asText());
    }

    @Test void extractJsonToleratesFencesAndChatter() {
        assertEquals("{\"a\":1}", AiModelService.extractJson("```json\n{\"a\":1}\n```"));
        assertEquals("{\"a\":\"}括号\"}", AiModelService.extractJson("好的，结果如下：{\"a\":\"}括号\"} 以上。"));
        assertEquals("[1,2]", AiModelService.extractJson("```\n[1,2]\n```"));
        assertNull(AiModelService.extractJson("没有 JSON"));
        assertNull(AiModelService.extractJson("{\"a\":1"));
    }

    @Test void unconfiguredFailsClearly() {
        AiModelService noKey = new AiModelService(
            () -> new Config("OPENAI", "https://api.openai.com", "", "gpt-x", 30, 0, 0.2), json,
            request -> { throw new AssertionError("未配置不应发请求"); });
        ApiException error = assertThrows(ApiException.class,
            () -> noKey.chat(List.of(Message.user("hi")), false));
        assertEquals(503, error.getStatus());
        assertTrue(error.getMessage().contains("AI 模型未配置"));
    }

    @Test void retriesOn5xxAndDowngradesResponseFormat() {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(() -> openAi("https://api.openai.com"), json,
            request -> {
                sent.add(request);
                if (sent.size() == 1) return new Response(503, "{\"error\":{\"message\":\"busy\"}}");
                if (request.body().contains("response_format"))
                    return new Response(400, "{\"error\":{\"message\":\"response_format unsupported\"}}");
                return new Response(200, "{\"choices\":[{\"message\":{\"content\":\"{}\"}}]}");
            });
        assertEquals("{}", service.chat(List.of(Message.user("hi")), true));
        assertEquals(3, sent.size(), "5xx 重试一次 + response_format 不支持降级重试一次");
        assertFalse(sent.get(2).body().contains("response_format"));
    }

    @Test void httpErrorDoesNotLeakKey() {
        AiModelService service = new AiModelService(() -> openAi("https://api.openai.com"), json,
            request -> new Response(401, "{\"error\":{\"message\":\"invalid api key\"}}"));
        ApiException error = assertThrows(ApiException.class,
            () -> service.chat(List.of(Message.user("hi")), false));
        assertTrue(error.getMessage().contains("HTTP 401"));
        assertFalse(error.getMessage().contains("sk-test"), "Key 绝不进响应");
    }

    @Test void testConnectionSuccessAndHttpFailure() {
        AiModelService ok = new AiModelService(() -> openAi("https://relay.example.com"), json,
            request -> new Response(200, "{\"choices\":[{\"message\":{\"content\":\"pong\"}}]}"));
        var result = ok.testConnection();
        assertTrue(result.ok());
        assertEquals(200, result.status());
        assertEquals("https://relay.example.com/v1/chat/completions", result.endpoint());
        assertFalse(result.message().contains("sk-test"), "测试结果不泄漏 Key");

        AiModelService denied = new AiModelService(() -> openAi("https://relay.example.com"), json,
            request -> new Response(401, "{\"error\":{\"message\":\"invalid api key\"}}"));
        var failed = denied.testConnection();
        assertFalse(failed.ok());
        assertEquals(401, failed.status());
        assertTrue(failed.message().contains("invalid api key"));
        assertTrue(failed.message().contains("Key"));
    }

    @Test void tlsHandshakeClassifiedWithAdvice() {
        AiModelService service = new AiModelService(() -> openAi("https://relay.example.com"), json,
            request -> { throw new javax.net.ssl.SSLHandshakeException("Received fatal alert: handshake_failure"); });
        var result = service.testConnection();
        assertFalse(result.ok());
        assertTrue(result.message().contains("TLS 握手失败"));
        assertTrue(result.message().contains("http"));
        assertTrue(result.message().contains("证书校验未关闭"));
    }

    @Test void temperatureDowngradeAndSseResponse() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(() -> openAi("https://relay.example.com"), json,
            request -> {
                sent.add(request);
                if (sent.size() == 1)
                    return new Response(400, "{\"error\":{\"message\":\"temperature is not supported\"}}");
                return new Response(200, "data: {\"choices\":[{\"delta\":{\"content\":\"po\"}}]}\n"
                    + "data: {\"choices\":[{\"delta\":{\"content\":\"ng\"}}]}\ndata: [DONE]\n");
            });
        assertEquals("pong", service.chat(List.of(Message.user("ping")), false));
        assertEquals(2, sent.size());
        assertFalse(json.readTree(sent.get(1).body()).has("temperature"), "400 后应去掉 temperature 重试");
        assertFalse(json.readTree(sent.get(0).body()).path("stream").asBoolean(true), "显式 stream=false");
    }

    @Test void listModelsOpenAiAndAnthropic() {
        List<Request> sent = new ArrayList<>();
        AiModelService openAi = new AiModelService(() -> openAi("https://relay.example.com/v1"), json,
            request -> { sent.add(request); return new Response(200,
                "{\"data\":[{\"id\":\"gpt-x\"},{\"id\":\"claude-y\"},{\"id\":\"gpt-x\"}]}"); });
        var list = openAi.listModels();
        assertEquals(List.of("gpt-x", "claude-y"), list.models(), "去重保序");
        assertEquals("gpt-x", list.defaultModel());
        assertEquals("GET", sent.get(0).method());
        assertEquals("https://relay.example.com/v1/models", sent.get(0).url());
        assertEquals("Bearer sk-test", sent.get(0).headers().get("Authorization"));

        AiModelService anthropic = new AiModelService(() -> anthropic("https://relay.example.com"), json,
            request -> { sent.add(request); return new Response(200,
                "{\"data\":[{\"id\":\"claude-x\"}]}"); });
        assertEquals(List.of("claude-x"), anthropic.listModels().models());
        Request req = sent.get(1);
        assertEquals("https://relay.example.com/v1/models", req.url(), "Anthropic 形式同样拉 /v1/models");
        assertEquals("sk-ant-test", req.headers().get("x-api-key"));
        assertEquals("2023-06-01", req.headers().get("anthropic-version"));
    }

    @Test void listModelsFailureExplicit() {
        AiModelService denied = new AiModelService(() -> openAi("https://relay.example.com"), json,
            request -> new Response(401, "{\"error\":{\"message\":\"invalid api key\"}}"));
        ApiException error = assertThrows(ApiException.class, denied::listModels);
        assertTrue(error.getMessage().contains("HTTP 401"));
        assertTrue(error.getMessage().contains("手动填写"));
        assertFalse(error.getMessage().contains("sk-test"), "Key 绝不进响应");

        AiModelService empty = new AiModelService(() -> openAi("https://relay.example.com"), json,
            request -> new Response(200, "{\"data\":[]}"));
        assertTrue(assertThrows(ApiException.class, empty::listModels).getMessage().contains("为空"));

        AiModelService noKey = new AiModelService(
            () -> new Config("OPENAI", "https://api.openai.com", "", "", 30, 0, 0.2), json,
            request -> { throw new AssertionError("未配置不应发请求"); });
        assertEquals(503, assertThrows(ApiException.class, noKey::listModels).getStatus());
    }

    @Test void modelOverrideReplacesDefault() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(() -> openAi("https://relay.example.com"), json,
            request -> { sent.add(request);
                return new Response(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}"); });
        service.chat(List.of(Message.user("hi")), false, "claude-y");
        assertEquals("claude-y", json.readTree(sent.get(0).body()).path("model").asText(),
            "请求级模型覆盖默认");
        service.chat(List.of(Message.user("hi")), false, "  ");
        assertEquals("gpt-x", json.readTree(sent.get(1).body()).path("model").asText(),
            "空覆盖用配置默认");
    }

    @Test void httpRelayBaseAccepted() {
        assertEquals("http://relay.example.com:8080/v1/chat/completions",
            AiModelService.endpoint("http://relay.example.com:8080/v1", "OPENAI"));
        assertEquals("http://relay.example.com:8080",
            AiModelSettingsService.cleanBaseUrl("http://relay.example.com:8080/v1", "OPENAI"));
    }
}
