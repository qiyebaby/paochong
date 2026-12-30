package com.running.studio.poster;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 分享海报模板：后台设计（JSON 配置），用户端只读启用模板。背景图沿用 generated-images 存储。 */
@Service
public class PosterTemplateService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final com.running.studio.imagegen.GeneratedImageStore images;

    public PosterTemplateService(JdbcTemplate jdbc, ObjectMapper mapper,
                                 com.running.studio.imagegen.GeneratedImageStore images) {
        this.jdbc = jdbc; this.mapper = mapper; this.images = images;
    }

    public record Template(long id, String code, String name, String category, String description,
                           int width, int height, String backgroundUrl, String coverUrl,
                           String configJson, int sortOrder, boolean enabled,
                           String createdAt, String updatedAt) {}

    public record TemplateInput(String code, String name, String category, String description,
                                Integer width, Integer height, String backgroundUrl, String coverUrl,
                                String configJson, Integer sortOrder, Boolean enabled) {}

    private static final String COLS = "id,code,name,category,description,width,height,background_url,cover_url,config_json,sort_order,enabled,"
        + "DATE_FORMAT(created_at,'%Y-%m-%d %H:%i:%s') AS created_at,DATE_FORMAT(updated_at,'%Y-%m-%d %H:%i:%s') AS updated_at";

    private Template map(Map<String, Object> r) {
        return new Template(((Number) r.get("id")).longValue(), str(r.get("code")), str(r.get("name")),
            str(r.get("category")), str(r.get("description")),
            r.get("width") == null ? 1080 : ((Number) r.get("width")).intValue(),
            r.get("height") == null ? 1440 : ((Number) r.get("height")).intValue(),
            str(r.get("background_url")), str(r.get("cover_url")), str(r.get("config_json")),
            r.get("sort_order") == null ? 0 : ((Number) r.get("sort_order")).intValue(),
            r.get("enabled") != null && ((Number) r.get("enabled")).intValue() != 0,
            str(r.get("created_at")), str(r.get("updated_at")));
    }
    private static String str(Object v) { return v == null ? null : v.toString(); }

    public List<Template> adminList(String keyword, String category, Boolean enabled) {
        StringBuilder sql = new StringBuilder("SELECT " + COLS + " FROM share_poster_template WHERE 1=1");
        java.util.List<Object> args = new java.util.ArrayList<>();
        if (keyword != null && !keyword.isBlank()) { sql.append(" AND (name LIKE ? OR code LIKE ?)"); args.add("%" + keyword.trim() + "%"); args.add("%" + keyword.trim() + "%"); }
        if (category != null && !category.isBlank()) { sql.append(" AND category=?"); args.add(category.trim()); }
        if (enabled != null) { sql.append(" AND enabled=?"); args.add(enabled ? 1 : 0); }
        sql.append(" ORDER BY sort_order ASC,id ASC");
        return jdbc.queryForList(sql.toString(), args.toArray()).stream().map(this::map).toList();
    }

    public List<Template> enabledList() {
        return jdbc.queryForList("SELECT " + COLS + " FROM share_poster_template WHERE enabled=1 ORDER BY sort_order ASC,id ASC")
            .stream().map(this::map).toList();
    }

    public Template get(long id) {
        var rows = jdbc.queryForList("SELECT " + COLS + " FROM share_poster_template WHERE id=?", id);
        if (rows.isEmpty()) throw new ApiException(404, "海报模板不存在");
        return map(rows.get(0));
    }

    private void validate(TemplateInput in, Long selfId) {
        if (in == null || in.name() == null || in.name().isBlank()) throw new ApiException(400, "模板名称不能为空");
        if (in.name().length() > 100) throw new ApiException(400, "模板名称过长");
        if (in.code() == null || !in.code().matches("[A-Za-z0-9_-]{1,64}")) throw new ApiException(400, "模板编码只能是字母、数字、下划线和横线");
        int w = in.width() == null ? 1080 : in.width(), h = in.height() == null ? 1440 : in.height();
        if (w < 320 || w > 3000 || h < 320 || h > 4000) throw new ApiException(400, "海报尺寸不合法");
        if (in.configJson() == null || in.configJson().isBlank()) throw new ApiException(400, "模板配置不能为空");
        if (in.configJson().length() > 200_000) throw new ApiException(400, "模板配置过大");
        try {
            var node = mapper.readTree(in.configJson());
            if (!node.isObject() || !node.path("elements").isArray()) throw new ApiException(400, "模板配置缺少 elements 数组");
            if (node.path("elements").size() > 100) throw new ApiException(400, "模板元素过多");
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(400, "模板配置不是合法 JSON"); }
        Integer dup = jdbc.queryForObject("SELECT COUNT(*) FROM share_poster_template WHERE code=? AND id<>?",
            Integer.class, in.code(), selfId == null ? -1 : selfId);
        if (dup != null && dup > 0) throw new ApiException(409, "模板编码已存在");
        checkImage(in.backgroundUrl()); checkImage(in.coverUrl());
    }
    private void checkImage(String url) {
        if (url == null || url.isBlank()) return;
        if (!url.matches("/api/generated-images/[0-9a-fA-F-]{36}\\.jpg"))
            throw new ApiException(400, "背景图须通过上传接口保存");
    }

    @Transactional
    public long create(TemplateInput in) {
        validate(in, null);
        jdbc.update("INSERT INTO share_poster_template(code,name,category,description,width,height,background_url,cover_url,config_json,sort_order,enabled)"
            + " VALUES(?,?,?,?,?,?,?,?,?,?,?)",
            in.code(), in.name().trim(), clean(in.category(), 50), clean(in.description(), 500),
            in.width() == null ? 1080 : in.width(), in.height() == null ? 1440 : in.height(),
            blankToNull(in.backgroundUrl()), blankToNull(in.coverUrl()), in.configJson(),
            in.sortOrder() == null ? 0 : in.sortOrder(), Boolean.FALSE.equals(in.enabled()) ? 0 : 1);
        return jdbc.queryForObject("SELECT id FROM share_poster_template WHERE code=?", Long.class, in.code());
    }

    @Transactional
    public void update(long id, TemplateInput in) {
        get(id); validate(in, id);
        jdbc.update("UPDATE share_poster_template SET code=?,name=?,category=?,description=?,width=?,height=?,background_url=?,cover_url=?,config_json=?,sort_order=?,enabled=?,updated_at=CURRENT_TIMESTAMP(3) WHERE id=?",
            in.code(), in.name().trim(), clean(in.category(), 50), clean(in.description(), 500),
            in.width() == null ? 1080 : in.width(), in.height() == null ? 1440 : in.height(),
            blankToNull(in.backgroundUrl()), blankToNull(in.coverUrl()), in.configJson(),
            in.sortOrder() == null ? 0 : in.sortOrder(), Boolean.FALSE.equals(in.enabled()) ? 0 : 1, id);
    }

    @Transactional
    public long copy(long id) {
        Template t = get(id);
        String code = t.code() + "-copy";
        int n = 2;
        while (jdbc.queryForObject("SELECT COUNT(*) FROM share_poster_template WHERE code=?", Integer.class, code) > 0)
            code = t.code() + "-copy" + (n++);
        if (code.length() > 64) code = code.substring(0, 64);
        return create(new TemplateInput(code, t.name() + " 副本", t.category(), t.description(), t.width(), t.height(),
            t.backgroundUrl(), t.coverUrl(), t.configJson(), t.sortOrder() + 1, false));
    }

    public void delete(long id) {
        get(id);
        // 只删模板记录，背景文件保留（可能被其他模板引用），避免误删在用资源。
        jdbc.update("DELETE FROM share_poster_template WHERE id=?", id);
    }

    public void setEnabled(long id, boolean enabled) {
        get(id);
        jdbc.update("UPDATE share_poster_template SET enabled=?,updated_at=CURRENT_TIMESTAMP(3) WHERE id=?", enabled ? 1 : 0, id);
    }

    /** 管理员上传背景图（data URL），沿用现有 generated-images 落盘与访问路径。 */
    public String uploadImage(String dataUrl) {
        if (dataUrl == null || !dataUrl.startsWith("data:image/")) throw new ApiException(400, "请选择图片文件");
        int comma = dataUrl.indexOf(',');
        if (comma < 0) throw new ApiException(400, "图片数据不合法");
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(dataUrl.substring(comma + 1)); }
        catch (IllegalArgumentException e) { throw new ApiException(400, "图片数据不合法"); }
        if (bytes.length > 12 * 1024 * 1024) throw new ApiException(400, "图片不能超过 12MB");
        return images.save(bytes);
    }

    private static String clean(String v, int max) {
        if (v == null || v.isBlank()) return null;
        String s = v.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
    private static String blankToNull(String v) { return v == null || v.isBlank() ? null : v.trim(); }
}
