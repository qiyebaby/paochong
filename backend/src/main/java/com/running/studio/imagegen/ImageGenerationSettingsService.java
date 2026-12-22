package com.running.studio.imagegen;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import com.running.studio.security.CredentialCipher;
import java.net.URI;
import java.time.Instant;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 通用 AI 生图配置：存 sys_setting（key=ai.image-generation），Key 用 CredentialCipher 加密存储、
 * 接口只回「已配置/未配置」不回显。赛事配图与后续其他功能共用这一份配置。
 */
@Service
public class ImageGenerationSettingsService {
    public static final String DEFAULT_BASE_URL = "https://image.mlgb7.com";
    public static final String DEFAULT_MODEL = "image-2.6";
    public static final String DEFAULT_SIZE = "1536x1024";
    public static final String DEFAULT_QUALITY = "auto";
    public static final Set<String> QUALITIES = Set.of("low", "medium", "high", "auto");
    private static final String SETTING = "ai.image-generation";

    record Saved(String baseUrl, String keyCiphertext, String model, String size, String quality,
                 long revision, Instant updatedAt) {}
    /** 管理端视图：不含 Key 本体，只告诉是否已配置。 */
    public record View(String baseUrl, boolean configured, String model, String size, String quality,
                       long revision, Instant updatedAt) {}
    /** 后端内部使用（含解密后的 Key），绝不经接口返回。 */
    public record Config(String baseUrl, String apiKey, String model, String size, String quality) {
        public boolean configured() { return apiKey != null && !apiKey.isBlank(); }
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final CredentialCipher cipher;

    public ImageGenerationSettingsService(JdbcTemplate jdbc, ObjectMapper json, CredentialCipher cipher) {
        this.jdbc = jdbc;
        this.json = json;
        this.cipher = cipher;
    }

    private Saved read() {
        var values = jdbc.query("SELECT setting_value FROM sys_setting WHERE setting_key=?",
            (row, index) -> row.getString(1), SETTING);
        if (values.isEmpty() || values.get(0) == null)
            return new Saved(DEFAULT_BASE_URL, "", DEFAULT_MODEL, DEFAULT_SIZE, DEFAULT_QUALITY, 0, null);
        try {
            Saved saved = json.readValue(values.get(0), Saved.class);
            return new Saved(
                blank(saved.baseUrl()) ? DEFAULT_BASE_URL : saved.baseUrl(),
                saved.keyCiphertext() == null ? "" : saved.keyCiphertext(),
                blank(saved.model()) ? DEFAULT_MODEL : saved.model(),
                blank(saved.size()) ? DEFAULT_SIZE : saved.size(),
                QUALITIES.contains(saved.quality()) ? saved.quality() : DEFAULT_QUALITY,
                saved.revision(), saved.updatedAt());
        } catch (Exception error) {
            throw new ApiException(503, "AI 生图配置读取失败，请联系管理员");
        }
    }

    public View view() {
        Saved saved = read();
        return new View(saved.baseUrl(), !blank(saved.keyCiphertext()), saved.model(), saved.size(),
            saved.quality(), saved.revision(), saved.updatedAt());
    }

    public Config config() {
        Saved saved = read();
        String key = blank(saved.keyCiphertext()) ? ""
            : cipher.decrypt(saved.keyCiphertext(), 1L, 1L, "AI_IMAGE_GEN");
        return new Config(saved.baseUrl(), key, saved.model(), saved.size(), saved.quality());
    }

    /** apiKey 留空保留已配置的 Key；clearKey=true 时清除。 */
    @Transactional
    public View update(Long actor, String baseUrl, String apiKey, boolean clearKey, String model,
                       String size, String quality, long revision) {
        Saved prior = read();
        if (prior.revision() != revision)
            throw new ApiException(409, "AI 生图配置已被更新，请重新加载后保存");
        String url = cleanBaseUrl(baseUrl);
        String modelName = model == null ? "" : model.trim();
        if (modelName.isEmpty() || modelName.length() > 100)
            throw new ApiException(400, "模型名称必填（最多 100 字）");
        String sizeValue = size == null ? "" : size.trim().toLowerCase();
        if (!sizeValue.matches("\\d{3,4}x\\d{3,4}"))
            throw new ApiException(400, "尺寸格式不对，示例 1536x1024");
        String qualityValue = quality == null ? "" : quality.trim().toLowerCase();
        if (!QUALITIES.contains(qualityValue))
            throw new ApiException(400, "质量只能选 low / medium / high / auto");
        String keyCipher = prior.keyCiphertext();
        if (clearKey) keyCipher = "";
        else if (apiKey != null && !apiKey.isBlank())
            keyCipher = cipher.encrypt(apiKey.trim(), 1L, 1L, "AI_IMAGE_GEN");
        Saved saved = new Saved(url, keyCipher, modelName, sizeValue, qualityValue, revision + 1, Instant.now());
        String value;
        try { value = json.writeValueAsString(saved); }
        catch (Exception error) { throw new ApiException(500, "无法保存 AI 生图配置"); }
        var existing = jdbc.query("SELECT setting_value FROM sys_setting WHERE setting_key=?",
            (row, index) -> row.getString(1), SETTING);
        if (existing.isEmpty())
            jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) VALUES(?,?,?)",
                IdWorker.getId(), SETTING, value);
        else if (jdbc.update("UPDATE sys_setting SET setting_value=?,updated_at=CURRENT_TIMESTAMP "
                + "WHERE setting_key=? AND setting_value=?", value, SETTING, existing.get(0)) != 1)
            throw new ApiException(409, "AI 生图配置已被更新，请重新加载后保存");
        jdbc.update("INSERT INTO sys_admin_audit(actor_id,operation,target) VALUES(?,?,?)",
            actor, "SETTINGS_UPDATE", SETTING);
        return view();
    }

    static String cleanBaseUrl(String baseUrl) {
        String value = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        if (value.isEmpty()) return DEFAULT_BASE_URL;
        URI uri;
        try { uri = URI.create(value); } catch (Exception e) { uri = null; }
        boolean ok = uri != null && uri.getHost() != null
            && ("https".equals(uri.getScheme())
                || ("http".equals(uri.getScheme())
                    && ("localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost()))));
        if (!ok) throw new ApiException(400, "接口 URL 须为 https 地址（本地调试可用 http://localhost），示例 " + DEFAULT_BASE_URL);
        // 容忍用户把 /v1 也填进来：内部统一拼 /v1/images/generations。
        if (value.endsWith("/v1")) value = value.substring(0, value.length() - 3);
        return value;
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }
}
