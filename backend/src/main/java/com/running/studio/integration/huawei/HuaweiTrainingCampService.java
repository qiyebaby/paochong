package com.running.studio.integration.huawei;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.activity.route.Coordinates;
import com.running.studio.activity.route.FitRouteParser;
import com.running.studio.common.ApiException;
import com.running.studio.device.entity.ProviderSyncLog;
import com.running.studio.device.mapper.ProviderSyncLogMapper;
import com.running.studio.device.service.DeviceService;
import com.running.studio.integration.SyncScope;
import com.running.studio.security.CredentialCipher;
import com.running.studio.system.entity.SystemSetting;
import com.running.studio.system.mapper.SystemSettingMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * 华为训练营拉取（与现有华为云同步并存、互不覆盖凭证）：
 * 用户在浏览器登录训练营后粘贴请求头（Authorization + x-client-id），
 * 凭证加密存 sys_setting；同步走 activityRecord:query 列表+详情采样，
 * 补 GPS/心率/步频/海拔/功率，与已有华为记录按开始时间去重合并。
 */
@Service
public class HuaweiTrainingCampService {
    private final DeviceService devices;
    private final SystemSettingMapper settings;
    private final CredentialCipher cipher;
    private final HuaweiTrainingCampClient client;
    private final RunningActivityMapper activities;
    private final ProviderSyncLogMapper logs;
    private final ActivityRouteService routes;
    private final ObjectMapper json;
    private final com.running.studio.activity.service.ActivityHardDelete hardDelete;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public HuaweiTrainingCampService(DeviceService devices, SystemSettingMapper settings, CredentialCipher cipher,
                                     HuaweiTrainingCampClient client, RunningActivityMapper activities,
                                     ProviderSyncLogMapper logs, ActivityRouteService routes, ObjectMapper json,
                                     com.running.studio.activity.service.ActivityHardDelete hardDelete,
                                     org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.devices = devices; this.settings = settings; this.cipher = cipher; this.client = client;
        this.activities = activities; this.logs = logs; this.routes = routes; this.json = json;
        this.hardDelete = hardDelete; this.jdbc = jdbc;
    }

    private void requireHuawei(Long user, Long deviceId) {
        var device = devices.owned(user, deviceId, false);
        if (!HuaweiService.PROVIDER.equals(device.getProviderCode()))
            throw new ApiException(400, "该数据来源不是华为运动健康");
    }
    private String key(Long user, Long deviceId) { return "huawei.trainingcamp." + user + "." + deviceId; }

    // 一键书签配对码：内存保存、10 分钟过期、单次使用；书签脚本在训练营页面
    // 捕获凭证后凭配对码回传，避免用户手动复制请求头。配对码本身即凭证，不落日志。
    private record Pairing(Long user, Long deviceId, long expiresAt) {}
    private final java.util.concurrent.ConcurrentHashMap<String, Pairing> pairings = new java.util.concurrent.ConcurrentHashMap<>();
    private static String hashCode(String code) {
        try { return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
            .digest(code.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    public Map<String, Object> createPairing(Long user, Long deviceId) {
        requireHuawei(user, deviceId);
        pairings.values().removeIf(v -> v.expiresAt() < System.currentTimeMillis());
        byte[] raw = new byte[24]; new java.security.SecureRandom().nextBytes(raw);
        String code = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        pairings.put(hashCode(code), new Pairing(user, deviceId, System.currentTimeMillis() + 600_000L));
        var result = new java.util.HashMap<String, Object>();
        result.put("code", code); result.put("expiresInSeconds", 600);
        // 后台可选配置公开访问地址（部署反向代理/域名不一致时覆盖前端自动识别）；空=自动
        var pub = settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key", "studio.public-origin"));
        if (pub != null && pub.getSettingValue() != null && !pub.getSettingValue().isBlank())
            result.put("publicOrigin", pub.getSettingValue().trim());
        return result;
    }
    public Map<String, Object> bookmarkConnect(String code, HuaweiTrainingCampClient.Credentials cred) {
        if (code == null || code.isBlank()) throw new ApiException(400, "配对码缺失，请回到跑虫重新生成书签");
        Pairing pairing = pairings.remove(hashCode(code.trim()));
        if (pairing == null || pairing.expiresAt() < System.currentTimeMillis())
            throw new ApiException(409, "配对码已过期或已使用，请回到跑虫重新生成书签后再点一次");
        return connectCredentials(pairing.user(), pairing.deviceId(), cred);
    }

    public boolean hasCredentials(Long user, Long deviceId) {
        return settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key", key(user, deviceId))) != null;
    }
    public Map<String, Object> status(Long user, Long deviceId) {
        requireHuawei(user, deviceId);
        boolean has = settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key", key(user, deviceId))) != null;
        boolean expired = has && settings.selectOne(new QueryWrapper<SystemSetting>()
            .eq("setting_key", key(user, deviceId) + ".expired")) != null;
        var result = new LinkedHashMap<String, Object>();
        result.put("hasCredentials", has); result.put("expired", expired);
        result.put("state", !has ? "NONE" : expired ? "EXPIRED" : "CONNECTED");
        result.put("loginUrl", "https://health.cloud.huawei.com/TrainingCamp");
        if (has) {
            try {
                var cred = load(user, deviceId);
                result.put("hasRefreshToken", cred.refreshToken() != null && !cred.refreshToken().isBlank());
                Long exp = HuaweiTrainingCampClient.jwtExpiresAtMs(cred.authorization());
                if (exp != null) result.put("expiresAtMs", exp);
            } catch (Exception ignored) { }
            var keep = settings.selectOne(new QueryWrapper<SystemSetting>()
                .eq("setting_key", key(user, deviceId) + ".keepalive"));
            if (keep != null) result.put("lastKeepaliveAt", keep.getSettingValue());
        }
        return result;
    }
    /** 断开训练营连接：清除凭证与失效标记，云同步凭证不受影响。 */
    public Map<String, Object> disconnect(Long user, Long deviceId) {
        requireHuawei(user, deviceId);
        settings.delete(new QueryWrapper<SystemSetting>().eq("setting_key", key(user, deviceId)));
        settings.delete(new QueryWrapper<SystemSetting>().eq("setting_key", key(user, deviceId) + ".expired"));
        settings.delete(new QueryWrapper<SystemSetting>().eq("setting_key", key(user, deviceId) + ".keepalive"));
        return Map.of("hasCredentials", false, "message", "已断开训练营连接，凭证已清除");
    }
    private void markExpired(Long user, Long deviceId) {
        String k = key(user, deviceId) + ".expired";
        if (settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key", k)) == null) {
            var row = new SystemSetting(); row.setSettingKey(k); row.setSettingValue("1");
            row.setUpdatedAt(DeviceService.now()); settings.insert(row);
        }
    }

    public Map<String, Object> connect(Long user, Long deviceId, String headersText) {
        return connectCredentials(user, deviceId, HuaweiTrainingCampClient.parseHeaders(headersText));
    }
    private Map<String, Object> connectCredentials(Long user, Long deviceId, HuaweiTrainingCampClient.Credentials cred) {
        requireHuawei(user, deviceId);
        cipher.requireConfigured();
        if (cred == null || cred.authorization() == null || cred.authorization().isBlank()
                || cred.clientId() == null || cred.clientId().isBlank())
            throw new ApiException(400, "没有识别到 Authorization 和 x-client-id，请按步骤复制 activityRecord:query 请求的请求头整段粘贴");
        // 先真实验证一次（查最近 1 天）再保存，避免存下无效凭证
        try {
            long now = System.currentTimeMillis();
            client.queryRecords(cred, now - 90L * 86_400_000L, now, 1);
        } catch (HuaweiTrainingCampClient.AuthExpired e) { throw new ApiException(409, e.getMessage()); }
        catch (HuaweiTrainingCampClient.TcError e) { throw new ApiException(502, "训练营连接验证失败：" + e.getMessage()); }
        try {
            var payload = new LinkedHashMap<String, Object>();
            payload.put("authorization", cred.authorization());
            payload.put("clientId", cred.clientId());
            payload.put("version", cred.version() == null ? "" : cred.version());
            // refresh token（书签从 storage 捕获）加密保存供自动续签尝试；
            // Cookie 只保留与会话相关的短片段并截断，避免密文超长保存失败
            payload.put("refreshToken", cred.refreshToken() == null ? "" : cred.refreshToken());
            payload.put("cookie", trimCookie(cred.cookie()));
            String ciphertext = cipher.encrypt(json.writeValueAsString(payload), user, deviceId, "HUAWEI_TC");
            var row = settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key", key(user, deviceId)));
            if (row == null) { row = new SystemSetting(); row.setSettingKey(key(user, deviceId)); }
            row.setSettingValue(ciphertext);
            row.setUpdatedAt(DeviceService.now());
            if (row.getId() == null) settings.insert(row); else settings.updateById(row);
            settings.delete(new QueryWrapper<SystemSetting>().eq("setting_key", key(user, deviceId) + ".expired"));
            // 保存后回读确认，杜绝“提示成功但状态未连接”
            if (settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key", key(user, deviceId))) == null)
                throw new ApiException(503, "训练营凭证保存未生效，请重试");
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(503, "训练营凭证保存失败"); }
        return Map.of("hasCredentials", true, "message", "训练营连接成功，可以同步运动记录了");
    }

    private HuaweiTrainingCampClient.Credentials load(Long user, Long deviceId) {
        var row = settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key", key(user, deviceId)));
        if (row == null) throw new ApiException(409, "尚未连接训练营，请先按步骤登录并粘贴请求头");
        try {
            var node = json.readTree(cipher.decrypt(row.getSettingValue(), user, deviceId, "HUAWEI_TC"));
            return new HuaweiTrainingCampClient.Credentials(node.path("authorization").asText(),
                node.path("clientId").asText(),
                node.path("version").asText("").isEmpty() ? null : node.path("version").asText(),
                node.path("cookie").asText("").isEmpty() ? null : node.path("cookie").asText(),
                node.path("refreshToken").asText("").isEmpty() ? null : node.path("refreshToken").asText());
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(409, "训练营凭证已损坏，请重新连接"); }
    }

    static String trimCookie(String cookie) {
        if (cookie == null || cookie.isBlank()) return "";
        var kept = new ArrayList<String>();
        for (String pair : cookie.split(";")) {
            String t = pair.trim();
            String name = t.contains("=") ? t.substring(0, t.indexOf('=')).toLowerCase(Locale.ROOT) : "";
            if (name.contains("token") || name.contains("auth") || name.contains("session")
                    || name.contains("huawei") || name.contains("login")) kept.add(t);
        }
        String joined = String.join("; ", kept);
        return joined.length() > 1200 ? joined.substring(0, 1200) : joined;
    }
    private void saveCredentials(Long user, Long deviceId, HuaweiTrainingCampClient.Credentials cred) throws Exception {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("authorization", cred.authorization());
        payload.put("clientId", cred.clientId());
        payload.put("version", cred.version() == null ? "" : cred.version());
        payload.put("refreshToken", cred.refreshToken() == null ? "" : cred.refreshToken());
        payload.put("cookie", trimCookie(cred.cookie()));
        String ciphertext = cipher.encrypt(json.writeValueAsString(payload), user, deviceId, "HUAWEI_TC");
        var row = settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key", key(user, deviceId)));
        if (row == null) { row = new SystemSetting(); row.setSettingKey(key(user, deviceId)); }
        row.setSettingValue(ciphertext); row.setUpdatedAt(DeviceService.now());
        if (row.getId() == null) settings.insert(row); else settings.updateById(row);
        settings.delete(new QueryWrapper<SystemSetting>().eq("setting_key", key(user, deviceId) + ".expired"));
    }
    /**
     * 授权保活/续签（尽力而为）：轻量请求延缓会话空闲失效；401 时若有 refresh token
     * 尝试 OAuth 刷新并回存新凭证。凭证结构不含可续信息时只能保活+标记失效提醒重连，
     * 边界明确：不索要账号密码、不绕过验证码。
     */
    public Map<String, Object> keepalive(Long user, Long deviceId) {
        requireHuawei(user, deviceId);
        var cred = load(user, deviceId);
        long now = System.currentTimeMillis();
        try {
            client.queryRecords(cred, now - 86_400_000L, now, 1);
            touchKeepalive(user, deviceId);
            return Map.of("state", "CONNECTED", "message", "训练营连接正常，已保活");
        } catch (HuaweiTrainingCampClient.AuthExpired e) {
            var refreshed = client.tryRefresh(cred);
            if (refreshed != null) {
                try {
                    client.queryRecords(refreshed, now - 86_400_000L, now, 1);
                    saveCredentials(user, deviceId, refreshed);
                    touchKeepalive(user, deviceId);
                    return Map.of("state", "CONNECTED", "message", "训练营凭证已自动续签");
                } catch (Exception ignored) { }
            }
            markExpired(user, deviceId);
            return Map.of("state", "EXPIRED", "message", "训练营登录已失效，请重新点书签连接");
        }
    }
    private void touchKeepalive(Long user, Long deviceId) {
        String k = key(user, deviceId) + ".keepalive";
        var row = settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key", k));
        if (row == null) { row = new SystemSetting(); row.setSettingKey(k); }
        row.setSettingValue(java.time.Instant.now().toString());
        row.setUpdatedAt(DeviceService.now());
        if (row.getId() == null) settings.insert(row); else settings.updateById(row);
    }
    /** 每 6 小时对所有已连接训练营凭证保活一次（轻量查询），失效自动标记供面板提醒。 */
    @org.springframework.scheduling.annotation.Scheduled(initialDelay = 600_000, fixedDelay = 6 * 3_600_000)
    public void keepaliveAll() {
        try {
            var rows = settings.selectList(new QueryWrapper<SystemSetting>()
                .likeRight("setting_key", "huawei.trainingcamp."));
            for (var row : rows) {
                String k = row.getSettingKey();
                if (k.endsWith(".expired") || k.endsWith(".keepalive")) continue;
                String[] parts = k.split("\\.");
                if (parts.length != 4) continue;
                try { keepalive(Long.parseLong(parts[2]), Long.parseLong(parts[3])); }
                catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
    }

    public Map<String, Object> sync(Long user, Long deviceId, SyncScope scopeInput) {
        var scope = SyncScope.normalized(scopeInput);
        requireHuawei(user, deviceId);
        var device = devices.owned(user, deviceId, false);
        var log = new ProviderSyncLog();
        log.setDeviceConfigId(deviceId); log.setUserId(user); log.setProviderCode(HuaweiService.PROVIDER);
        log.setDeviceNameSnapshot(device.getDisplayName());
        log.setOperationKind("ACTIVITY_SYNC");
        log.setRequestId(UUID.randomUUID().toString());
        log.setIdempotencyKey("huawei-tc-" + log.getRequestId());
        log.setTriggerType("MANUAL"); log.setStatus("RUNNING"); log.setStartedAt(DeviceService.now());
        logs.insert(log);
        try {
            var cred = load(user, deviceId);
            List<HuaweiTrainingCampClient.TcRecord> records;
            try {
                records = fetchRecords(cred, scope, System.currentTimeMillis());
            } catch (HuaweiTrainingCampClient.AuthExpired e) {
                var refreshed = client.tryRefresh(cred);
                if (refreshed == null) throw e;
                records = fetchRecords(refreshed, scope, System.currentTimeMillis());
                try { saveCredentials(user, deviceId, refreshed); } catch (Exception ignored) { }
                cred = refreshed;
            }
            // 详情采样有限并发拉取（此前逐条串行，条数多时像卡住）；入库仍串行避免并发写冲突
            var details = fetchDetails(cred, records);
            int created = 0, existing = 0, withGps = 0, detailFailed = 0;
            for (int i = 0; i < records.size(); i++) {
                var detail = details.get(i);
                if (detail == null) { detailFailed++; detail = Map.of(); }
                if (detail.getOrDefault("com.huawei.instantaneous.location.sample", List.of()).size() > 1) withGps++;
                int r = upsert(user, deviceId, records.get(i), detail);
                if (r > 0) created++; else if (r == 0) existing++;
            }
            String message = "华为同步完成：" + (created > 0 ? "新增 " + created + " 条" : "没有新记录")
                + (withGps > 0 ? "，含GPS轨迹 " + withGps + " 条" : "")
                + (existing > 0 ? "，已存在更新 " + existing + " 条" : "")
                + (detailFailed > 0 ? "，详情采样失败 " + detailFailed + " 条（概要已入库）" : "");
            log.setStatus("SUCCEEDED"); log.setEndedAt(DeviceService.now());
            log.setTotalCount(records.size()); log.setSuccessCount(created + existing); log.setFailureCount(detailFailed);
            log.setErrorMessage(message);
            logs.updateById(log);
            return Map.of("received", records.size(), "created", created, "existing", existing,
                "withGps", withGps, "message", message);
        } catch (HuaweiTrainingCampClient.AuthExpired e) {
            markExpired(user, deviceId);
            failLog(log, e.getMessage());
            throw new ApiException(409, e.getMessage());
        } catch (HuaweiTrainingCampClient.TcError e) {
            failLog(log, e.getMessage());
            throw new ApiException(502, "训练营同步失败：" + e.getMessage());
        } catch (ApiException e) { failLog(log, e.getMessage()); throw e; }
    }
    // 训练营列表接口 limit 上限 100（开源连接器实测），此前按天传 500 被服务端
    // 返回空列表，导致“按条可拉、按天拉 0 条”。按天/全部改为分窗查询（每窗≤31天、
    // limit=100），再按开始时间客户端过滤去重；按条保持单查。
    static final int MAX_LIST_LIMIT = 100;
    List<HuaweiTrainingCampClient.TcRecord> fetchRecords(HuaweiTrainingCampClient.Credentials cred,
                                                         SyncScope scope, long now) {
        if (scope.hasLimit()) {
            var records = new ArrayList<>(client.queryRecords(cred,
                now - 3L * 365 * 86_400_000L, now, Math.min(scope.limit(), MAX_LIST_LIMIT)));
            records.sort((a, b) -> Long.compare(b.startMs(), a.startMs()));
            return records.size() > scope.limit() ? new ArrayList<>(records.subList(0, scope.limit())) : records;
        }
        long rangeStart = scope.isAll() ? now - 3L * 365 * 86_400_000L
            : now - (long) scope.daysOrDefault() * 86_400_000L;
        var byKey = new LinkedHashMap<String, HuaweiTrainingCampClient.TcRecord>();
        long windowEnd = now;
        while (windowEnd > rangeStart) {
            long windowStart = Math.max(rangeStart, windowEnd - 31L * 86_400_000L);
            for (var record : client.queryRecords(cred, windowStart, windowEnd, MAX_LIST_LIMIT)) {
                if (record.startMs() < rangeStart || record.startMs() > now) continue;
                byKey.putIfAbsent(record.activityId() != null ? record.activityId()
                    : record.startMs() + "-" + record.activityType(), record);
            }
            windowEnd = windowStart;
        }
        var records = new ArrayList<>(byKey.values());
        records.sort((a, b) -> Long.compare(b.startMs(), a.startMs()));
        return records;
    }
    /** 详情采样 5 并发；单条失败返回 null 占位（概要仍入库），登录失效整体抛出。 */
    List<Map<String, List<HuaweiTrainingCampClient.Point>>> fetchDetails(
            HuaweiTrainingCampClient.Credentials cred, List<HuaweiTrainingCampClient.TcRecord> records) {
        if (records.isEmpty()) return List.of();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(Math.min(5, records.size()));
        try {
            var futures = records.stream()
                .map(record -> pool.submit(() -> client.queryDetail(cred, record))).toList();
            var out = new ArrayList<Map<String, List<HuaweiTrainingCampClient.Point>>>(records.size());
            for (var future : futures) {
                try { out.add(future.get(60, java.util.concurrent.TimeUnit.SECONDS)); }
                catch (java.util.concurrent.ExecutionException e) {
                    if (e.getCause() instanceof HuaweiTrainingCampClient.AuthExpired expired) throw expired;
                    out.add(null);
                } catch (Exception e) { out.add(null); }
            }
            return out;
        } finally { pool.shutdownNow(); }
    }
    private void failLog(ProviderSyncLog log, String message) {
        log.setStatus("FAILED"); log.setEndedAt(DeviceService.now());
        log.setErrorMessage(message == null ? "训练营同步失败" : message.substring(0, Math.min(500, message.length())));
        logs.updateById(log);
    }

    private int upsert(Long user, Long deviceId, HuaweiTrainingCampClient.TcRecord r,
                       Map<String, List<HuaweiTrainingCampClient.Point>> detail) {
        String externalId = "hwtc-" + (r.activityId() != null ? r.activityId() : r.startMs() / 1000 + "-" + r.activityType());
        String sportType = switch (r.activityType()) {
            case 56 -> "OUTDOOR_RUN"; case 57 -> "INDOOR_RUN"; default -> "OTHER";
        };
        String name = switch (sportType) {
            case "OUTDOOR_RUN" -> "户外跑步"; case "INDOOR_RUN" -> "室内跑步"; default -> "运动记录";
        };
        Integer duration = r.activeSeconds() != null && r.activeSeconds() > 0 ? r.activeSeconds().intValue()
            : (r.endMs() > r.startMs() ? (int) ((r.endMs() - r.startMs()) / 1000) : null);
        BigDecimal distance = r.distanceM() != null && r.distanceM() > 0 ? BigDecimal.valueOf(r.distanceM()) : null;
        BigDecimal calories = r.calories() != null && r.calories() > 0 ? BigDecimal.valueOf(Math.round(r.calories() * 10) / 10.0) : null;
        Integer cadence = avgCadence(detail, r);
        var training = "OTHER".equals(sportType) ? null : HuaweiTrainingDeriver.derive(r.avgHr(), r.maxHr(), duration, r.distanceM(), HuaweiTrainingDeriver.baseMaxHeartRate(jdbc, user));
        var prior = activities.selectOne(new QueryWrapper<RunningActivity>()
            .eq("user_id", user).eq("provider_code", HuaweiService.PROVIDER).eq("external_activity_id", externalId));
        if (prior == null) {
            // 与现有华为云同步记录按开始时间 ±2 分钟去重合并，避免两种方式重复入库
            var start = LocalDateTime.ofInstant(Instant.ofEpochMilli(r.startMs()), ZoneOffset.UTC);
            prior = activities.selectOne(new QueryWrapper<RunningActivity>()
                .eq("user_id", user).eq("provider_code", HuaweiService.PROVIDER)
                .between("start_time", start.minusMinutes(2), start.plusMinutes(2))
                .orderByAsc("start_time").last("LIMIT 1"));
        }
        if (prior != null && Boolean.TRUE.equals(prior.getDeleted())) { hardDelete.delete(user, prior.getId()); prior = null; }
        long activityId;
        int result;
        if (prior != null) {
            var update = new UpdateWrapper<RunningActivity>();
            // 重新同步补训练类型；不覆盖已有显式类型（仅补空缺或此前推导值）
            if (training != null && (prior.getTrainingCode() == null
                    || prior.getTrainingCode().startsWith("DERIVED_")))
                update.set("training_code", training.code()).set("training_kind", "focus")
                    .set("training_label", training.label()).set("training_label_en", training.english());
            activities.update(null, update
                .eq("id", prior.getId()).eq("user_id", user)
                .set("device_config_id", deviceId)
                .set("distance_m", distance).set("duration_s", duration)
                .set("average_heart_rate", r.avgHr()).set("max_heart_rate", r.maxHr())
                .set("average_cadence", cadence)
                .set("total_ascent", r.ascentM() == null ? null : BigDecimal.valueOf(r.ascentM()))
                .set("vo2max", r.vo2Max() == null ? null : BigDecimal.valueOf(r.vo2Max()))
                .set("training_load_value", r.trainingLoad() == null ? null : BigDecimal.valueOf(r.trainingLoad()))
                .set("moving_duration_s", duration)
                .set("calories", calories)
                .setSql("version=version+1").set("updated_at", DeviceService.now()));
            activityId = prior.getId(); result = 0;
        } else {
            var row = new RunningActivity();
            row.setUserId(user); row.setProviderCode(HuaweiService.PROVIDER); row.setExternalActivityId(externalId);
            row.setDeviceConfigId(deviceId); row.setExternalSportType(r.activityType());
            row.setSportType(sportType); row.setActivityName(name);
            row.setStartTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(r.startMs()), ZoneOffset.UTC));
            row.setDistanceM(distance); row.setDurationS(duration);
            row.setAverageHeartRate(r.avgHr()); row.setMaxHeartRate(r.maxHr());
            row.setAverageCadence(cadence);
            if (r.ascentM() != null) row.setTotalAscent(BigDecimal.valueOf(r.ascentM()));
            row.setCalories(calories);
            if (r.vo2Max() != null) row.setVo2max(BigDecimal.valueOf(r.vo2Max()));
            if (r.trainingLoad() != null) row.setTrainingLoadValue(BigDecimal.valueOf(r.trainingLoad()));
            row.setMovingDurationS(duration);
            if (training != null) { row.setTrainingCode(training.code()); row.setTrainingKind("focus");
                row.setTrainingLabel(training.label()); row.setTrainingLabelEn(training.english()); }
            row.setRouteStatus("NOT_FETCHED");
            row.setVersion(0); row.setDeleted(false);
            row.setCreatedAt(DeviceService.now()); row.setUpdatedAt(row.getCreatedAt());
            activities.insert(row);
            activityId = row.getId(); result = 1;
        }
        saveDetail(user, activityId, r, detail, cadence);
        return result;
    }

    private Integer avgCadence(Map<String, List<HuaweiTrainingCampClient.Point>> detail,
                               HuaweiTrainingCampClient.TcRecord r) {
        var points = detail.getOrDefault("com.huawei.instantaneous.steps.rate", List.of());
        var values = points.stream().map(p -> firstValue(p)).filter(v -> v != null && v >= 40 && v <= 260).toList();
        if (!values.isEmpty()) return (int) Math.round(values.stream().mapToDouble(Double::doubleValue).average().orElse(0));
        if (r.steps() != null && r.activeSeconds() != null && r.activeSeconds() > 0)
            return (int) Math.round(r.steps() * 60.0 / r.activeSeconds());
        return null;
    }
    private static Double firstValue(HuaweiTrainingCampClient.Point p) {
        return p.values().values().stream().findFirst().orElse(null);
    }

    /** 详情采样合并为统一采样点（GPS 为主轴，心率/步频/海拔/功率就近对齐），落盘供详情页。 */
    private void saveDetail(Long user, Long activityId, HuaweiTrainingCampClient.TcRecord r,
                            Map<String, List<HuaweiTrainingCampClient.Point>> detail, Integer cadence) {
        var locations = detail.getOrDefault("com.huawei.instantaneous.location.sample", List.of());
        var hrs = detail.getOrDefault("com.huawei.instantaneous.exercise_heart_rate", List.of());
        var cads = detail.getOrDefault("com.huawei.instantaneous.steps.rate", List.of());
        var alts = detail.getOrDefault("com.huawei.instantaneous.altitude", List.of());
        var speeds = detail.getOrDefault("com.huawei.instantaneous.speed", List.of());
        var powers = new ArrayList<>(detail.getOrDefault("com.huawei.analog_power", List.of()));
        powers.addAll(detail.getOrDefault("com.huawei.instantaneous.power.sample", List.of()));
        powers.sort(java.util.Comparator.comparingLong(HuaweiTrainingCampClient.Point::timeMs));
        var postures = detail.getOrDefault("com.huawei.continuous.run.posture", List.of());
        List<FitRouteParser.Sample> samples = new ArrayList<>();
        if (!locations.isEmpty()) {
            double cum = 0; Double prevLat = null, prevLng = null;
            List<Double> cums = new ArrayList<>();
            for (var p : locations) {
                Double lat = p.values().get("latitude"), lng = p.values().get("longitude");
                if (lat != null && lng != null && prevLat != null) cum += haversine(prevLat, prevLng, lat, lng);
                if (lat != null && lng != null) { prevLat = lat; prevLng = lng; }
                cums.add(cum);
            }
            double scale = r.distanceM() != null && r.distanceM() > 0 && cum > 0 ? r.distanceM() / cum : 1;
            for (int i = 0; i < locations.size(); i++) {
                var p = locations.get(i);
                Double speed = nearest(speeds, p.timeMs());
                // 华为大陆坐标已是 GCJ-02，入库统一转回 WGS84，避免前端画高德时二次偏移
                Double lat = p.values().get("latitude"), lng = p.values().get("longitude");
                if (lat != null && lng != null) { double[] w = Coordinates.gcj02ToWgs84(lat, lng); lat = w[0]; lng = w[1]; }
                samples.add(new FitRouteParser.Sample(Instant.ofEpochMilli(p.timeMs()), cums.get(i) * scale,
                    speed != null && speed > 0.5 ? 1000.0 / speed : null,
                    intOrNull(nearest(hrs, p.timeMs())), intOrNull(nearest(cads, p.timeMs())),
                    altitudeAt(alts, p),
                    lat, lng,
                    intOrNull(nearest(powers, p.timeMs())), nearestField(postures, p.timeMs(), "ground_contact_time")));
            }
        } else if (!hrs.isEmpty() || !speeds.isEmpty()) {
            var base = !speeds.isEmpty() ? speeds : hrs;
            double cum = 0; long prevT = r.startMs();
            for (var p : base) {
                Double speed = nearest(speeds, p.timeMs());
                if (speed != null) cum += speed * Math.max(0, p.timeMs() - prevT) / 1000.0;
                prevT = p.timeMs();
                samples.add(new FitRouteParser.Sample(Instant.ofEpochMilli(p.timeMs()),
                    r.distanceM() != null && cum > r.distanceM() ? r.distanceM() : cum,
                    speed != null && speed > 0.5 ? 1000.0 / speed : null,
                    intOrNull(nearest(hrs, p.timeMs())), intOrNull(nearest(cads, p.timeMs())),
                    altitudeAt(alts, p), null, null, intOrNull(nearest(powers, p.timeMs())), nearestField(postures, p.timeMs(), "ground_contact_time")));
            }
        }
        var summary = new LinkedHashMap<String, Double>();
        if (r.avgHr() != null) summary.put("averageHeartRate", (double) r.avgHr());
        if (r.maxHr() != null) summary.put("maxHeartRate", (double) r.maxHr());
        if (cadence != null) summary.put("averageCadence", (double) cadence);
        if (r.ascentM() != null) summary.put("totalAscentM", r.ascentM());
        if (r.vo2Max() != null) summary.put("vo2Max", r.vo2Max());
        if (r.trainingLoad() != null) summary.put("trainingLoad", r.trainingLoad());
        if (r.steps() != null && r.distanceM() != null && r.steps() > 0)
            summary.put("averageStrideLengthM", Math.round(r.distanceM() / r.steps() * 100) / 100.0);
        if (r.descentM() != null) summary.put("totalDescentM", r.descentM());
        var powerValues = powers.stream().map(p -> firstValue(p)).filter(v -> v != null && v > 0 && v <= 2000).toList();
        if (!powerValues.isEmpty()) summary.put("averagePowerW",
            (double) Math.round(powerValues.stream().mapToDouble(Double::doubleValue).average().orElse(0)));
        else if (r.avgPowerW() != null) summary.put("averagePowerW", (double) Math.round(r.avgPowerW()));
        else {
            // 华为跑步多无功率采样（analog_power 为骑行模拟功率）：有体重时按配速+坡度估算并标注
            Double estimated = estimatePowerW(user, r, samples);
            if (estimated != null) {
                summary.put("averagePowerW", estimated);
                summary.put("averagePowerEstimated", 1.0);
            }
        }
        putPostureAvg(summary, postures, "ground_contact_time", "averageGroundContactTimeMs", 100, 600);
        putPostureAvg(summary, postures, "vertical_oscillation", "averageVerticalOscillationCm", 1, 30);
        putPostureAvg(summary, postures, "vertical_ratio", "averageVerticalRatio", 1, 30);
        putPostureAvg(summary, postures, "gc_time_balance", "averageGroundContactBalance", 30, 70);
        // 概要无累计爬升/下降时由海拔采样计算（1m 滞回抗噪），并回写活动列供列表/横幅显示
        double[] climb = climbFromSamples(samples);
        if (r.ascentM() == null && climb != null) {
            summary.put("totalAscentM", climb[0]);
            activities.update(null, new UpdateWrapper<RunningActivity>()
                .eq("id", activityId).eq("user_id", user)
                .set("total_ascent", BigDecimal.valueOf(climb[0])));
        }
        if (r.descentM() == null && climb != null) summary.put("totalDescentM", climb[1]);
        var laps = buildLaps(r, samples);
        laps.stream().filter(l -> l.distanceM() >= 900 && l.seconds() > 0)
            .mapToDouble(l -> l.seconds() * 1000 / l.distanceM()).min()
            .ifPresent(v -> summary.put("bestKilometerPaceSeconds", v));
        routes.persistExternal(user, activityId, "华为训练营", samples, laps, summary,
            locations.isEmpty() ? "训练营未返回GPS轨迹，已补齐心率/步频/分圈" : null);
    }

    /**
     * 跑步功率估算：Minetti 能耗模型 Cr(坡度) J/kg/m × 速度 × 体重 = 代谢功率，
     * 机械效率约 25% 折算为跑步功率。无体重/无距离时长不估算（前端显示 -）。
     */
    Double estimatePowerW(Long user, HuaweiTrainingCampClient.TcRecord r, List<FitRouteParser.Sample> samples) {
        if (r.distanceM() == null || r.distanceM() <= 0) return null;
        Double weight = null;
        try { weight = jdbc.queryForObject("SELECT weight_kg FROM user_profile WHERE user_id=?", Double.class, user); }
        catch (Exception ignored) { }
        if (weight == null || weight < 20 || weight > 500) return null;
        double total = 0, weightedTime = 0;
        FitRouteParser.Sample prev = null;
        for (var x : samples) {
            if (prev != null && x.distanceM() != null && prev.distanceM() != null) {
                double dd = x.distanceM() - prev.distanceM();
                double dt = (x.timestamp().toEpochMilli() - prev.timestamp().toEpochMilli()) / 1000.0;
                if (dd > 0 && dt > 0) {
                    double speed = dd / dt;
                    double grade = x.altitudeM() != null && prev.altitudeM() != null
                        ? Math.max(-0.45, Math.min(0.45, (x.altitudeM() - prev.altitudeM()) / dd)) : 0;
                    if (speed >= 0.5 && speed <= 8) {
                        total += minettiCost(grade) * speed * weight / 4.0 * dt;
                        weightedTime += dt;
                    }
                }
            }
            prev = x;
        }
        if (weightedTime < 60) {
            long seconds = r.activeSeconds() != null && r.activeSeconds() > 0 ? r.activeSeconds()
                : Math.max(0, (r.endMs() - r.startMs()) / 1000);
            if (seconds <= 0) return null;
            double speed = r.distanceM() / seconds;
            double grade = r.ascentM() != null && r.descentM() != null
                ? Math.max(-0.45, Math.min(0.45, (r.ascentM() - r.descentM()) / r.distanceM())) : 0;
            return (double) Math.round(minettiCost(grade) * speed * weight / 4.0);
        }
        return (double) Math.round(total / weightedTime);
    }
    static double minettiCost(double grade) {
        double i = grade;
        return 155.4 * Math.pow(i, 5) - 30.4 * Math.pow(i, 4) - 43.3 * Math.pow(i, 3)
            + 46.3 * i * i + 19.5 * i + 3.6;
    }
    static List<FitRouteParser.Lap> buildLaps(HuaweiTrainingCampClient.TcRecord r, List<FitRouteParser.Sample> samples) {
        if (samples.isEmpty() || r.distanceM() == null || r.distanceM() <= 0) return List.of();
        List<FitRouteParser.Lap> laps = new ArrayList<>();
        double prevDist = 0; long prevTime = r.startMs();
        int full = (int) Math.floor(r.distanceM() / 1000.0);
        for (int km = 1; km <= full; km++) {
            double target = km * 1000.0;
            long t = timeAt(samples, target, r.endMs());
            laps.add(lap(laps.size() + 1, prevTime, t, target - prevDist, samples, prevDist, target));
            prevDist = target; prevTime = t;
        }
        double tail = r.distanceM() - prevDist;
        if (tail >= 200) laps.add(lap(laps.size() + 1, prevTime, r.endMs(), tail, samples, prevDist, r.distanceM()));
        else if (tail > 0 && !laps.isEmpty()) {
            var last = laps.remove(laps.size() - 1);
            laps.add(lap(last.index(), last.startTime().toEpochMilli(), r.endMs(),
                last.distanceM() + tail, samples, prevDist - last.distanceM(), r.distanceM()));
        }
        return laps;
    }
    private static long timeAt(List<FitRouteParser.Sample> samples, double target, long fallback) {
        double prevD = 0; long prevT = samples.get(0).timestamp().toEpochMilli();
        for (var x : samples) {
            double d = x.distanceM() == null ? prevD : x.distanceM();
            long t = x.timestamp().toEpochMilli();
            if (d >= target) return d == prevD ? t : prevT + Math.round((t - prevT) * (target - prevD) / (d - prevD));
            prevD = d; prevT = t;
        }
        return fallback;
    }
    private static FitRouteParser.Lap lap(int index, long startMs, long endMs, double distM,
                                          List<FitRouteParser.Sample> samples, double fromD, double toD) {
        var inside = samples.stream().filter(x -> x.distanceM() != null && x.distanceM() > fromD && x.distanceM() <= toD + 1).toList();
        var hrs = inside.stream().map(FitRouteParser.Sample::heartRate).filter(Objects::nonNull).toList();
        var cads = inside.stream().map(FitRouteParser.Sample::cadence).filter(Objects::nonNull).toList();
        var pows = inside.stream().map(FitRouteParser.Sample::powerW).filter(Objects::nonNull).toList();
        double ascent = 0, descent = 0; Double prevAlt = null; boolean hasAlt = false;
        for (var x : inside) {
            if (x.altitudeM() == null) continue;
            hasAlt = true;
            if (prevAlt != null) { double d = x.altitudeM() - prevAlt; if (d > 0) ascent += d; else descent -= d; }
            prevAlt = x.altitudeM();
        }
        return new FitRouteParser.Lap(index, Instant.ofEpochMilli(startMs), Instant.ofEpochMilli(endMs),
            distM, (endMs - startMs) / 1000.0, 0,
            hrs.isEmpty() ? null : (int) Math.round(hrs.stream().mapToInt(Integer::intValue).average().orElse(0)),
            hrs.isEmpty() ? null : hrs.stream().mapToInt(Integer::intValue).max().orElse(0),
            cads.isEmpty() ? null : (int) Math.round(cads.stream().mapToInt(Integer::intValue).average().orElse(0)),
            pows.isEmpty() ? null : pows.stream().mapToInt(Integer::intValue).average().orElse(0),
            hasAlt ? Math.round(ascent * 10) / 10.0 : null, hasAlt ? Math.round(descent * 10) / 10.0 : null);
    }
    /**
     * 海拔取值：优先气压海拔序列（instantaneous.altitude，采样可能稀疏故容差放宽到 180 秒），
     * 其次 GPS 点自带 altitude；GPS 海拔常为 0/-1 无效哨兵，不能盖掉真实海拔序列
     * （旧逻辑 getOrDefault 只要 GPS 点带 altitude=0 就整条曲线贴地、海拔图看不到）。
     */
    static Double altitudeAt(List<HuaweiTrainingCampClient.Point> alts, HuaweiTrainingCampClient.Point p) {
        Double series = nearestField(alts, p.timeMs(), "altitude", 180_000);
        if (series != null && series != -1) return series;
        Double gps = p.values().get("altitude");
        return gps == null || gps == -1 ? null : gps;
    }
    /** 由采样海拔算累计爬升/下降（1m 滞回）；无海拔采样返回 null。 */
    static double[] climbFromSamples(List<FitRouteParser.Sample> samples) {
        Double ref = null; double ascent = 0, descent = 0; boolean any = false;
        for (var x : samples) {
            if (x.altitudeM() == null) continue;
            any = true;
            if (ref == null) { ref = x.altitudeM(); continue; }
            double diff = x.altitudeM() - ref;
            if (diff >= 1) { ascent += diff; ref = x.altitudeM(); }
            else if (diff <= -1) { descent += -diff; ref = x.altitudeM(); }
        }
        return any ? new double[]{Math.round(ascent * 10) / 10.0, Math.round(descent * 10) / 10.0} : null;
    }
    private static Double nearest(List<HuaweiTrainingCampClient.Point> points, long timeMs) {
        Double best = null; long bestDiff = Long.MAX_VALUE;
        for (var p : points) {
            long diff = Math.abs(p.timeMs() - timeMs);
            if (diff < bestDiff) { bestDiff = diff; best = firstValue(p); }
            if (p.timeMs() > timeMs && diff > bestDiff) break;
        }
        return bestDiff <= 30_000 ? best : null;
    }
    private static Double nearestField(List<HuaweiTrainingCampClient.Point> points, long timeMs, String field) {
        return nearestField(points, timeMs, field, 60_000);
    }
    private static Double nearestField(List<HuaweiTrainingCampClient.Point> points, long timeMs, String field, long toleranceMs) {
        Double best = null; long bestDiff = Long.MAX_VALUE;
        for (var p : points) {
            Double v = p.values().get(field); if (v == null) continue;
            long diff = Math.abs(p.timeMs() - timeMs);
            if (diff < bestDiff) { bestDiff = diff; best = v; }
        }
        return bestDiff <= toleranceMs ? best : null;
    }
    private static void putPostureAvg(Map<String, Double> summary, List<HuaweiTrainingCampClient.Point> postures,
                                      String field, String key, double min, double max) {
        var values = postures.stream().map(p -> p.values().get(field))
            .filter(v -> v != null && v >= min && v <= max).toList();
        if (!values.isEmpty()) summary.put(key,
            Math.round(values.stream().mapToDouble(Double::doubleValue).average().orElse(0) * 10) / 10.0);
    }
    private static Integer intOrNull(Double v) { return v == null ? null : (int) Math.round(v); }
    private static double haversine(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1), dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6371000 * 2 * Math.asin(Math.sqrt(a));
    }
}
