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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** AI 模型层：两种接口形式请求构造/响应解析（mock transport）、JSON 提取容错、未配置报错、重试。 */
class AiModelServiceTest {
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach void clearOptionCache() { AiModelService.clearUnsupportedOptions(); }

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
        assertEquals("application/json", req.headers().get("Content-Type"));
        assertEquals("text/event-stream", req.headers().get("Accept"), "中转站实测放行头");
        assertEquals("responses=v1", req.headers().get("OpenAI-Beta"));
        assertEquals(AiModelSettingsService.DEFAULT_USER_AGENT, req.headers().get("User-Agent"),
            "默认 UA 为中转站实测可用值");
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
        assertTrue(json.readTree(sent.get(0).body()).path("stream").asBoolean(), "默认 stream=true 流式接收聚合");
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
        assertEquals(AiModelSettingsService.DEFAULT_USER_AGENT, sent.get(0).headers().get("User-Agent"),
            "拉模型同样带 UA");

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

    @Test void tlsFallbackOrderAndRememberedProfile() throws Exception {
        Map<String, Integer> remembered = new ConcurrentHashMap<>();
        List<AiModelService.TlsProfile> tried = new ArrayList<>();
        // 前两档握手失败，第三档（TLS1.2+HTTP/1.1）成功
        var response = AiModelService.sendWithTlsFallback("relay.example.com", profile -> {
            tried.add(profile);
            if (tried.size() < 3)
                throw new javax.net.ssl.SSLHandshakeException("Received fatal alert: handshake_failure");
            return new Response(200, "ok");
        }, remembered);
        assertEquals(200, response.status());
        assertEquals(List.of(AiModelService.TlsProfile.DEFAULT, AiModelService.TlsProfile.TLS12,
            AiModelService.TlsProfile.TLS12_HTTP11), tried, "降级顺序：默认→仅TLS1.2→TLS1.2+HTTP/1.1");
        assertEquals(2, remembered.get("relay.example.com"), "记住成功档");

        // 后续请求直接用记住的档位，不再从默认档试起
        List<AiModelService.TlsProfile> second = new ArrayList<>();
        AiModelService.sendWithTlsFallback("relay.example.com", profile -> {
            second.add(profile);
            return new Response(200, "ok");
        }, remembered);
        assertEquals(List.of(AiModelService.TlsProfile.TLS12_HTTP11), second, "复用记住的成功档");
    }

    @Test void tlsFallbackAllFailListsProfilesAndNonHandshakeNotRetried() {
        Map<String, Integer> remembered = new ConcurrentHashMap<>();
        var failure = assertThrows(AiModelService.TlsHandshakeFailure.class, () ->
            AiModelService.sendWithTlsFallback("relay.example.com", profile -> {
                throw new javax.net.ssl.SSLHandshakeException("handshake_failure");
            }, remembered));
        assertTrue(failure.getMessage().contains("TLS1.3+1.2"));
        assertTrue(failure.getMessage().contains("仅TLS1.2"));
        assertTrue(failure.getMessage().contains("TLS1.2+HTTP/1.1"));
        assertTrue(failure.getMessage().contains("cipher"), "全部失败应列明试过的档位");
        assertFalse(remembered.containsKey("relay.example.com"), "全失败不记住档位");

        List<AiModelService.TlsProfile> tried = new ArrayList<>();
        assertThrows(java.net.ConnectException.class, () ->
            AiModelService.sendWithTlsFallback("relay.example.com", profile -> {
                tried.add(profile);
                throw new java.net.ConnectException("refused");
            }, remembered));
        assertEquals(1, tried.size(), "非握手异常不降级重试");
    }

    @Test void probeBudgetSharedAcrossTlsProfiles() throws Exception {
        // 拉模型总预算 20 秒四档共享：每档只分剩余均分，超时也降级，总耗时不叠加。
        Map<String, Integer> remembered = new ConcurrentHashMap<>();
        List<Long> slices = new ArrayList<>();
        long began = System.currentTimeMillis();
        var timeout = assertThrows(java.net.http.HttpTimeoutException.class, () ->
            AiModelService.sendWithTlsFallback("relay.example.com", (profile, sliceMs) -> {
                slices.add(sliceMs);
                throw new java.net.http.HttpTimeoutException("hang");
            }, remembered, 20_000));
        assertEquals(4, slices.size(), "超时逐档降级试完四档");
        assertTrue(slices.get(0) <= 5_000, "首档只分总预算均分而非整段 20 秒");
        assertTrue(timeout.getMessage().contains("总超时 20 秒"));
        assertTrue(System.currentTimeMillis() - began < 5_000, "mock 立即超时不应真等满预算");
    }

    @Test void listModelsHandshakeErrorShowsModelsUrl() {
        AiModelService service = new AiModelService(() -> openAi("https://relay.example.com"), json,
            request -> { throw new AiModelService.TlsHandshakeFailure(
                "handshake_failure；已依次尝试 TLS 档位：TLS1.3+1.2 → 仅TLS1.2"); });
        ApiException error = assertThrows(ApiException.class, service::listModels);
        assertTrue(error.getMessage().contains("https://relay.example.com/v1/models"),
            "拉模型报错应显示实际请求地址而非对话地址");
        assertTrue(error.getMessage().contains("已依次尝试 TLS 档位"));
    }

    @Test void customUserAgentAndSseVariants() {
        Config custom = new Config("OPENAI", "https://relay.example.com", "sk-test", "gpt-x",
            30, 0, 0.2, "my-agent/1.0");
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(() -> custom, json, request -> {
            sent.add(request);
            return new Response(200, "event: response.output_text.delta\n"
                + "data: {\"type\":\"response.output_text.delta\",\"delta\":\"po\"}\n"
                + "data: {\"type\":\"response.output_text.delta\",\"delta\":\"ng\"}\n"
                + "data: [DONE]\n");
        });
        assertEquals("pong", service.chat(List.of(Message.user("ping")), false),
            "Responses API SSE 增量应聚合");
        assertEquals("my-agent/1.0", sent.get(0).headers().get("User-Agent"), "配置 UA 优先");

        assertEquals("你好", AiModelService.parseResponse("ANTHROPIC",
            "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"你\"}}\n"
                + "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"好\"}}\n",
            json), "Anthropic SSE 增量应聚合");
    }

    @Test void responsesFormatStreamAndAggregate() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(
            () -> new Config("RESPONSES", "https://relay.example.com/v1/responses", "sk-test", "gpt-x", 900, 0, 0.2), json,
            request -> { sent.add(request); return new Response(200,
                "data: {\"type\":\"response.output_text.delta\",\"delta\":\"po\"}\n"
                + "data: {\"type\":\"response.output_text.delta\",\"delta\":\"ng\"}\ndata: [DONE]\n"); });
        assertEquals("pong", service.chat(List.of(Message.system("s"), Message.user("ping")), true));
        Request req = sent.get(0);
        assertEquals("https://relay.example.com/v1/responses", req.url());
        assertEquals(900, req.timeoutSeconds(), "超时对齐示例 900 秒");
        assertEquals("text/event-stream", req.headers().get("Accept"));
        assertEquals("responses=v1", req.headers().get("OpenAI-Beta"));
        var body = json.readTree(req.body());
        assertTrue(body.path("stream").asBoolean());
        assertEquals("ping", body.path("input").path(1).path("content").asText());
        assertEquals("json_object", body.path("text").path("format").path("type").asText());
        assertEquals(900, AiModelSettingsService.DEFAULT_TIMEOUT_SECONDS);
    }

    @Test void noChannelErrorExplicit() {
        AiModelService service = new AiModelService(() -> openAi("https://anyrouter.top/v1"), json,
            request -> new Response(503, "{\"error\":{\"code\":\"model_not_found\",\"message\":\"No available channel for model gpt-x under group default (distributor)\"}}"));
        ApiException error = assertThrows(ApiException.class,
            () -> service.chat(List.of(Message.user("hi")), false));
        assertTrue(error.getMessage().contains("已到达中转站"));
        assertTrue(error.getMessage().contains("换分组"));
        assertFalse(error.getMessage().contains("请检查接口地址、API Key"));
    }

    @Test void relayErrorBodyPassedThroughVerbatim() {
        String raw = "{\"error\":{\"code\":\"model_not_found\",\"type\":\"new_api_error\","
            + "\"message\":\"No available channel for model gpt-x under group default (distributor) "
            + "(request id: 202612291507360834436128268d9d64p7ppIjM)\"}}";
        AiModelService service = new AiModelService(() -> openAi("https://anyrouter.top/v1"), json,
            request -> new Response(503, raw, Map.of("x-request-id", "req-123")));
        ApiException error = assertThrows(ApiException.class,
            () -> service.chat(List.of(Message.user("hi")), false));
        assertTrue(error.getMessage().contains(raw), "中转 Body 原文完整透传，不截断 code/request id");
        assertTrue(error.getMessage().contains("HTTP 503"));
        assertFalse(error.getMessage().contains("sk-test"), "Key 不进错误信息");
    }

    @Test void localExceptionChainPassedThrough() {
        AiModelService service = new AiModelService(
            () -> new Config("OPENAI", "https://relay.example.com", "sk-test", "gpt-x", 30, 0, 0.2), json,
            request -> { throw new java.net.http.HttpTimeoutException("request timed out after 900s"); });
        ApiException error = assertThrows(ApiException.class,
            () -> service.chat(List.of(Message.user("hi")), false));
        assertTrue(error.getMessage().contains("java.net.http.HttpTimeoutException"));
        assertTrue(error.getMessage().contains("request timed out after 900s"));
    }

    @Test void streamSummaryAndHeaderRedaction() {
        String summary = AiModelService.streamSummary(
            "event: response.created\ndata: {}\n\nevent: response.output_text.delta\ndata: {}\n");
        assertTrue(summary.contains("SSE data 行 2"));
        assertTrue(summary.contains("response.output_text.delta"));
        String headers = AiModelService.safeHeaders(Map.of(
            "content-type", "text/event-stream", "set-cookie", "session=abc"));
        assertTrue(headers.contains("text/event-stream"));
        assertFalse(headers.contains("session=abc"));
    }

    @Test void agentTemperatureUnsupportedDowngradesAndRemembers() throws Exception {
        // Clark 实测：gpt-6.1-sol Responses 400 Unsupported parameter temperature。
        // Agent 路径须去掉 temperature 重试，且记住后下一轮直接不传。
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(
            () -> new Config("RESPONSES", "https://relay-temp.example.com", "sk-test",
                "gpt-temp-unsupported", 900, 0, 0.2), json,
            request -> {
                sent.add(request);
                if (request.body().contains("\"temperature\""))
                    return new Response(400, "{\"error\":{\"message\":\"Unsupported parameter: 'temperature' is not supported with this model.\",\"type\":\"invalid_request_error\",\"param\":\"temperature\",\"code\":null}}");
                return new Response(200,
                    "data: {\"type\":\"response.output_text.delta\",\"delta\":\"ok\"}\ndata: [DONE]\n");
            });
        var tools = json.createArrayNode();
        tools.addObject().put("type", "function").put("name", "list_races");
        var reply = service.chatAgent(List.of(Message.user("hi")), tools, null);
        assertEquals("ok", reply.text());
        assertEquals(2, sent.size(), "400 后去掉 temperature 重试一次");
        assertFalse(json.readTree(sent.get(1).body()).has("temperature"));
        service.chatAgent(List.of(Message.user("again")), tools, null);
        assertEquals(3, sent.size(), "记住不支持后下一轮直接不传，不再先吃 400");
        assertFalse(json.readTree(sent.get(2).body()).has("temperature"));
    }

    @Test void webSearchNeverSendsJsonMode() throws Exception {
        // Clark 日志：Web Search cannot be used with JSON mode 400。带联网默认不传 response_format/text.format。
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(
            () -> new Config("RESPONSES", "https://relay-web.example.com", "sk-test",
                "gpt-web-json", 900, 0, null), json,
            request -> { sent.add(request); return new Response(200,
                "data: {\"type\":\"response.output_text.delta\",\"delta\":\"{\\\"ok\\\":true}\"}\ndata: [DONE]\n"); });
        service.chatWeb(List.of(Message.user("hi")), true, null, null);
        var body = json.readTree(sent.get(0).body());
        assertTrue(sent.get(0).body().contains("web_search"));
        assertFalse(body.has("text"), "带 web_search 不传 JSON mode");
        assertFalse(body.has("response_format"));
    }

    @Test void unsupportedOptionsPersistAcrossRestart() throws Exception {
        // 首次降级记住并持久化；清内存模拟重启后新实例从持久化加载，直接不传 temperature。
        Map<String, List<String>> store = new ConcurrentHashMap<>();
        AiModelService.UnsupportedStore fake = new AiModelService.UnsupportedStore() {
            public Map<String, List<String>> load() { return store; }
            public void save(Map<String, List<String>> unsupported) { store.clear(); store.putAll(unsupported); }
        };
        java.util.function.Supplier<Config> cfg = () -> new Config("RESPONSES",
            "https://relay-persist.example.com", "sk-test", "gpt-persist", 900, 0, 0.2);
        List<Request> sent = new ArrayList<>();
        AiModelService.Transport transport = request -> {
            sent.add(request);
            if (request.body().contains("\"temperature\""))
                return new Response(400, "{\"error\":{\"message\":\"Unsupported parameter: 'temperature'\"}}");
            return new Response(200, "data: {\"type\":\"response.output_text.delta\",\"delta\":\"ok\"}\ndata: [DONE]\n");
        };
        assertEquals("ok", new AiModelService(cfg, json, transport, fake)
            .chat(List.of(Message.user("hi")), false));
        assertEquals(2, sent.size());
        assertTrue(store.values().stream().anyMatch(d -> d.contains("temperature")),
            "降级应持久化，实际 " + store);
        AiModelService.clearUnsupportedOptions(); // 模拟重启：内存没了
        sent.clear();
        assertEquals("ok", new AiModelService(cfg, json, transport, fake)
            .chat(List.of(Message.user("again")), false));
        assertEquals(1, sent.size(), "重启后直接不传 temperature，不再先吃 400");
        assertFalse(json.readTree(sent.get(0).body()).has("temperature"));
    }

    @Test void retryCountNeverExceedsTotal() {
        // Clark 实测显示第 3/2 次：空内容额外重试后总数须跟上当前次数。
        List<AiModelService.WebEvent> events = new ArrayList<>();
        AiModelService.emitRetry(events::add, "HTTP 429", 3, 2);
        assertTrue(events.get(0).text().contains("第 3/3 次重试中"), events.get(0).text());
        assertTrue(events.get(0).text().contains("6.0 秒"), "429 退避加长，实际 " + events.get(0).text());
    }

    @Test void nullTemperatureNotSentByDefault() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(
            () -> new Config("RESPONSES", "https://relay-temp.example.com", "sk-test",
                "gpt-temp-null", 900, 0, null), json,
            request -> { sent.add(request); return new Response(200,
                "data: {\"type\":\"response.output_text.delta\",\"delta\":\"ok\"}\ndata: [DONE]\n"); });
        assertEquals("ok", service.chat(List.of(Message.user("hi")), false));
        assertFalse(json.readTree(sent.get(0).body()).has("temperature"),
            "温度配置为空时请求不带 temperature");
    }

    @Test void sseCompletedWithoutDeltaAggregatesFinalText() {
        // Clark 实测：event: response... SSE 无 output_text.delta 时曾整包当 JSON 爆 Unrecognized token 'event'
        String body = "event: response.created\n"
            + "data: {\"type\":\"response.created\",\"response\":{\"id\":\"r1\",\"output\":[]}}\n\n"
            + "event: response.output_item.done\n"
            + "data: {\"type\":\"response.output_item.done\",\"item\":{\"type\":\"web_search_call\",\"action\":{\"type\":\"search\",\"query\":\"2025 横琴马拉松\"}}}\n\n"
            + "event: response.completed\n"
            + "data: {\"type\":\"response.completed\",\"response\":{\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"{\\\"ok\\\":true}\"}]}]}}\n\n"
            + "data: [DONE]\n";
        assertEquals("{\"ok\":true}", AiModelService.parseResponse("RESPONSES", body, json));
        assertTrue(AiModelService.isSse(body));
        assertTrue(AiModelService.isSse("anything", Map.of("Content-Type", "text/event-stream; charset=utf-8")));
        // 只有过程事件：返回 null 交调用方重试，不抛 JsonParseException
        assertNull(AiModelService.parseResponse("RESPONSES",
            "event: response.created\ndata: {\"type\":\"response.created\"}\n\n", json));
    }

    @Test void sseFunctionCallArgumentsDeltaAggregates() {
        String body = "event: response.output_item.added\n"
            + "data: {\"type\":\"response.output_item.added\",\"item\":{\"type\":\"function_call\",\"id\":\"fc1\",\"name\":\"list_races\",\"arguments\":\"\"}}\n\n"
            + "data: {\"type\":\"response.function_call_arguments.delta\",\"item_id\":\"fc1\",\"delta\":\"{\"}\n\n"
            + "data: {\"type\":\"response.function_call_arguments.delta\",\"item_id\":\"fc1\",\"delta\":\"\\\"year\\\":2025}\"}\n\n";
        var calls = AiModelService.parseToolCalls(body, json);
        assertEquals(1, calls.size());
        assertEquals("list_races", calls.get(0).name());
        assertEquals("{\"year\":2025}", calls.get(0).arguments());
    }

    @Test void retries408AndEmptyContent() {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(
            () -> new Config("RESPONSES", "https://relay.example.com", "sk-test", "gpt-x", 30, 0, null), json,
            request -> {
                sent.add(request);
                if (sent.size() == 1) return new Response(408, "Error request, response status: 408");
                if (sent.size() == 2) return new Response(200,
                    "event: response.created\ndata: {\"type\":\"response.created\"}\n\n");
                return new Response(200,
                    "data: {\"type\":\"response.output_text.delta\",\"delta\":\"ok\"}\ndata: [DONE]\n");
            });
        assertEquals("ok", service.chat(List.of(Message.user("hi")), false),
            "408 退避重试、空内容再重试一次");
        assertEquals(3, sent.size());
    }

    @Test void agentRetries429() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(
            () -> new Config("RESPONSES", "https://relay.example.com", "sk-test", "gpt-x", 30, 0, null), json,
            request -> {
                sent.add(request);
                if (sent.size() == 1) return new Response(429,
                    "{\"error\":{\"message\":\"rate_limit_exceeded\"}}");
                return new Response(200,
                    "data: {\"type\":\"response.output_text.delta\",\"delta\":\"ok\"}\ndata: [DONE]\n");
            });
        var tools = json.createArrayNode();
        tools.addObject().put("type", "function").put("name", "list_races");
        List<AiModelService.WebEvent> events = new ArrayList<>();
        assertEquals("ok", service.chatAgent(List.of(Message.user("hi")), tools, null, events::add).text());
        assertEquals(2, sent.size(), "Agent 429 应退避重试");
        assertTrue(events.stream().anyMatch(e -> "retry".equals(e.kind())
            && e.text().contains("HTTP 429") && e.text().contains("第 1/1 次重试中")),
            "重试事件应推前端：状态码+第几次/共几次，实际 " + events);
        assertTrue(events.stream().anyMatch(e -> "retry_recovered".equals(e.kind())),
            "重试成功应推恢复事件，实际 " + events);
    }

    @Test void truncatedSseRetriesNonStream() throws Exception {
        // Clark 实测 2027 清远：HTTP200 只有 event: response.created/in_progress 开头，流被截断内容为空
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(
            () -> new Config("RESPONSES", "https://relay.example.com", "sk-test", "gpt-x", 30, 0, null), json,
            request -> {
                sent.add(request);
                if (sent.size() == 1) return new Response(200,
                    "event: response.created\ndata: {\"type\":\"response.created\",\"response\":{\"status\":\"in_progress\"}}\n\n");
                return new Response(200,
                    "{\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"ok\"}]}]}");
            });
        assertEquals("ok", service.chat(List.of(Message.user("hi")), false),
            "截断 SSE 应改非流式重试成功");
        assertEquals(2, sent.size());
        assertTrue(json.readTree(sent.get(0).body()).path("stream").asBoolean(), "首次流式");
        assertFalse(json.readTree(sent.get(1).body()).path("stream").asBoolean(),
            "空内容后改 stream=false 非流式重试");
        assertTrue(AiModelService.isIncompleteSse(
            "event: response.created\ndata: {\"type\":\"response.created\"}\n\n", null));
        assertFalse(AiModelService.isIncompleteSse(
            "event: response.completed\ndata: {\"type\":\"response.completed\"}\n\n", null));
    }
}
