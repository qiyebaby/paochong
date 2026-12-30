package com.running.studio.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.running.studio.ai.AiModelSettingsService.Config;
import com.running.studio.common.ApiException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient.Version;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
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

    /** 模型发起的工具调用（Responses function calling）。 */
    public record ToolCall(String name, String arguments) {}
    /** Agent 一轮回复：文本和/或工具调用；toolsUnsupported=true 表示中转不支持 function calling，调用方降级 JSON 协议。
     *  webSearchUsed=true 表示本轮请求带了 AI 自带 web_search 工具且未被中转拒绝；citations 为回复引用来源。 */
    public record AgentReply(String text, List<ToolCall> toolCalls, boolean toolsUnsupported,
                             boolean webSearchUsed, List<Citation> citations) {
        public AgentReply(String text, List<ToolCall> toolCalls, boolean toolsUnsupported) {
            this(text, toolCalls, toolsUnsupported, false, List.of());
        }
    }

    /** AI 过程事件：kind=search/open_page（联网过程）/retry（中转重试中）/retry_recovered（重试后恢复）；text 为展示文案。 */
    public record WebEvent(String kind, String text) {}
    /** 回复引用来源（annotations url_citation）。 */
    public record Citation(String title, String url) {}
    /** 带联网标记的对话结果：webSearchUsed=false 表示中转不支持/非 Responses 形式，调用方走后端检索兜底。 */
    public record WebChatResult(String text, boolean webSearchUsed,
                                List<WebEvent> events, List<Citation> citations) {}
    /** 带联网标记的 JSON 结果。 */
    public record JsonWebResult(JsonNode node, boolean webSearchUsed,
                                List<WebEvent> events, List<Citation> citations) {}

    public record Message(String role, String content) {
        public static Message system(String content) { return new Message("system", content); }
        public static Message user(String content) { return new Message("user", content); }
        public static Message assistant(String content) { return new Message("assistant", content); }
    }

    /** HTTP 传输抽象：生产走 HttpClient，测试注入 mock。 */
    public interface Transport {
        Response send(Request request) throws Exception;
    }
    /** probe=true（拉模型/测试连接）：timeoutSeconds 是含全部 TLS 档位的总预算，绝不逐档叠加。 */
    public record Request(String method, String url, Map<String, String> headers, String body,
                          int timeoutSeconds, boolean probe) {
        public Request(String method, String url, Map<String, String> headers, String body, int timeoutSeconds) {
            this(method, url, headers, body, timeoutSeconds, false);
        }
        public Request(String url, Map<String, String> headers, String body, int timeoutSeconds) {
            this("POST", url, headers, body, timeoutSeconds, false);
        }
    }
    /** 拉模型/测试连接总超时上限（秒）：四档 TLS 共享此预算，前端 25 秒超时在其后。 */
    static final int PROBE_BUDGET_SECONDS = 20;
    /** 中转响应：状态、响应头、Body 原文（像代理代码一样全量 LOG，失败原文透传前端）。 */
    public record Response(int status, String body, Map<String, String> headers) {
        public Response(int status, String body) { this(status, body, Map.of()); }
    }

    /** 不支持参数持久化：按模型+接口记住，重启不忘（生产存 sys_setting，测试可注入内存实现）。 */
    interface UnsupportedStore {
        Map<String, List<String>> load();
        void save(Map<String, List<String>> unsupported);
    }

    private final Supplier<Config> configSupplier;
    private final ObjectMapper json;
    private final Transport transport;
    private final UnsupportedStore unsupportedStore;

    @Autowired
    public AiModelService(AiModelSettingsService settings, ObjectMapper json) {
        this(settings::config, json, new HttpTransport(), new UnsupportedStore() {
            public Map<String, List<String>> load() { return settings.loadUnsupportedOptions(); }
            public void save(Map<String, List<String>> unsupported) { settings.saveUnsupportedOptions(unsupported); }
        });
    }

    AiModelService(Supplier<Config> configSupplier, ObjectMapper json, Transport transport) {
        this(configSupplier, json, transport, null);
    }

    AiModelService(Supplier<Config> configSupplier, ObjectMapper json, Transport transport,
                   UnsupportedStore unsupportedStore) {
        this.configSupplier = configSupplier;
        this.json = json;
        this.transport = transport;
        this.unsupportedStore = unsupportedStore;
        ensureUnsupportedLoaded();
    }

    /** 对话返回纯文本；json=true 时要求模型只输出 JSON（OpenAI 形式带 response_format，中转站不支持时自动降级重试）。 */
    public String chat(List<Message> messages, boolean jsonMode) {
        return chat(messages, jsonMode, null);
    }

    /** modelOverride 非空时本次调用改用该模型（聊天窗口切换），空则用系统配置的默认模型。 */
    public String chat(List<Message> messages, boolean jsonMode, String modelOverride) {
        return chatCore(messages, jsonMode, modelOverride, false, null).text();
    }

    /**
     * AI 自带联网对话：Responses 形式请求带 tools:[{type:"web_search"}]，模型自主搜索/打开页面；
     * 过程事件（搜索关键词、打开页面 URL）经 onEvent 回调，引用来源随结果返回。
     * 非 Responses 形式或中转 400 拒绝 web_search（自动去掉降级并记住）时 webSearchUsed=false，
     * 调用方据此走后端检索兜底。注意传输层聚合完整响应后才回调事件，非逐字实时流。
     */
    public WebChatResult chatWeb(List<Message> messages, boolean jsonMode, String modelOverride,
                                 Consumer<WebEvent> onEvent) {
        return chatCore(messages, jsonMode, modelOverride, true, onEvent);
    }

    /** 当前配置是否已填完整（后台检索检查决定走 AI 联网还是后端检索用）。 */
    public boolean isConfigured() {
        Config config = configSupplier.get();
        return config != null && config.configured();
    }

    private WebChatResult chatCore(List<Message> messages, boolean jsonMode, String modelOverride,
                                   boolean wantWebSearch, Consumer<WebEvent> onEvent) {
        Config config = effectiveConfig(modelOverride);
        if (config == null || !config.configured())
            throw new ApiException(503, "AI 模型未配置（"
                + (config == null ? "尚未填写接口地址、API Key 与模型名称" : config.missingReason())
                + "），请先在系统配置的「AI 模型」里填写后再用");
        Options options = initialOptions(config, jsonMode, wantWebSearch);
        int maxAttempts = Math.max(2, config.maxRetries() + 1); // 408/429/空内容至少退避重试一次
        int emptyStage = 0; // 0 未重试，1 已改非流式，2 已退避重试
        int retriesDone = 0;
        Exception lastError = null;
        for (int attempt = 1; attempt <= maxAttempts; ) {
            Request request = buildRequest(config, messages, options, MAX_TOKENS, json);
            Response response;
            try {
                response = sendLogged("对话", config, request);
            } catch (Exception error) {
                if (error instanceof InterruptedException || Thread.currentThread().isInterrupted())
                    throw new ApiException(499, "AI 请求已取消（页面关闭或闲置断开），中转连接已释放");
                lastError = error;
                log.warn("AI 模型请求失败（第 {}/{} 次）: {}", attempt, maxAttempts, describe(error));
                if (attempt >= maxAttempts) break;
                retriesDone++;
                emitRetry(onEvent, "请求异常（" + describe(error) + "）", retriesDone, maxAttempts - 1);
                sleepBeforeRetry(attempt, maxAttempts);
                attempt++;
                continue;
            }
            int status = response.status();
            if (status >= 200 && status < 300) {
                String text = parseResponse(config.format(), response.body(), json, response.headers());
                if (text == null || text.isBlank()) {
                    boolean incomplete = isIncompleteSse(response.body(), response.headers());
                    log.warn("AI 模型返回内容为空{}，响应长度={} 字节，{}",
                        incomplete ? "（SSE 未完成：只有 created/in_progress，无 completed/文本，疑似流被截断）" : "",
                        response.body() == null ? 0 : response.body().getBytes(StandardCharsets.UTF_8).length,
                        streamSummary(response.body()));
                    if (emptyStage == 0 && options.stream()) {
                        // 流式被截断/只回开头：改 stream=false 非流式重试，不直接失败。
                        emptyStage = 1;
                        retriesDone++;
                        emitRetry(onEvent, "空内容（流式未完成，改非流式）", retriesDone, retriesDone + 1);
                        options = options.withStream(false);
                        continue;
                    }
                    if (emptyStage < 2) {
                        emptyStage = 2;
                        retriesDone++;
                        emitRetry(onEvent, "空内容", retriesDone, retriesDone);
                        sleepBeforeRetry(attempt, attempt + 1);
                        continue;
                    }
                    throw new ApiException(502, "中转站返回 HTTP " + status + " 但模型内容为空（已改非流式并退避重试）"
                        + "\n请求地址：" + request.url() + "\n模型：" + config.model()
                        + "\n中转返回原文：" + redact(response.body(), config));
                }
                emitRetryRecovered(onEvent, retriesDone);
                List<WebEvent> events = parseWebEvents(response.body(), json);
                if (onEvent != null) events.forEach(onEvent);
                return new WebChatResult(text, options.webSearch(), events,
                    parseCitations(response.body(), json));
            }
            String detail = errorDetail(response.body(), json);
            // 中转站/模型对可选字段支持不一（response_format、temperature、max_tokens），400 时逐项降级，
            // 降级不消耗重试次数；未知 400 一次去掉全部可选字段再试。
            if (status == 400 && options.any()) {
                Options downgraded = options.downgrade(detail);
                if (!downgraded.equals(options)) {
                    log.warn("AI 模型接口返回 400（{}），降级可选字段后重试：{}", detail, downgraded);
                    rememberDowngrade(config, options, downgraded);
                    options = downgraded;
                    continue;
                }
            }
            if (isNoChannel(detail)) {
                throw new ApiException(502, "中转站返回 HTTP " + status
                    + "\n请求地址：" + request.url() + "\n模型：" + config.model()
                    + "\n中转返回原文：" + redact(response.body(), config)
                    + "\n说明：请求已到达中转站，但该账号分组下没有此模型的可用渠道，"
                    + "请在聊天窗口换一个模型，或到中转站后台给该 Key 换分组/开通此模型渠道。");
            }
            if ((status >= 500 || status == 429 || status == 408) && attempt < maxAttempts) {
                log.warn("AI 模型接口返回 HTTP {}（第 {}/{} 次），重试中", status, attempt, maxAttempts);
                retriesDone++;
                emitRetry(onEvent, "HTTP " + status, retriesDone, maxAttempts - 1);
                sleepBeforeRetry(retriesDone, retriesDone + 1, status == 429);
                attempt++;
                continue;
            }
            throw new ApiException(502, "中转站返回 HTTP " + status
                + (retriesDone > 0 ? "（已重试 " + retriesDone + " 次仍失败）" : "")
                + "\n请求地址：" + request.url() + "\n模型：" + config.model()
                + "\n中转返回原文：" + redact(response.body(), config)
                + httpHint(status));
        }
        throw new ApiException(502, "AI 中转请求异常（已重试 " + retriesDone + " 次）"
            + "\n请求地址：" + endpoint(config.baseUrl(), config.format())
            + "\n模型：" + config.model()
            + "\n异常原文：" + redact(exceptionChain(lastError), config)
            + "\n说明：" + classify(lastError, config));
    }

    /**
     * 统一发送并 LOG（Clark 代理代码同款）：请求地址/模型/接口形式、响应 Status、Headers、
     * 失败 Body 原文、成功流式事件摘要。Key 只进请求头，日志与错误信息里一律脱敏。
     */
    private Response sendLogged(String label, Config config, Request request) throws Exception {
        log.info("AI 中转请求[{}] {} {} 模型={} 接口形式={}", label, request.method(), request.url(),
            config == null ? "" : config.model(), config == null ? "" : config.format());
        long began = System.currentTimeMillis();
        try {
            Response response = transport.send(request);
            long elapsed = System.currentTimeMillis() - began;
            if (response.status() >= 200 && response.status() < 300) {
                log.info("AI 中转响应[{}] Status={} 耗时={}ms Headers={} {}",
                    label, response.status(), elapsed, safeHeaders(response.headers()),
                    streamSummary(response.body()));
            } else {
                log.error("AI 中转响应[{}] Status={} 耗时={}ms Headers={} Body={}",
                    label, response.status(), elapsed, safeHeaders(response.headers()),
                    redact(response.body(), config));
            }
            return response;
        } catch (Exception error) {
            log.error("AI 中转请求[{}] 异常 耗时={}ms {} {}", label,
                System.currentTimeMillis() - began, exceptionChain(error), request.url(), error);
            throw error;
        }
    }

    /** 成功响应摘要：字节数 + SSE 事件类型计数，不把模型全文打进日志。 */
    static String streamSummary(String body) {
        if (body == null || body.isBlank()) return "Body 为空";
        int bytes = body.getBytes(StandardCharsets.UTF_8).length;
        if (!body.contains("data:")) return "Body " + bytes + " 字节（非流式）";
        Map<String, Integer> events = new LinkedHashMap<>();
        int dataLines = 0;
        for (String line : body.split("\\R")) {
            String t = line.trim();
            if (t.startsWith("event:")) events.merge(t.substring(6).trim(), 1, Integer::sum);
            else if (t.startsWith("data:")) dataLines++;
        }
        return "Body " + bytes + " 字节，SSE data 行 " + dataLines + "，事件 " + events;
    }

    /** 响应头进日志前脱敏：cookie/鉴权类只留键名。 */
    static String safeHeaders(Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) return "{}";
        Map<String, String> safe = new LinkedHashMap<>();
        headers.forEach((k, v) -> {
            String key = k == null ? "" : k.toLowerCase();
            safe.put(k, key.contains("cookie") || key.contains("authorization")
                || key.contains("api-key") || key.contains("token") ? "***" : v);
        });
        return safe.toString();
    }

    /** 原文透传前的最后一道脱敏：中转若回显 Key，替换掉。 */
    static String redact(String text, Config config) {
        if (text == null) return "";
        String key = config == null ? null : config.apiKey();
        return key == null || key.isBlank() ? text : text.replace(key, "***");
    }

    /** 异常类与原文全链：本地异常（超时/TLS）也原样显示，不包装成固定文案。 */
    static String exceptionChain(Throwable error) {
        StringBuilder out = new StringBuilder();
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (!out.isEmpty()) out.append(" <- ");
            out.append(t.getClass().getName());
            if (t.getMessage() != null && !t.getMessage().isBlank())
                out.append(": ").append(t.getMessage());
            if (t.getCause() == t) break;
        }
        return out.toString();
    }

    private Config effectiveConfig(String modelOverride) {
        Config config = configSupplier.get();
        if (config == null || modelOverride == null || modelOverride.isBlank()) return config;
        String model = modelOverride.trim();
        if (model.length() > 100) throw new ApiException(400, "模型名称最多 100 字");
        return new Config(config.format(), config.baseUrl(), config.apiKey(), model,
            config.timeoutSeconds(), config.maxRetries(), config.temperature(), config.userAgent());
    }

    /** 中转站模型列表：models 为模型 id，defaultModel 为系统配置的默认模型。 */
    public record ModelList(List<String> models, String defaultModel, String endpoint) {}

    /**
     * 用已保存的接口地址与 Key 拉中转站 GET /v1/models（OpenAI 与 Anthropic 形式都试此路径，
     * Anthropic 官方与多数中转站均支持）。不要求已填默认模型；失败明确报错，不返回空列表冒充成功。
     */
    public ModelList listModels() {
        Config config = configSupplier.get();
        if (config == null || config.baseUrl() == null || config.baseUrl().isBlank()
                || config.apiKey() == null || config.apiKey().isBlank())
            throw new ApiException(503, "AI 模型未配置完整（"
                + (config == null ? "尚未填写接口地址与 API Key"
                    : config.baseUrl() == null || config.baseUrl().isBlank() ? "尚未填写接口地址" : "尚未填写 API Key")
                + "），请先在系统配置的「AI 模型」里填写并保存后再拉取模型");
        String url = AiModelSettingsService.normalizeBase(config.baseUrl()) + "/v1/models";
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + config.apiKey());
        headers.put("Accept", "application/json");
        headers.put("User-Agent", config.effectiveUserAgent());
        if (AiModelSettingsService.FORMAT_ANTHROPIC.equals(config.format())) {
            headers.put("x-api-key", config.apiKey());
            headers.put("anthropic-version", "2023-06-01");
        }
        Response response;
        try {
            response = sendLogged("拉取模型", config, new Request("GET", url, headers, null,
                PROBE_BUDGET_SECONDS, true));
        } catch (Exception error) {
            throw new ApiException(502, "拉取模型列表异常\n请求地址：" + url
                + "\n异常原文：" + redact(exceptionChain(error), config)
                + "\n说明：" + classify(error, config, url));
        }
        if (response.status() < 200 || response.status() >= 300) {
            String detail = errorDetail(response.body(), json);
            throw new ApiException(502, "拉取模型列表失败：中转站返回 HTTP " + response.status()
                + "\n请求地址：" + url
                + "\n中转返回原文：" + redact(response.body(), config)
                + httpHint(response.status()) + "。也可直接手动填写模型名");
        }
        List<String> models = parseModelList(response.body(), json);
        if (models.isEmpty())
            throw new ApiException(502, "中转站模型列表为空或格式无法识别\n请求地址：" + url
                + "\n中转返回原文：" + redact(response.body(), config)
                + "\n也可直接手动填写模型名");
        return new ModelList(models, config.model() == null ? "" : config.model(), url);
    }

    /** 解析 /v1/models：标准 data[].id，兼容 models[] 字符串/对象与顶层数组。 */
    static List<String> parseModelList(String body, ObjectMapper json) {
        List<String> models = new ArrayList<>();
        if (body == null || body.isBlank()) return models;
        JsonNode root;
        try { root = json.readTree(body); } catch (Exception error) { return models; }
        JsonNode array = root.isArray() ? root
            : root.path("data").isArray() ? root.path("data")
            : root.path("models").isArray() ? root.path("models") : null;
        if (array == null) return models;
        for (JsonNode item : array) {
            String id = item.isTextual() ? item.asText()
                : item.path("id").isTextual() ? item.path("id").asText()
                : item.path("name").asText("");
            id = id == null ? "" : id.trim();
            if (!id.isBlank() && !models.contains(id)) models.add(id);
        }
        return models;
    }

    /** 可选请求字段开关：中转站/模型不支持时逐项关闭（400 指向哪个参数就去掉哪个重试）。 */
    record Options(boolean responseFormat, boolean temperature, boolean maxTokens,
                   boolean stream, boolean toolChoice, boolean webSearch) {
        Options(boolean responseFormat, boolean temperature, boolean maxTokens) {
            this(responseFormat, temperature, maxTokens, true, true, false);
        }
        Options(boolean responseFormat, boolean temperature, boolean maxTokens,
                boolean stream, boolean toolChoice) {
            this(responseFormat, temperature, maxTokens, stream, toolChoice, false);
        }
        boolean any() { return responseFormat || temperature || maxTokens || stream || toolChoice || webSearch; }
        Options withStream(boolean value) {
            return new Options(responseFormat, temperature, maxTokens, value, toolChoice, webSearch);
        }
        /** 400 详情指向具体参数时只关那一项；指向不明的未知 400 一次关全部可选字段。 */
        Options downgrade(String detail) {
            String d = detail == null ? "" : detail.toLowerCase();
            // web_search 被拒必须先单独去掉：只降级联网、不误伤 function calling 与其他可选字段。
            if (webSearch && d.contains("web_search"))
                return new Options(responseFormat, temperature, maxTokens, stream, toolChoice, false);
            if (temperature && d.contains("temperature"))
                return new Options(responseFormat, false, maxTokens, stream, toolChoice, webSearch);
            if (responseFormat && (d.contains("response_format") || d.contains("text.format") || d.contains("json_object") || d.contains("json mode")))
                return new Options(false, temperature, maxTokens, stream, toolChoice, webSearch);
            if (maxTokens && (d.contains("max_tokens") || d.contains("max_completion_tokens") || d.contains("max_output_tokens") || d.contains("max output")))
                return new Options(responseFormat, temperature, false, stream, toolChoice, webSearch);
            if (toolChoice && d.contains("tool_choice"))
                return new Options(responseFormat, temperature, maxTokens, stream, false, webSearch);
            if (stream && d.contains("stream"))
                return new Options(responseFormat, temperature, maxTokens, false, toolChoice, webSearch);
            return new Options(false, false, false, false, false, false);
        }
        Options intersect(Options other) {
            return new Options(responseFormat && other.responseFormat, temperature && other.temperature,
                maxTokens && other.maxTokens, stream && other.stream, toolChoice && other.toolChoice,
                webSearch && other.webSearch);
        }
    }

    /** 已确认不支持的可选参数（按接口形式+地址+模型记住，后续请求直接不传，不再每轮先吃一个 400）。 */
    private static final Map<String, Options> UNSUPPORTED_OPTIONS = new ConcurrentHashMap<>();

    private static String optionsKey(Config config) {
        return config.format() + "|" + AiModelSettingsService.normalizeBase(config.baseUrl())
            + "|" + config.model();
    }

    /** 初始可选字段：温度配置为空不传；已确认不支持的参数直接关掉。 */
    static Options initialOptions(Config config, boolean jsonMode) {
        return initialOptions(config, jsonMode, false);
    }

    /** wantWebSearch 仅 Responses 形式生效；已确认中转不支持 web_search 的直接不带（调用方走后端检索兜底）。 */
    static Options initialOptions(Config config, boolean jsonMode, boolean wantWebSearch) {
        boolean web = wantWebSearch
            && AiModelSettingsService.FORMAT_RESPONSES.equals(config.format());
        // web_search 与 JSON mode（response_format/text.format）不能共存（中转 400 实测）：
        // 带联网时默认不传 JSON mode，靠提示词+宽松提取拿 JSON，不浪费一次降级调用。
        Options options = new Options(jsonMode && !web, config.temperature() != null, true, true, true, web);
        Options cached = UNSUPPORTED_OPTIONS.get(optionsKey(config));
        return cached == null ? options : options.intersect(cached);
    }

    private static volatile boolean unsupportedLoaded;

    /** 首次使用时从持久化加载已确认不支持的参数（重启不忘）。 */
    private void ensureUnsupportedLoaded() {
        if (unsupportedLoaded || unsupportedStore == null) return;
        synchronized (UNSUPPORTED_OPTIONS) {
            if (unsupportedLoaded) return;
            try {
                unsupportedStore.load().forEach((key, disabled) ->
                    UNSUPPORTED_OPTIONS.merge(key, optionsFromDisabled(disabled), Options::intersect));
            } catch (Exception ignored) {}
            unsupportedLoaded = true;
        }
    }

    private static Options optionsFromDisabled(List<String> disabled) {
        List<String> d = disabled == null ? List.of() : disabled;
        return new Options(!d.contains("responseFormat"), !d.contains("temperature"),
            !d.contains("maxTokens"), !d.contains("stream"), !d.contains("toolChoice"),
            !d.contains("webSearch"));
    }

    private static List<String> disabledNames(Options options) {
        List<String> disabled = new ArrayList<>();
        if (!options.responseFormat()) disabled.add("responseFormat");
        if (!options.temperature()) disabled.add("temperature");
        if (!options.maxTokens()) disabled.add("maxTokens");
        if (!options.stream()) disabled.add("stream");
        if (!options.toolChoice()) disabled.add("toolChoice");
        if (!options.webSearch()) disabled.add("webSearch");
        return disabled;
    }

    /** 测试隔离：清掉已记住的不支持参数（含已加载标记，下个实例重新从持久化加载）。 */
    static void clearUnsupportedOptions() {
        UNSUPPORTED_OPTIONS.clear();
        unsupportedLoaded = false;
    }

    /** 只记本次新关掉的参数（before 有、after 没有），不把本次没请求的参数误记为不支持。 */
    private void rememberDowngrade(Config config, Options before, Options after) {
        Options delta = new Options(
            !(before.responseFormat() && !after.responseFormat()),
            !(before.temperature() && !after.temperature()),
            !(before.maxTokens() && !after.maxTokens()),
            !(before.stream() && !after.stream()),
            !(before.toolChoice() && !after.toolChoice()),
            !(before.webSearch() && !after.webSearch()));
        if (delta.equals(new Options(true, true, true, true, true, true))) return;
        UNSUPPORTED_OPTIONS.merge(optionsKey(config), delta, Options::intersect);
        if (unsupportedStore != null) {
            Map<String, List<String>> all = new LinkedHashMap<>();
            UNSUPPORTED_OPTIONS.forEach((key, value) -> all.put(key, disabledNames(value)));
            try { unsupportedStore.save(all); } catch (Exception ignored) {}
        }
    }

    /** 测试连接结果：不含 Key，只回状态、耗时、实际请求地址与中转站返回摘要。 */
    public record TestResult(boolean ok, int status, long elapsedMs, String endpoint,
                             String format, String model, String message) {}

    /** 真实发最小请求测试中转站连通性（不重试、短超时），失败给出具体阶段与建议。 */
    public TestResult testConnection() {
        Config config = configSupplier.get();
        long began = System.currentTimeMillis();
        if (config == null || !config.configured())
            return new TestResult(false, 0, 0, "", config == null ? "" : config.format(),
                config == null ? "" : config.model(),
                "尚未配置完整：" + (config == null ? "接口地址、API Key 与模型名称" : config.missingReason()));
        String endpoint = endpoint(config.baseUrl(), config.format());
        try {
            Options options = initialOptions(config, false);
            // 测试连接不带 temperature（探活只验连通），其余可选字段 400 时降级重试。
            options = new Options(false, false, options.maxTokens(), options.stream(), options.toolChoice());
            Request request;
            Response response;
            while (true) {
                request = buildRequest(config,
                    List.of(Message.user("ping，请只回复 pong")), options, 16, json);
                Request timed = new Request("POST", request.url(), request.headers(), request.body(),
                    PROBE_BUDGET_SECONDS, true);
                response = sendLogged("测试连接", config, timed);
                if (response.status() != 400 || !options.any()) break;
                Options downgraded = options.downgrade(errorDetail(response.body(), json));
                if (downgraded.equals(options)) break;
                log.warn("测试连接 400，降级可选字段后重试：{}", downgraded);
                rememberDowngrade(config, options, downgraded);
                options = downgraded;
            }
            long elapsed = System.currentTimeMillis() - began;
            if (response.status() >= 200 && response.status() < 300) {
                String text = parseResponse(config.format(), response.body(), json, response.headers());
                return new TestResult(text != null && !text.isBlank(), response.status(), elapsed,
                    endpoint, config.format(), config.model(),
                    text != null && !text.isBlank()
                        ? "连接成功，模型已回复：" + abbreviate(text, 60)
                        : "已连通（HTTP " + response.status() + "）但模型回复为空，请检查模型名称。"
                            + "\n中转返回原文：" + redact(response.body(), config));
            }
            String detail = errorDetail(response.body(), json);
            return new TestResult(false, response.status(), elapsed, endpoint, config.format(), config.model(),
                "中转站返回 HTTP " + response.status()
                    + "\n中转返回原文：" + redact(response.body(), config)
                    + (isNoChannel(detail)
                        ? "。请求已到达中转站，但该账号分组下没有模型 " + config.model()
                            + " 的可用渠道；请换一个模型，或到中转站后台给该 Key 换分组/开通此模型渠道。"
                        : httpHint(response.status())));
        } catch (Exception error) {
            return new TestResult(false, 0, System.currentTimeMillis() - began, endpoint,
                config.format(), config.model(),
                "异常原文：" + redact(exceptionChain(error), config)
                    + "\n说明：" + classify(error, config));
        }
    }

    /** 中转站业务错误：已到达但分组无此模型渠道（与地址/Key 连通无关）。 */
    static boolean isNoChannel(String detail) {
        String d = detail == null ? "" : detail.toLowerCase();
        return d.contains("no available channel") || d.contains("model_not_found")
            || d.contains("not configured for any group");
    }

    /** 400 是否指向可选请求参数（指向则去掉该参数重试，而不是直接失败/放弃工具）。 */
    static boolean mentionsOptionalParam(String detail) {
        String d = detail == null ? "" : detail.toLowerCase();
        return d.contains("temperature") || d.contains("response_format") || d.contains("text.format")
            || d.contains("max_tokens") || d.contains("max_completion_tokens")
            || d.contains("max_output_tokens") || d.contains("tool_choice") || d.contains("stream")
            || d.contains("web_search");
    }

    private static String httpHint(int status) {
        return switch (status) {
            case 401, 403 -> "。多为 Key 无效/无权限，或接口形式选错（OpenAI 兼容与 Anthropic 不要混选）";
            case 404 -> "。多为接口地址路径不对：地址填中转站根地址或带 /v1 均可，不要带其他路径；或模型名不存在";
            case 429 -> "。中转站限流或额度不足，已自动退避重试仍失败，稍后再试";
            case 408 -> "。中转站响应超时，已自动退避重试仍失败，稍后再试或换节点";
            default -> status >= 500 ? "。中转站服务异常，稍后再试或换节点" : "";
        };
    }

    /** 异常分类：TLS 握手/证书/连接/超时分别给出阶段与可操作建议（不关证书校验）。 */
    static String classify(Exception error, Config config) {
        return classify(error, config, config == null ? "" : endpoint(config.baseUrl(), config.format()));
    }

    static String classify(Exception error, Config config, String endpoint) {
        if (error == null) return "未知错误";
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SSLHandshakeException)
                return "TLS 握手失败（" + String.valueOf(t.getMessage())
                    + "），请求地址 " + endpoint + "。常见原因：地址端口与协议不匹配（如中转站实际是 http 或非 443 端口）、"
                    + "中转站 TLS 配置只支持特定版本/需要 SNI、或本地网络代理拦截。请核对中转站给的完整地址与端口；"
                    + "已自动依次降级重试 TLS 档位仍失败，多为本地网络/代理拦截 Java 流量或中转站按 TLS 指纹拒绝；"
                    + "若中转站提供 http 地址可改填 http 试连；也可换一个中转节点。证书校验未关闭。";
            if (t instanceof SSLPeerUnverifiedException)
                return "TLS 证书校验失败（" + String.valueOf(t.getMessage())
                    + "），请求地址 " + endpoint + "。中转站证书可能过期/自签/域名不匹配，请联系中转站或换节点；不要关闭证书校验。";
            if (t instanceof java.net.http.HttpConnectTimeoutException
                    || t instanceof java.net.ConnectException)
                return "连接中转站失败/超时（" + describe(error) + "），请求地址 " + endpoint
                    + "。请检查地址域名与端口、本地网络/VPN/代理是否能访问该中转站。";
            if (t instanceof java.net.http.HttpTimeoutException)
                return "中转站响应超时（" + describe(error) + "），请求地址 " + endpoint
                    + "。可在系统配置调大超时秒数，或换更快的模型/节点。";
            if (t instanceof java.net.UnknownHostException)
                return "接口地址域名解析失败（" + describe(error) + "），请求地址 " + endpoint
                    + "。请核对域名拼写与本地 DNS。";
        }
        return describe(error) + "，请求地址 " + endpoint + "，请检查网络与接口地址";
    }

    static String stripTags(String body) {
        if (body == null) return "";
        return body.replaceAll("(?s)<[^>]+>", " ");
    }

    /** 对话并把返回解析为 JSON（容忍代码块包裹）；解析失败明确报错，不猜。 */
    public JsonNode chatJson(List<Message> messages) {
        return chatJson(messages, null);
    }

    public JsonNode chatJson(List<Message> messages, String modelOverride) {
        return chatJsonWeb(messages, modelOverride, false, null).node();
    }

    /** AI 自带联网并解析 JSON：webSearchUsed=false 时调用方走后端检索兜底。 */
    public JsonWebResult chatJsonWeb(List<Message> messages, String modelOverride,
                                     Consumer<WebEvent> onEvent) {
        return chatJsonWeb(messages, modelOverride, true, onEvent);
    }

    private JsonWebResult chatJsonWeb(List<Message> messages, String modelOverride,
                                      boolean wantWebSearch, Consumer<WebEvent> onEvent) {
        // AI 自适配：后端只给目标字段结构与校验规则（在 messages 里），不为每种返回格式写固定解析器。
        // 返回任意合理格式先宽松提取；解析/结构不合要求时把错误与原文发回 AI，由 AI 自行重整为目标结构，
        // 最多自修复 3 轮；后端只做最终校验，修不好才具体报错且不写入。
        List<Message> context = new ArrayList<>(messages);
        String firstSummary = null;
        String lastSummary = null;
        for (int attempt = 1; attempt <= 4; attempt++) {
            WebChatResult result = chatCore(context, true, modelOverride, wantWebSearch, onEvent);
            JsonNode node = parseJsonText(result.text(), json);
            String problem = node == null ? "返回内容无法解析为 JSON"
                : (!node.isObject() && !node.isArray() ? "返回的 JSON 不是对象/数组结构" : null);
            if (problem == null)
                return new JsonWebResult(node, result.webSearchUsed(), result.events(), result.citations());
            if (firstSummary == null) firstSummary = abbreviate(result.text(), 500);
            lastSummary = abbreviate(result.text(), 500);
            if (attempt == 4) break;
            log.warn("AI 返回结构不合要求（{}），第 {} 次发回 AI 自修复。原文摘要：{}",
                problem, attempt, abbreviate(result.text(), 300));
            context.add(Message.assistant(abbreviate(result.text(), 6000)));
            context.add(Message.user("你上一次的返回有问题：" + problem + "。"
                + "请你自行把刚才查到的信息重新整理为前面要求的目标字段结构，只输出一个纯 JSON 对象："
                + "不要 markdown 代码块、不要前后说明、不要 {\"final\":...} 包装、字符串用双引号、"
                + "不要尾逗号、括号完整闭合；查不到的字段留空，不要编造。"
                + "不需要重新联网搜索，用你刚才已经查到的内容重整即可；确实没查到就输出空对象 {} 并在字段里留空。"));
        }
        throw new ApiException(502, "补全/检索失败：AI 已返回内容，但经 3 轮自修复仍无法整理为目标结构"
            + "（未写入任何数据）"
            + "\n第一次返回摘要：" + firstSummary
            + "\n最后一次返回摘要：" + lastSummary);
    }

    /**
     * 容错解析模型文本为 JSON：代码块、前后说明、截断、单引号、尾逗号、
     * 未加引号的键、字符串内裸控制字符、{"final": "...JSON..."} 包装都尽量修复。
     * 修不好返回 null（调用方重试/具体报错），绝不猜字段值。
     */
    static JsonNode parseJsonText(String text, ObjectMapper json) {
        if (text == null || text.isBlank()) return null;
        String raw = extractJsonRaw(text);
        if (raw == null) return null;
        for (String candidate : repairVariants(raw)) {
            try {
                JsonNode node = json.readTree(candidate);
                return unwrapJson(node, json);
            } catch (Exception ignored) { /* 试下一种修复 */ }
        }
        return null;
    }

    /** final/result/data 包装：内层是 JSON 文本或对象时解包一层。 */
    private static JsonNode unwrapJson(JsonNode node, ObjectMapper json) {
        if (node != null && node.isObject() && node.size() == 1) {
            for (String key : List.of("final", "result", "data")) {
                JsonNode inner = node.get(key);
                if (inner == null) continue;
                if (inner.isObject() || inner.isArray()) return inner;
                if (inner.isTextual()) {
                    JsonNode parsed = parseJsonText(inner.asText(), json);
                    if (parsed != null) return parsed;
                }
            }
        }
        return node;
    }

    /** 提取第一段 JSON 原文：完整配平取到闭合处，截断则取到文本末尾交给修复。 */
    static String extractJsonRaw(String text) {
        String complete = extractJson(text);
        if (complete != null) return complete;
        if (text == null) return null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '{' || c == '[') return text.substring(i).trim();
        }
        return null;
    }

    private static List<String> repairVariants(String raw) {
        List<String> variants = new ArrayList<>();
        String v1 = raw.replaceAll("(?s)```(?:json)?", "").trim();
        variants.add(v1);
        String v2 = closeTruncated(stripTrailingCommas(v1));
        if (!variants.contains(v2)) variants.add(v2);
        String v3 = closeTruncated(stripTrailingCommas(singleToDoubleQuotes(v1)));
        if (!variants.contains(v3)) variants.add(v3);
        String v4 = closeTruncated(stripTrailingCommas(quoteBareKeys(singleToDoubleQuotes(v1))));
        if (!variants.contains(v4)) variants.add(v4);
        String v5 = closeTruncated(stripTrailingCommas(escapeControlChars(v4)));
        if (!variants.contains(v5)) variants.add(v5);
        return variants;
    }

    private static String stripTrailingCommas(String s) {
        return s.replaceAll(",\\s*([}\\]])", "$1");
    }

    /** 单引号字符串转双引号（双引号字符串内部不动，内部双引号转义）。 */
    private static String singleToDoubleQuotes(String s) {
        StringBuilder out = new StringBuilder();
        boolean inDouble = false, inSingle = false, escaped = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (escaped) { out.append(c); escaped = false; continue; }
            if (c == '\\' && (inDouble || inSingle)) { out.append(c); escaped = true; continue; }
            if (inDouble) {
                out.append(c);
                if (c == '"') inDouble = false;
            } else if (inSingle) {
                if (c == '\'') { out.append('"'); inSingle = false; }
                else if (c == '"') out.append("\\\"");
                else out.append(c);
            } else if (c == '"') { out.append(c); inDouble = true; }
            else if (c == '\'') { out.append('"'); inSingle = true; }
            else out.append(c);
        }
        return out.toString();
    }

    /** 未加引号的键补引号：{name: 1} → {"name": 1}。 */
    private static String quoteBareKeys(String s) {
        return s.replaceAll("([{,]\\s*)([A-Za-z_][A-Za-z0-9_]*)(\\s*:)", "$1\"$2\"$3");
    }

    /** 字符串内裸换行/制表符转义。 */
    private static String escapeControlChars(String s) {
        StringBuilder out = new StringBuilder();
        boolean inString = false, escaped = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (escaped) { out.append(c); escaped = false; continue; }
            if (c == '\\' && inString) { out.append(c); escaped = true; continue; }
            if (c == '"') { out.append(c); inString = !inString; continue; }
            if (inString && c == '\n') out.append("\\n");
            else if (inString && c == '\r') out.append("\\r");
            else if (inString && c == '\t') out.append("\\t");
            else out.append(c);
        }
        return out.toString();
    }

    /** 截断修复：未闭合字符串补引号，未闭合括号按栈逆序补齐，尾部悬空逗号/冒号去掉。 */
    private static String closeTruncated(String s) {
        String value = s.trim();
        java.util.Deque<Character> stack = new java.util.ArrayDeque<>();
        boolean inString = false, escaped = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
                continue;
            }
            if (c == '"') inString = true;
            else if (c == '{' || c == '[') stack.push(c);
            else if (c == '}' || c == ']') { if (!stack.isEmpty()) stack.pop(); }
        }
        StringBuilder out = new StringBuilder(value);
        if (inString) out.append('"');
        // 去掉尾部悬空的逗号/冒号（截断在键值中间时）
        String tail = out.toString().trim();
        while (tail.endsWith(",") || tail.endsWith(":"))
            tail = tail.substring(0, tail.length() - 1).trim();
        out = new StringBuilder(tail);
        while (!stack.isEmpty()) out.append(stack.pop() == '{' ? '}' : ']');
        return out.toString();
    }


    /**
     * Agent 一轮：Responses 形式带 function calling 工具定义；中转 400 拒绝 tools 时
     * 返回 toolsUnsupported 由调用方降级 JSON 工具协议。其他形式直接走普通对话（JSON 协议）。
     */
    public AgentReply chatAgent(List<Message> messages, ArrayNode tools, String modelOverride) {
        return chatAgent(messages, tools, modelOverride, null);
    }

    /**
     * Agent 一轮（带 AI 自带联网）：Responses 形式 function tools 与 web_search 并存，
     * 模型可自主搜索/打开官网；过程事件经 onEvent 回调。中转拒绝 web_search 时只去掉它重试
     * 并记住（function calling 不受影响）；拒绝全部 tools 才返回 toolsUnsupported 降级 JSON 协议。
     */
    public AgentReply chatAgent(List<Message> messages, ArrayNode tools, String modelOverride,
                                Consumer<WebEvent> onEvent) {
        Config config = effectiveConfig(modelOverride);
        if (config == null || !config.configured())
            throw new ApiException(503, "AI 模型未配置，请先在系统配置的「AI 模型」里填写后再用");
        if (!AiModelSettingsService.FORMAT_RESPONSES.equals(config.format()) || tools == null || tools.isEmpty()) {
            WebChatResult plain = chatCore(messages, false, modelOverride, true, onEvent);
            return new AgentReply(plain.text(), List.of(), true, plain.webSearchUsed(), plain.citations());
        }
        Options options = initialOptions(config, false, true);
        int maxAttempts = Math.max(2, config.maxRetries() + 1);
        int attempt = 1;
        int emptyStage = 0;
        int retriesDone = 0;
        while (true) {
            Request request = buildRequest(config, messages, options, MAX_TOKENS, json, tools);
            Response response;
            try { response = sendLogged("Agent", config, request); }
            catch (Exception error) {
                if (error instanceof InterruptedException || Thread.currentThread().isInterrupted())
                    throw new ApiException(499, "AI 请求已取消（页面关闭或闲置断开），中转连接已释放");
                if (attempt < maxAttempts) {
                    retriesDone++;
                    emitRetry(onEvent, "请求异常（" + describe(error) + "）", retriesDone, maxAttempts - 1);
                    sleepBeforeRetry(attempt, maxAttempts);
                    attempt++;
                    continue;
                }
                throw new ApiException(502, "AI 中转请求异常（已重试 " + retriesDone + " 次）\n请求地址：" + request.url()
                    + "\n模型：" + config.model() + "\n异常原文：" + redact(exceptionChain(error), config));
            }
            int status = response.status();
            if (status >= 200 && status < 300) {
                List<ToolCall> calls = parseToolCalls(response.body(), json);
                String text = null;
                try { text = parseResponse(config.format(), response.body(), json, response.headers()); } catch (Exception ignored) {}
                if ((text == null || text.isBlank()) && calls.isEmpty()) {
                    boolean incomplete = isIncompleteSse(response.body(), response.headers());
                    log.warn("Agent 模型未返回内容{}，响应长度={} 字节，{}",
                        incomplete ? "（SSE 未完成：只有 created/in_progress，无 completed/文本，疑似流被截断）" : "",
                        response.body() == null ? 0 : response.body().getBytes(StandardCharsets.UTF_8).length,
                        streamSummary(response.body()));
                    if (emptyStage == 0 && options.stream()) {
                        emptyStage = 1;
                        retriesDone++;
                        emitRetry(onEvent, "空内容（流式未完成，改非流式）", retriesDone, retriesDone + 1);
                        options = options.withStream(false);
                        continue;
                    }
                    if (emptyStage < 2) {
                        emptyStage = 2;
                        retriesDone++;
                        emitRetry(onEvent, "空内容", retriesDone, retriesDone);
                        sleepBeforeRetry(1, 2);
                        continue;
                    }
                    throw new ApiException(502, "中转站返回 HTTP " + status
                        + " 但模型内容为空（已改非流式并退避重试）"
                        + "\n请求地址：" + request.url() + "\n模型：" + config.model()
                        + "\n中转返回原文：" + redact(response.body(), config));
                }
                emitRetryRecovered(onEvent, retriesDone);
                if (onEvent != null) parseWebEvents(response.body(), json).forEach(onEvent);
                return new AgentReply(text, calls, false, options.webSearch(),
                    parseCitations(response.body(), json));
            }
            String detail = errorDetail(response.body(), json);
            // 400 指向可选参数（如 temperature 不支持）：去掉该参数重试，并记住后续轮次直接不传。
            // 必须排在 tools 不支持判定之前：tool_choice 也是可选参数，先降级它再谈放弃 function calling。
            if (status == 400 && options.any()
                    && mentionsOptionalParam(detail)) {
                Options downgraded = options.downgrade(detail);
                if (!downgraded.equals(options)) {
                    log.warn("Agent 接口返回 400（{}），降级可选字段后重试：{}", detail, downgraded);
                    rememberDowngrade(config, options, downgraded);
                    options = downgraded;
                    continue;
                }
            }
            if (status == 400 && options.webSearch()
                    && detail.toLowerCase().matches(".*(tool|function).*")) {
                // 400 只说 tools 不支持、没点名 web_search：先只去掉 web_search 重试，
                // 保住 function calling；仍被拒才判定中转不支持工具。
                log.warn("中转拒绝带 web_search 的 tools（{}），去掉 web_search 重试并记住", detail);
                Options withoutWeb = new Options(options.responseFormat(), options.temperature(),
                    options.maxTokens(), options.stream(), options.toolChoice(), false);
                rememberDowngrade(config, options, withoutWeb);
                options = withoutWeb;
                continue;
            }
            if (status == 400 && detail.toLowerCase().matches(".*(tool|function).*")) {
                log.warn("中转不支持 function calling（{}），降级 JSON 工具协议", detail);
                return new AgentReply(null, List.of(), true);
            }
            if ((status >= 500 || status == 429 || status == 408) && attempt < maxAttempts) {
                log.warn("Agent 接口返回 HTTP {}（第 {}/{} 次），退避重试中", status, attempt, maxAttempts);
                retriesDone++;
                emitRetry(onEvent, "HTTP " + status, retriesDone, maxAttempts - 1);
                sleepBeforeRetry(retriesDone, retriesDone + 1, status == 429);
                attempt++;
                continue;
            }
            throw new ApiException(502, "中转站返回 HTTP " + status
                + (retriesDone > 0 ? "（已重试 " + retriesDone + " 次仍失败）" : "")
                + "\n请求地址：" + request.url() + "\n模型：" + config.model()
                + "\n中转返回原文：" + redact(response.body(), config) + httpHint(status));
        }
    }

    /** 解析 Responses function_call：SSE 的 output_item.done / response.completed 与非流式 output 数组。 */
    static List<ToolCall> parseToolCalls(String body, ObjectMapper json) {
        Map<String, ToolCall> calls = new LinkedHashMap<>();
        Map<String, String> namesByItem = new LinkedHashMap<>();
        Map<String, StringBuilder> argsByItem = new LinkedHashMap<>();
        for (JsonNode node : responseNodes(body, json)) {
            collectToolCall(node.path("item"), calls);
            collectToolCall(node, calls);
            for (JsonNode item : node.path("response").path("output")) collectToolCall(item, calls);
            for (JsonNode item : node.path("output")) collectToolCall(item, calls);
            // 流式 function_call：added 带 name，arguments.delta 逐段拼接，done 带完整 arguments。
            JsonNode item = node.path("item");
            if ("function_call".equals(item.path("type").asText()) && !item.path("name").asText("").isBlank())
                namesByItem.put(item.path("id").asText(item.path("call_id").asText("")), item.path("name").asText());
            String type = node.path("type").asText("");
            if ("response.function_call_arguments.delta".equals(type))
                argsByItem.computeIfAbsent(node.path("item_id").asText(""), k -> new StringBuilder())
                    .append(node.path("delta").asText(""));
            if ("response.function_call_arguments.done".equals(type)) {
                String id = node.path("item_id").asText("");
                String name = namesByItem.getOrDefault(id, node.path("name").asText(""));
                if (!name.isBlank())
                    calls.put(id.isBlank() ? name : id,
                        new ToolCall(name, node.path("arguments").asText("{}")));
            }
        }
        argsByItem.forEach((id, args) -> {
            String name = namesByItem.get(id);
            if (name != null && (calls.get(id) == null || "{}".equals(calls.get(id).arguments())))
                calls.put(id, new ToolCall(name, args.isEmpty() ? "{}" : args.toString()));
        });
        return List.copyOf(calls.values());
    }

    private static void collectToolCall(JsonNode item, Map<String, ToolCall> calls) {
        if (item == null || !"function_call".equals(item.path("type").asText())) return;
        String name = item.path("name").asText("");
        if (name.isBlank()) return;
        String key = item.path("call_id").asText(item.path("id").asText(name));
        String args = item.path("arguments").asText("");
        // added 事件 arguments 为空占位，不覆盖后续 delta 聚合结果
        if (!args.isBlank() || !calls.containsKey(key))
            calls.put(key, new ToolCall(name, args.isBlank() ? "{}" : args));
    }

    /** 解析 web_search_call（流式 output_item 与非流式 output 数组）：搜索关键词 / 打开页面 URL，去重保序。 */
    static List<WebEvent> parseWebEvents(String body, ObjectMapper json) {
        Map<String, WebEvent> events = new LinkedHashMap<>();
        for (JsonNode node : responseNodes(body, json)) {
            collectWebEvent(node.path("item"), events);
            collectWebEvent(node, events);
            for (JsonNode item : node.path("response").path("output")) collectWebEvent(item, events);
            for (JsonNode item : node.path("output")) collectWebEvent(item, events);
        }
        return List.copyOf(events.values());
    }

    private static void collectWebEvent(JsonNode item, Map<String, WebEvent> events) {
        if (item == null || !"web_search_call".equals(item.path("type").asText())) return;
        JsonNode action = item.path("action");
        String type = action.path("type").asText("");
        if ("search".equals(type)) {
            List<String> queries = new ArrayList<>();
            if (action.path("queries").isArray())
                for (JsonNode q : action.path("queries")) if (!q.asText("").isBlank()) queries.add(q.asText().trim());
            if (queries.isEmpty() && !action.path("query").asText("").isBlank())
                queries.add(action.path("query").asText().trim());
            for (String query : queries)
                events.putIfAbsent("search|" + query, new WebEvent("search", query));
        } else if ("open_page".equals(type) || "find_in_page".equals(type)) {
            String url = action.path("url").asText("").trim();
            if (!url.isBlank()) events.putIfAbsent("open_page|" + url, new WebEvent("open_page", url));
        }
    }

    /** 提取 message annotations 的 url_citation 来源（流式与非流式），按 URL 去重。 */
    static List<Citation> parseCitations(String body, ObjectMapper json) {
        Map<String, Citation> citations = new LinkedHashMap<>();
        for (JsonNode node : responseNodes(body, json)) {
            collectCitations(node.path("item"), citations);
            collectCitations(node, citations);
            for (JsonNode item : node.path("response").path("output")) collectCitations(item, citations);
            for (JsonNode item : node.path("output")) collectCitations(item, citations);
        }
        return List.copyOf(citations.values());
    }

    private static void collectCitations(JsonNode item, Map<String, Citation> citations) {
        if (item == null) return;
        for (JsonNode part : item.path("content"))
            for (JsonNode ann : part.path("annotations")) {
                if (!"url_citation".equals(ann.path("type").asText())) continue;
                String url = ann.path("url").asText("").trim();
                if (!url.isBlank())
                    citations.putIfAbsent(url, new Citation(ann.path("title").asText("").trim(), url));
            }
    }

    /** 是否 SSE：先看 Content-Type，再看内容头（event:/data:/注释行），不靠 stream 参数猜。 */
    static boolean isSse(String body, Map<String, String> headers) {
        if (headers != null) for (Map.Entry<String, String> e : headers.entrySet())
            if (e.getKey() != null && e.getKey().equalsIgnoreCase("content-type")
                    && e.getValue() != null && e.getValue().toLowerCase().contains("text/event-stream"))
                return true;
        if (body == null || body.isBlank()) return false;
        String t = body.stripLeading();
        if (t.startsWith("event:") || t.startsWith("data:") || t.startsWith(":")
                || t.startsWith("id:") || t.startsWith("retry:")) return true;
        return body.contains("\nevent:") && body.contains("\ndata:");
    }

    static boolean isSse(String body) { return isSse(body, null); }

    /**
     * SSE 未完成判定：只有 response.created/in_progress 等开头事件，
     * 没有 completed/done/[DONE] 收尾事件——流被中转截断，聚合必然为空。
     */
    static boolean isIncompleteSse(String body, Map<String, String> headers) {
        if (!isSse(body, headers) || body == null) return false;
        String b = body.toLowerCase();
        boolean started = b.contains("response.created") || b.contains("in_progress")
            || b.contains("response.queued") || b.contains("message_start");
        boolean finished = b.contains("response.completed") || b.contains("output_text.done")
            || b.contains("function_call_arguments.done") || b.contains("message_stop")
            || b.contains("[done]") || b.contains("\"finish_reason\"");
        return started && !finished;
    }

    /** SSE data 载荷拆分：逐 data 行（中转常无空行分隔事件），[DONE] 跳过。 */
    static List<String> ssePayloads(String body) {
        List<String> payloads = new ArrayList<>();
        if (body == null) return payloads;
        for (String line : body.split("\\R", -1)) {
            if (!line.startsWith("data:")) continue;
            String data = line.substring(5);
            if (data.startsWith(" ")) data = data.substring(1);
            if (!data.isBlank() && !"[DONE]".equals(data.trim())) payloads.add(data);
        }
        return payloads;
    }

    /** 响应节点拆分：SSE 逐 data 解析（绝不整包当 JSON），单行解析失败才按多行 data 拼接重试。 */
    private static List<JsonNode> responseNodes(String body, ObjectMapper json) {
        return responseNodes(body, json, null);
    }

    private static List<JsonNode> responseNodes(String body, ObjectMapper json, Map<String, String> headers) {
        List<JsonNode> nodes = new ArrayList<>();
        if (body == null || body.isBlank()) return nodes;
        if (isSse(body, headers)) {
            String buffer = null;
            for (String data : ssePayloads(body)) {
                String candidate = buffer == null ? data : buffer + "\n" + data;
                try { nodes.add(json.readTree(candidate)); buffer = null; }
                catch (Exception ignored) { buffer = candidate; }
            }
        } else {
            try { nodes.add(json.readTree(body)); } catch (Exception ignored) {}
        }
        return nodes;
    }

    // ---- 请求构造（静态可测） ----

    static String endpoint(String baseUrl, String format) {
        String base = AiModelSettingsService.normalizeBase(baseUrl);
        return base + (AiModelSettingsService.FORMAT_ANTHROPIC.equals(format) ? "/v1/messages"
            : AiModelSettingsService.FORMAT_RESPONSES.equals(format) ? "/v1/responses"
            : "/v1/chat/completions");
    }

    static Request buildRequest(Config config, List<Message> messages, Options options, int maxTokens, ObjectMapper json) {
        return buildRequest(config, messages, options, maxTokens, json, null);
    }

    static Request buildRequest(Config config, List<Message> messages, Options options, int maxTokens, ObjectMapper json, ArrayNode tools) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("User-Agent", config.effectiveUserAgent());
        // Clark 本地代理实测中转站放行头全对齐：流式 Accept + responses beta（Anthropic 同样流式接收）。
        headers.put("Accept", "text/event-stream");
        if (!AiModelSettingsService.FORMAT_ANTHROPIC.equals(config.format()))
            headers.put("OpenAI-Beta", "responses=v1");
        ObjectNode body = json.createObjectNode();
        body.put("model", config.model());
        if (options.temperature() && config.temperature() != null) body.put("temperature", config.temperature());
        body.put("stream", options.stream()); // 中转站可能只放行流式，流式接收后聚合完整文本；不支持时 400 降级关掉
        if (AiModelSettingsService.FORMAT_ANTHROPIC.equals(config.format())) {
            // 双带兼容中转站：官方认 x-api-key，不少中转只认 Bearer。
            headers.put("x-api-key", config.apiKey());
            headers.put("Authorization", "Bearer " + config.apiKey());
            headers.put("anthropic-version", "2023-06-01");
            if (options.maxTokens()) body.put("max_tokens", maxTokens);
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
        } else if (AiModelSettingsService.FORMAT_RESPONSES.equals(config.format())) {
            headers.put("Authorization", "Bearer " + config.apiKey());
            ArrayNode arr = body.putArray("input");
            for (Message m : messages) {
                if (m == null || m.content() == null) continue;
                String role = switch (m.role() == null ? "user" : m.role()) {
                    case "system", "assistant" -> m.role();
                    default -> "user";
                };
                arr.addObject().put("role", role).put("content", m.content());
            }
            if ((tools != null && !tools.isEmpty()) || options.webSearch()) {
                ArrayNode allTools = json.createArrayNode();
                if (tools != null) tools.forEach(allTools::add);
                // AI 自带联网：与 function calling 并存，模型自主决定搜索/打开页面。
                if (options.webSearch()) allTools.addObject().put("type", "web_search");
                body.set("tools", allTools);
                if (options.toolChoice()) body.put("tool_choice", "auto");
            }
            // web_search 与 JSON mode 不共存：带联网绝不传 text.format（中转 400 实测）。
            if (options.responseFormat() && !options.webSearch())
                body.putObject("text").putObject("format").put("type", "json_object");
            if (options.maxTokens() && maxTokens < MAX_TOKENS) body.put("max_output_tokens", maxTokens);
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
            if (options.responseFormat()) body.putObject("response_format").put("type", "json_object");
            if (options.maxTokens() && maxTokens < MAX_TOKENS) body.put("max_tokens", maxTokens);
        }
        try {
            return new Request(endpoint(config.baseUrl(), config.format()), headers,
                json.writeValueAsString(body), config.timeoutSeconds());
        } catch (Exception error) {
            log.error("AI 模型请求构造失败", error);
            throw new ApiException(500, "AI 模型请求构造失败\n异常原文：" + exceptionChain(error));
        }
    }

    // ---- 响应解析（静态可测） ----

    static String parseResponse(String format, String body, ObjectMapper json) {
        return parseResponse(format, body, json, null);
    }

    static String parseResponse(String format, String body, ObjectMapper json, Map<String, String> headers) {
        if (body == null || body.isBlank()) return null;
        // SSE 统一聚合：增量 delta 拼接优先；无增量时取 done/completed 的完整文本。
        // 只有过程事件（web_search/function_call）时返回 null 交调用方重试，绝不整包当 JSON 解析。
        if (isSse(body, headers)) {
            StringBuilder delta = new StringBuilder();
            String finalText = null;
            for (JsonNode node : responseNodes(body, json, headers)) {
                String type = node.path("type").asText("");
                if ("response.output_text.delta".equals(type)) delta.append(node.path("delta").asText(""));
                else if ("content_block_delta".equals(type)) delta.append(node.path("delta").path("text").asText(""));
                else {
                    delta.append(node.path("choices").path(0).path("delta").path("content").asText(""));
                    delta.append(node.path("choices").path(0).path("message").path("content").asText(""));
                    if (node.path("delta").isObject()) delta.append(node.path("delta").path("text").asText(""));
                }
                if ("response.output_text.done".equals(type) && node.path("text").isTextual())
                    finalText = node.path("text").asText();
                String fromNode = textFromNode(format, node);
                if (fromNode != null && !fromNode.isBlank()) finalText = fromNode;
                String fromItem = textFromNode(format, node.path("item"));
                if (fromItem != null && !fromItem.isBlank()) finalText = fromItem;
                String fromResponse = textFromNode(format, node.path("response"));
                if (fromResponse != null && !fromResponse.isBlank()) finalText = fromResponse;
            }
            if (!delta.isEmpty()) return delta.toString();
            return finalText;
        }
        JsonNode root;
        try { root = json.readTree(body); }
        catch (Exception error) {
            throw new ApiException(502, "AI 模型返回内容无法解析\n异常原文："
                + exceptionChain(error) + "\n中转返回原文：" + body);
        }
        return textFromNode(format, root);
    }

    /** 从完整响应节点提取文本：Anthropic content[]、Responses output_text/output[]、OpenAI choices。 */
    private static String textFromNode(String format, JsonNode root) {
        if (root == null || root.isMissingNode() || !root.isObject()) return null;
        if (AiModelSettingsService.FORMAT_ANTHROPIC.equals(format)) {
            JsonNode content = root.path("content");
            if (content.isArray()) {
                StringBuilder text = new StringBuilder();
                for (JsonNode part : content)
                    if ("text".equals(part.path("type").asText()) || part.has("text"))
                        text.append(part.path("text").asText(""));
                return text.isEmpty() ? null : text.toString();
            }
            return null;
        }
        if (root.path("output_text").isTextual() && !root.path("output_text").asText().isBlank())
            return root.path("output_text").asText();
        JsonNode output = root.path("output");
        if (output.isArray()) {
            StringBuilder text = new StringBuilder();
            for (JsonNode item : output)
                for (JsonNode part : item.path("content"))
                    if (part.path("text").isTextual()) text.append(part.path("text").asText());
            if (!text.isEmpty()) return text.toString();
        }
        // message item 本身（output_item.done 的 item）
        if ("message".equals(root.path("type").asText()) && root.path("content").isArray()) {
            StringBuilder text = new StringBuilder();
            for (JsonNode part : root.path("content"))
                if (part.path("text").isTextual()) text.append(part.path("text").asText());
            if (!text.isEmpty()) return text.toString();
        }
        JsonNode message = root.path("choices").path(0).path("message");
        JsonNode content = message.path("content");
        if (content.isTextual() && !content.asText().isBlank()) return content.asText();
        String reasoning = message.path("reasoning_content").asText("");
        if (!reasoning.isBlank()) return reasoning;
        if (root.path("output_text").isTextual()) return root.path("output_text").asText();
        if (content.isArray()) {
            StringBuilder text = new StringBuilder();
            for (JsonNode part : content) text.append(part.path("text").asText(""));
            return text.isEmpty() ? null : text.toString();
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
        if (isSse(body)) {
            for (JsonNode node : responseNodes(body, json)) {
                String message = node.path("error").path("message").asText("");
                if (message.isBlank()) message = node.path("response").path("error").path("message").asText("");
                if (message.isBlank() && "error".equals(node.path("type").asText()))
                    message = node.path("message").asText("");
                if (!message.isBlank()) return message;
            }
            return body;
        }
        try {
            JsonNode root = json.readTree(body);
            String message = root.path("error").path("message").asText("");
            if (message.isBlank()) message = root.path("message").asText("");
            return message.isBlank() ? body : message;
        } catch (Exception ignored) {
            return body;
        }
    }

    private static String describe(Exception error) {
        return error == null ? "未知错误" : exceptionChain(error);
    }

    static String abbreviate(String value, int max) {
        if (value == null) return "";
        String text = value.replaceAll("\\s+", " ").trim();
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    /** 重试事件推给前端过程行：中转不稳定时用户能看到状态码与第几次/共几次，而不是干等。 */
    static void emitRetry(Consumer<WebEvent> onEvent, String reason, int retryNo, int totalRetries) {
        if (onEvent == null) return;
        // 空内容改非流式等额外重试不占配置预算，总数至少等于当前次数，绝不显示第 3/2 次。
        int total = Math.max(totalRetries, retryNo);
        double waitSeconds = retryWaitSeconds(reason, retryNo);
        onEvent.accept(new WebEvent("retry", "中转返回 " + reason + "，第 " + retryNo + "/" + total
            + " 次重试中…（约 " + String.format(java.util.Locale.ROOT, "%.1f", waitSeconds) + " 秒后重试）"));
    }

    /** 退避秒数：429 限流加长（2/4/6…秒），其余 1.2 秒递增；提示文案与实际等待一致。 */
    static double retryWaitSeconds(String reason, int retryNo) {
        return (reason != null && reason.contains("429") ? 2.0 : 1.2) * Math.max(1, retryNo);
    }

    static void emitRetryRecovered(Consumer<WebEvent> onEvent, int retries) {
        if (onEvent != null && retries > 0)
            onEvent.accept(new WebEvent("retry_recovered", "中转已恢复（重试 " + retries + " 次后成功）"));
    }

    private static void sleepBeforeRetry(int attempt, int maxAttempts) {
        sleepBeforeRetry(attempt, maxAttempts, false);
    }

    private static void sleepBeforeRetry(int attempt, int maxAttempts, boolean rateLimited) {
        if (attempt >= maxAttempts) return;
        try { Thread.sleep((rateLimited ? 2000L : 1200L) * attempt); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    /** TLS 降级档位：部分中转站/CDN 拒绝 Java 默认 TLS 指纹（handshake_failure），逐档收窄参数重试。 */
    enum TlsProfile {
        DEFAULT("TLS1.3+1.2", new String[] {"TLSv1.3", "TLSv1.2"}, new String[] {"h2", "http/1.1"}, Version.HTTP_2, null),
        TLS12("仅TLS1.2", new String[] {"TLSv1.2"}, new String[] {"h2", "http/1.1"}, Version.HTTP_2, null),
        TLS12_HTTP11("TLS1.2+HTTP/1.1", new String[] {"TLSv1.2"}, new String[] {"http/1.1"}, Version.HTTP_1_1, null),
        TLS12_CIPHERS("TLS1.2+HTTP/1.1+常见cipher顺序", new String[] {"TLSv1.2"}, new String[] {"http/1.1"},
            Version.HTTP_1_1, new String[] {
                "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256", "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
                "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384", "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
                "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256", "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256",
                "TLS_DHE_RSA_WITH_AES_128_GCM_SHA256", "TLS_DHE_RSA_WITH_AES_256_GCM_SHA384"});

        final String label;
        final String[] protocols;
        final String[] alpn;
        final Version httpVersion;
        final String[] cipherSuites;
        TlsProfile(String label, String[] protocols, String[] alpn, Version httpVersion, String[] cipherSuites) {
            this.label = label; this.protocols = protocols; this.alpn = alpn;
            this.httpVersion = httpVersion; this.cipherSuites = cipherSuites;
        }
    }

    /** 全部 TLS 档位握手失败：message 列明试过的档位，供 classify 展示。 */
    static final class TlsHandshakeFailure extends SSLHandshakeException {
        TlsHandshakeFailure(String message) { super(message); }
    }

    interface ProfileSender { Response send(TlsProfile profile) throws Exception; }
    interface BudgetSender { Response send(TlsProfile profile, long budgetMs) throws Exception; }

    /**
     * 握手失败自动降级：从该域名记住的成功档开始，失败依次试其余档位；
     * 非握手异常立即抛出不降级；成功记住档位后续复用；全失败抛列明档位的异常。
     */
    static Response sendWithTlsFallback(String hostKey, ProfileSender sender,
                                        Map<String, Integer> remembered) throws Exception {
        return sendWithTlsFallback(hostKey, (profile, budgetMs) -> sender.send(profile),
            remembered, 0);
    }

    /**
     * 握手失败自动降级：从记住的成功档开始依次试其余档位；非握手异常立即抛出。
     * budgetMs>0（拉模型/测试连接）时为全部档位共享的总预算：每档只分到剩余预算的均分，
     * 某档超时也降级下一档，总耗时不超预算，避免四档×单档超时叠加卡死前端。
     */
    static Response sendWithTlsFallback(String hostKey, BudgetSender sender,
                                        Map<String, Integer> remembered, long budgetMs) throws Exception {
        TlsProfile[] profiles = TlsProfile.values();
        List<Integer> order = new ArrayList<>();
        int start = remembered.getOrDefault(hostKey, 0);
        if (start < 0 || start >= profiles.length) start = 0;
        order.add(start);
        for (int i = 0; i < profiles.length; i++) if (i != start) order.add(i);
        List<String> tried = new ArrayList<>();
        SSLHandshakeException lastHandshake = null;
        java.net.http.HttpTimeoutException lastTimeout = null;
        long deadline = budgetMs > 0 ? System.nanoTime() + budgetMs * 1_000_000L : 0;
        for (int pos = 0; pos < order.size(); pos++) {
            int index = order.get(pos);
            TlsProfile profile = profiles[index];
            long sliceMs = 0;
            if (budgetMs > 0) {
                long remainingMs = (deadline - System.nanoTime()) / 1_000_000L;
                if (remainingMs <= 200) break;
                sliceMs = Math.max(500, remainingMs / (order.size() - pos));
            }
            tried.add(profile.label);
            long began = System.currentTimeMillis();
            try {
                Response response = sender.send(profile, sliceMs);
                log.info("AI 中转站 {} TLS 档位 {} 成功，耗时 {}ms", hostKey, profile.label,
                    System.currentTimeMillis() - began);
                if (remembered.put(hostKey, index) == null || index != start)
                    log.info("AI 中转站 {} 记住 TLS 档位：{}", hostKey, profile.label);
                return response;
            } catch (SSLHandshakeException error) {
                lastHandshake = error;
                log.warn("AI 中转站 {} TLS 档位 {} 握手失败（{}ms），降级重试：{}",
                    hostKey, profile.label, System.currentTimeMillis() - began,
                    abbreviate(String.valueOf(error.getMessage()), 80));
            } catch (java.net.http.HttpTimeoutException error) {
                if (budgetMs <= 0) throw error;
                lastTimeout = error;
                log.warn("AI 中转站 {} TLS 档位 {} 超时（{}ms），降级重试",
                    hostKey, profile.label, System.currentTimeMillis() - began);
            }
        }
        if (lastHandshake == null && lastTimeout != null)
            throw new java.net.http.HttpTimeoutException(
                "总超时 " + (budgetMs / 1000) + " 秒内未连通，已依次尝试 TLS 档位："
                    + String.join(" → ", tried));
        TlsHandshakeFailure failure = new TlsHandshakeFailure(
            (lastHandshake == null ? "handshake_failure" : lastHandshake.getMessage())
                + "；已依次尝试 TLS 档位：" + String.join(" → ", tried));
        if (lastHandshake != null) failure.initCause(lastHandshake);
        throw failure;
    }

    static final class HttpTransport implements Transport {
        /** 按域名记住握手成功的 TLS 档位，后续请求直接用该档。 */
        private static final Map<String, Integer> REMEMBERED = new ConcurrentHashMap<>();
        /** HttpClient 按域名+档位复用（JDK17 无 close，每请求新建会堆积线程/连接池）。 */
        private static final Map<String, HttpClient> CLIENTS = new ConcurrentHashMap<>();

        @Override public Response send(Request request) throws Exception {
            URI uri = URI.create(request.url());
            long budgetMs = request.probe() ? request.timeoutSeconds() * 1000L : 0;
            long began = System.currentTimeMillis();
            // 首选 Hutool（HttpURLConnection 栈，Clark 本地代理同款请求方式实测可通中转站）；
            // 探活只占总预算一半，握手失败/超时再用剩余预算走 HttpClient TLS 降级兜底。
            long hutoolTimeoutMs = request.probe() ? Math.max(1000, budgetMs / 2)
                : request.timeoutSeconds() * 1000L;
            try {
                Response response = sendHutool(request, hutoolTimeoutMs);
                log.info("AI 中转站 {} Hutool 请求成功 HTTP {}，耗时 {}ms", uri.getHost(),
                    response.status(), System.currentTimeMillis() - began);
                return response;
            } catch (SSLHandshakeException | java.net.http.HttpTimeoutException error) {
                if (!"https".equalsIgnoreCase(uri.getScheme())) throw error;
                if (!request.probe() && error instanceof java.net.http.HttpTimeoutException) throw error;
                long remainingMs = request.probe()
                    ? budgetMs - (System.currentTimeMillis() - began) : 0;
                if (request.probe() && remainingMs <= 500) throw error;
                log.warn("AI 中转站 {} Hutool 请求失败（{}），改走 TLS 降级兜底",
                    uri.getHost(), abbreviate(String.valueOf(error.getMessage()), 80));
                String hostKey = uri.getHost() == null ? request.url()
                    : uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
                return sendWithTlsFallback(hostKey,
                    (profile, sliceMs) -> sendOnce(request, uri, profile, sliceMs),
                    REMEMBERED, remainingMs);
            }
        }

        /** Hutool 简单 HTTP 请求（示例同款）：头原样发送，超时为连接+读取上限。 */
        private Response sendHutool(Request request, long timeoutMs) throws Exception {
            int timeout = (int) Math.max(500, Math.min(timeoutMs, Integer.MAX_VALUE));
            cn.hutool.http.HttpRequest http = cn.hutool.http.HttpRequest.of(request.url())
                .method("GET".equalsIgnoreCase(request.method())
                    ? cn.hutool.http.Method.GET : cn.hutool.http.Method.POST)
                .headerMap(request.headers(), true)
                .setConnectionTimeout(Math.min(timeout, 10_000))
                .setReadTimeout(timeout);
            if (!"GET".equalsIgnoreCase(request.method()))
                http.body(request.body() == null ? "" : request.body());
            // 可取消传输：工作线程发请求读响应，主线程轮询中断信号；
            // 页面关闭/闲置断开时中断主线程，这里关闭响应断开中转连接，不再一直占用。
            java.util.concurrent.atomic.AtomicReference<cn.hutool.http.HttpResponse> live =
                new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.atomic.AtomicReference<Response> result =
                new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.atomic.AtomicReference<Exception> failure =
                new java.util.concurrent.atomic.AtomicReference<>();
            Thread worker = new Thread(() -> {
                try (cn.hutool.http.HttpResponse response = http.executeAsync()) {
                    live.set(response);
                    Map<String, String> responseHeaders = new LinkedHashMap<>();
                    response.headers().forEach((name, values) ->
                        responseHeaders.put(name, String.join(", ", values)));
                    result.set(new Response(response.getStatus(), response.body(), responseHeaders));
                } catch (Exception error) {
                    failure.set(error);
                }
            }, "ai-relay-http");
            worker.setDaemon(true);
            worker.start();
            try {
                while (worker.isAlive()) {
                    worker.join(100);
                    if (Thread.currentThread().isInterrupted()) {
                        cn.hutool.http.HttpResponse response = live.get();
                        if (response != null) try { response.close(); } catch (Exception ignored) {}
                        worker.interrupt();
                        log.info("AI 中转请求已取消，连接已断开释放：{}", request.url());
                        throw new InterruptedException("AI 请求已取消");
                    }
                }
            } catch (InterruptedException cancelled) {
                cn.hutool.http.HttpResponse response = live.get();
                if (response != null) try { response.close(); } catch (Exception ignored) {}
                worker.interrupt();
                throw cancelled;
            }
            if (failure.get() != null) {
                Exception error = failure.get();
                // 解包 Hutool 异常：握手/超时/连接异常原样抛出，供降级与分类。
                for (Throwable t = error; t != null; t = t.getCause()) {
                    if (t instanceof SSLHandshakeException handshake) throw handshake;
                    if (t instanceof java.net.SocketTimeoutException)
                        throw new java.net.http.HttpTimeoutException(
                            "Hutool 请求超时：" + String.valueOf(t.getMessage()));
                    if (t instanceof java.net.ConnectException connect) throw connect;
                    if (t instanceof java.net.UnknownHostException unknown) throw unknown;
                }
                throw error;
            }
            return result.get();
        }

        private HttpClient client(URI uri, TlsProfile profile, boolean probe) throws Exception {
            String key = (uri.getHost() == null ? "" : uri.getHost()) + "|"
                + (profile == null ? "http" : profile.name()) + "|" + (probe ? "probe" : "chat");
            HttpClient cached = CLIENTS.get(key);
            if (cached != null) return cached;
            HttpClient.Builder clientBuilder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(probe ? 5 : 10))
                .proxy(ProxySelector.getDefault())
                .followRedirects(HttpClient.Redirect.NORMAL);
            if (profile != null) {
                // 每档独立 SSLContext/SSLParameters；默认信任管理器做证书校验，不关闭校验。
                SSLContext context = SSLContext.getInstance("TLS");
                context.init(null, null, null);
                SSLParameters ssl = new SSLParameters();
                ssl.setProtocols(profile.protocols);
                ssl.setEndpointIdentificationAlgorithm("HTTPS");
                if (uri.getHost() != null && !uri.getHost().matches("[0-9.]+"))
                    ssl.setServerNames(java.util.List.of(new SNIHostName(uri.getHost())));
                ssl.setApplicationProtocols(profile.alpn);
                if (profile.cipherSuites != null) {
                    java.util.Set<String> supported =
                        java.util.Set.of(context.getSupportedSSLParameters().getCipherSuites());
                    String[] usable = java.util.Arrays.stream(profile.cipherSuites)
                        .filter(supported::contains).toArray(String[]::new);
                    if (usable.length > 0) ssl.setCipherSuites(usable);
                }
                clientBuilder.sslContext(context).sslParameters(ssl);
            }
            HttpClient built = clientBuilder.build();
            if (CLIENTS.size() > 32) CLIENTS.clear();
            CLIENTS.putIfAbsent(key, built);
            return CLIENTS.get(key);
        }

        private Response sendOnce(Request request, URI uri, TlsProfile profile, long sliceMs) throws Exception {
            HttpClient client = client(uri, profile, request.probe());
            long timeoutMs = sliceMs > 0 ? sliceMs : request.timeoutSeconds() * 1000L;
            var builder = HttpRequest.newBuilder(uri)
                .version(profile == null ? Version.HTTP_2 : profile.httpVersion)
                .timeout(Duration.ofMillis(Math.max(500, timeoutMs)));
            request.headers().forEach(builder::header);
            if ("GET".equalsIgnoreCase(request.method())) builder.GET();
            else builder.POST(HttpRequest.BodyPublishers.ofString(
                request.body() == null ? "" : request.body(), StandardCharsets.UTF_8));
            HttpResponse<String> response = client.send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            Map<String, String> responseHeaders = new LinkedHashMap<>();
            response.headers().map().forEach((name, values) ->
                responseHeaders.put(name, String.join(", ", values)));
            return new Response(response.statusCode(), response.body(), responseHeaders);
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
