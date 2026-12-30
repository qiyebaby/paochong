package com.running.studio.ai;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import com.running.studio.security.CredentialCipher;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 大模型配置：存 sys_setting（key=ai.model），Key 用 CredentialCipher 加密存储（purpose=AI_MODEL）、
 * 接口只回「已配置/未配置」不回显。支持 OpenAI 兼容、OpenAI Responses 与 Anthropic 三种接口形式，
 * baseUrl 容忍填到站点根、/v1 或完整接口路径（中转站常见填法），内部统一归一化为站点根。
 */
@Service
public class AiModelSettingsService {
    public static final String FORMAT_OPENAI = "OPENAI";
    public static final String FORMAT_ANTHROPIC = "ANTHROPIC";
    public static final String FORMAT_RESPONSES = "RESPONSES";
    public static final Set<String> FORMATS = Set.of(FORMAT_OPENAI, FORMAT_RESPONSES, FORMAT_ANTHROPIC);
    public static final String DEFAULT_OPENAI_BASE = "https://api.openai.com";
    public static final String DEFAULT_ANTHROPIC_BASE = "https://api.anthropic.com";
    public static final int DEFAULT_TIMEOUT_SECONDS = 900;
    public static final int DEFAULT_MAX_RETRIES = 2;
    /** 温度默认留空不传：部分模型（如 gpt-6.1-sol）不支持 temperature 参数，传了直接 400。 */
    public static final Double DEFAULT_TEMPERATURE = null;
    /** 中转站常按 UA 放行（Clark 本地代理实测可用值），默认带此 UA，可在系统配置改。 */
    public static final String DEFAULT_USER_AGENT =
        "codex-tui/0.140.0 (Linux Mint 22.3.0; x86_64) gnome-terminal (codex-tui; 0.140.0)";
    private static final String SETTING = "ai.model";
    private static final String UNSUPPORTED_SETTING = "ai.model.unsupported";
    private static final String PURPOSE = "AI_MODEL";

    record Saved(String format, String baseUrl, String keyCiphertext, String model,
                 int timeoutSeconds, int maxRetries, Double temperature, String userAgent,
                 long revision, Instant updatedAt) {}
    /** 管理端视图：不含 Key 本体，只告诉是否已配置。 */
    public record View(String format, String baseUrl, boolean configured, String model,
                       int timeoutSeconds, int maxRetries, Double temperature, String userAgent,
                       long revision, Instant updatedAt) {}
    /** 后端内部使用（含解密后的 Key），绝不经接口返回、绝不进日志。 */
    public record Config(String format, String baseUrl, String apiKey, String model,
                         int timeoutSeconds, int maxRetries, Double temperature, String userAgent) {
        public Config(String format, String baseUrl, String apiKey, String model,
                      int timeoutSeconds, int maxRetries, Double temperature) {
            this(format, baseUrl, apiKey, model, timeoutSeconds, maxRetries, temperature, DEFAULT_USER_AGENT);
        }
        /** 实际发送的 UA：配置为空时用默认中转站放行值。 */
        public String effectiveUserAgent() {
            return userAgent == null || userAgent.isBlank() ? DEFAULT_USER_AGENT : userAgent.trim();
        }
        public boolean configured() {
            return baseUrl != null && !baseUrl.isBlank()
                && apiKey != null && !apiKey.isBlank() && model != null && !model.isBlank();
        }
        /** 未配置原因（不含 Key 本体），已配置返回 null。 */
        public String missingReason() {
            if (baseUrl == null || baseUrl.isBlank()) return "尚未填写接口地址";
            if (apiKey == null || apiKey.isBlank()) return "尚未填写 API Key";
            if (model == null || model.isBlank()) return "尚未填写模型名称";
            return null;
        }
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final CredentialCipher cipher;

    public AiModelSettingsService(JdbcTemplate jdbc, ObjectMapper json, CredentialCipher cipher) {
        this.jdbc = jdbc;
        this.json = json;
        this.cipher = cipher;
    }

    private Saved read() {
        var values = jdbc.query("SELECT setting_value FROM sys_setting WHERE setting_key=?",
            (row, index) -> row.getString(1), SETTING);
        if (values.isEmpty() || values.get(0) == null)
            return new Saved(FORMAT_RESPONSES, DEFAULT_OPENAI_BASE, "", "",
                DEFAULT_TIMEOUT_SECONDS, DEFAULT_MAX_RETRIES, DEFAULT_TEMPERATURE, DEFAULT_USER_AGENT, 0, null);
        try {
            Saved saved = json.readValue(values.get(0), Saved.class);
            String format = FORMATS.contains(saved.format()) ? saved.format() : FORMAT_RESPONSES;
            // 存量迁移：anyrouter 的模型只走 Responses（chat/completions 返回 503 无渠道，云端实测），自动切形式。
            if (FORMAT_OPENAI.equals(format) && saved.baseUrl() != null
                    && saved.baseUrl().toLowerCase().contains("anyrouter.top"))
                format = FORMAT_RESPONSES;
            return new Saved(format,
                blank(saved.baseUrl()) ? defaultBase(format) : normalizeBase(saved.baseUrl()),
                saved.keyCiphertext() == null ? "" : saved.keyCiphertext(),
                saved.model() == null ? "" : saved.model(),
                migrateTimeout(saved.timeoutSeconds()),
                clamp(saved.maxRetries(), 0, 10, DEFAULT_MAX_RETRIES),
                clampTemperature(saved.temperature()),
                blank(saved.userAgent()) ? DEFAULT_USER_AGENT : saved.userAgent().trim(),
                saved.revision(), saved.updatedAt());
        } catch (ApiException error) {
            throw error;
        } catch (Exception error) {
            throw new ApiException(503, "AI 模型配置读取失败，请联系管理员");
        }
    }

    /** 存量旧默认（<=180 秒）自动升到 900：中转联网检索常超 150 秒，旧值会中途断。 */
    static int migrateTimeout(int saved) {
        int clamped = clamp(saved, 5, 900, DEFAULT_TIMEOUT_SECONDS);
        return clamped <= 180 ? DEFAULT_TIMEOUT_SECONDS : clamped;
    }

    public View view() {
        Saved saved = read();
        return new View(saved.format(), saved.baseUrl(), !blank(saved.keyCiphertext()), saved.model(),
            saved.timeoutSeconds(), saved.maxRetries(), saved.temperature(), saved.userAgent(),
            saved.revision(), saved.updatedAt());
    }

    public Config config() {
        Saved saved = read();
        String key = blank(saved.keyCiphertext()) ? ""
            : cipher.decrypt(saved.keyCiphertext(), 1L, 1L, PURPOSE);
        return new Config(saved.format(), saved.baseUrl(), key, saved.model(),
            saved.timeoutSeconds(), saved.maxRetries(), saved.temperature(), saved.userAgent());
    }

    /** apiKey 留空保留已配置的 Key；clearKey=true 时清除。revision 乐观锁防并发覆盖。 */
    @Transactional
    public View update(Long actor, String format, String baseUrl, String apiKey, boolean clearKey,
                       String model, Integer timeoutSeconds, Integer maxRetries, Double temperature,
                       String userAgent, long revision) {
        Saved prior = read();
        if (prior.revision() != revision)
            throw new ApiException(409, "AI 模型配置已被更新，请重新加载后保存");
        String formatValue = format == null ? "" : format.trim().toUpperCase();
        if (!FORMATS.contains(formatValue))
            throw new ApiException(400, "接口形式只能选 OPENAI（OpenAI 兼容）、RESPONSES（OpenAI Responses）或 ANTHROPIC");
        String url = cleanBaseUrl(baseUrl, formatValue);
        String modelName = model == null ? "" : model.trim();
        if (modelName.length() > 100)
            throw new ApiException(400, "模型名称最多 100 字");
        int timeout = timeoutSeconds == null ? DEFAULT_TIMEOUT_SECONDS : timeoutSeconds;
        if (timeout < 5 || timeout > 900)
            throw new ApiException(400, "超时时间须在 5–900 秒之间");
        int retries = maxRetries == null ? DEFAULT_MAX_RETRIES : maxRetries;
        if (retries < 0 || retries > 10)
            throw new ApiException(400, "重试次数须在 0–10 之间");
        Double temp = temperature; // 留空 = 不传 temperature，部分模型不支持该参数
        if (temp != null && (temp < 0 || temp > 2))
            throw new ApiException(400, "温度须在 0–2 之间");
        String ua = userAgent == null || userAgent.isBlank() ? DEFAULT_USER_AGENT : userAgent.trim();
        if (ua.length() > 300 || ua.contains("\n") || ua.contains("\r"))
            throw new ApiException(400, "User-Agent 最多 300 字且不能含换行");
        String keyCipher = prior.keyCiphertext();
        if (clearKey) keyCipher = "";
        else if (apiKey != null && !apiKey.isBlank())
            keyCipher = cipher.encrypt(apiKey.trim(), 1L, 1L, PURPOSE);
        Saved saved = new Saved(formatValue, url, keyCipher, modelName, timeout, retries, temp, ua,
            revision + 1, Instant.now());
        String value;
        try { value = json.writeValueAsString(saved); }
        catch (Exception error) { throw new ApiException(500, "无法保存 AI 模型配置"); }
        var existing = jdbc.query("SELECT setting_value FROM sys_setting WHERE setting_key=?",
            (row, index) -> row.getString(1), SETTING);
        if (existing.isEmpty())
            jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) VALUES(?,?,?)",
                IdWorker.getId(), SETTING, value);
        else if (jdbc.update("UPDATE sys_setting SET setting_value=?,updated_at=CURRENT_TIMESTAMP "
                + "WHERE setting_key=? AND setting_value=?", value, SETTING, existing.get(0)) != 1)
            throw new ApiException(409, "AI 模型配置已被更新，请重新加载后保存");
        jdbc.update("INSERT INTO sys_admin_audit(actor_id,operation,target) VALUES(?,?,?)",
            actor, "SETTINGS_UPDATE", SETTING);
        return view();
    }

    /** 已确认不支持的可选参数（按接口形式+地址+模型）：持久化到 sys_setting，重启后直接不传，不再先吃 400。 */
    public Map<String, List<String>> loadUnsupportedOptions() {
        try {
            var values = jdbc.query("SELECT setting_value FROM sys_setting WHERE setting_key=?",
                (row, index) -> row.getString(1), UNSUPPORTED_SETTING);
            if (values.isEmpty() || values.get(0) == null || values.get(0).isBlank()) return Map.of();
            return json.readValue(values.get(0),
                new com.fasterxml.jackson.core.type.TypeReference<Map<String, List<String>>>() {});
        } catch (Exception error) {
            return Map.of(); // 读不到只影响少一次降级，不阻断 AI 调用
        }
    }

    public void saveUnsupportedOptions(Map<String, List<String>> unsupported) {
        try {
            String value = json.writeValueAsString(unsupported);
            if (value.length() > 8000) return;
            var existing = jdbc.query("SELECT setting_value FROM sys_setting WHERE setting_key=?",
                (row, index) -> row.getString(1), UNSUPPORTED_SETTING);
            if (existing.isEmpty())
                jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) VALUES(?,?,?)",
                    IdWorker.getId(), UNSUPPORTED_SETTING, value);
            else
                jdbc.update("UPDATE sys_setting SET setting_value=?,updated_at=CURRENT_TIMESTAMP WHERE setting_key=?",
                    value, UNSUPPORTED_SETTING);
        } catch (Exception ignored) {
            // 持久化失败不阻断本次降级重试，内存缓存仍生效
        }
    }

    static String defaultBase(String format) {
        return FORMAT_ANTHROPIC.equals(format) ? DEFAULT_ANTHROPIC_BASE : DEFAULT_OPENAI_BASE;
    }

    /**
     * 归一化 baseUrl：去掉尾部斜杠与 /v1、/v1/chat/completions、/v1/responses、/v1/messages，
     * 内部统一拼接口路径；中转站带路径前缀（如 https://relay.example.com/api）保留前缀。
     */
    static String normalizeBase(String baseUrl) {
        String value = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        for (String suffix : new String[] {"/v1/chat/completions", "/v1/responses", "/v1/messages", "/chat/completions", "/responses", "/messages", "/v1"}) {
            if (value.endsWith(suffix)) {
                value = value.substring(0, value.length() - suffix.length()).replaceAll("/+$", "");
                break;
            }
        }
        return value;
    }

    static String cleanBaseUrl(String baseUrl, String format) {
        String value = normalizeBase(baseUrl);
        if (value.isEmpty()) return defaultBase(format);
        URI uri;
        try { uri = URI.create(value); } catch (Exception e) { uri = null; }
        boolean ok = uri != null && uri.getHost() != null && uri.getUserInfo() == null
            && ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()));
        if (!ok) throw new ApiException(400,
            "接口地址须为 http/https 地址，示例 " + defaultBase(format) + "（中转站给的地址原样填写，https 更安全）");
        return value;
    }

    private static int clamp(int value, int min, int max, int fallback) {
        return value < min || value > max ? fallback : value;
    }
    private static Double clampTemperature(Double value) {
        return value == null || value < 0 || value > 2 ? null : value;
    }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
}
