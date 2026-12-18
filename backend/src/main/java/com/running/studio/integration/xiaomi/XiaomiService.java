package com.running.studio.integration.xiaomi;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.common.ApiException;
import com.running.studio.device.entity.DeviceAuthorization;
import com.running.studio.device.entity.ProviderSyncLog;
import com.running.studio.device.mapper.DeviceAuthorizationMapper;
import com.running.studio.device.mapper.ProviderSyncLogMapper;
import com.running.studio.device.service.DeviceService;
import com.running.studio.security.CredentialCipher;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import org.springframework.stereotype.Service;

/**
 * 小米运动健康实验同步：扫码登录会话、凭证加密保存、运动记录拉取入库。
 * 非官方协议，失败只影响本来源，不拖垮其他来源；token 失效提示重新扫码。
 */
@Service
public class XiaomiService {
    public static final String PROVIDER = "XIAOMI";
    private final DeviceService devices;
    private final DeviceAuthorizationMapper authorizations;
    private final ProviderSyncLogMapper logs;
    private final RunningActivityMapper activities;
    private final CredentialCipher cipher;
    private final XiaomiClient client;
    private final ObjectMapper json;
    private final java.util.concurrent.ExecutorService pollers = Executors.newCachedThreadPool(r -> {
        var t = new Thread(r, "xiaomi-qr-poll"); t.setDaemon(true); return t;
    });
    private final Map<String, QrState> qrStates = new ConcurrentHashMap<>();

    private static class QrState {
        volatile String status = "WAITING"; // WAITING / AUTHORIZED / FAILED
        volatile String message = "等待扫码确认";
        final long expiresAt = System.currentTimeMillis() + 300_000;
    }

    public XiaomiService(DeviceService devices, DeviceAuthorizationMapper authorizations,
                         ProviderSyncLogMapper logs, RunningActivityMapper activities,
                         CredentialCipher cipher, XiaomiClient client, ObjectMapper json) {
        this.devices = devices; this.authorizations = authorizations; this.logs = logs;
        this.activities = activities; this.cipher = cipher; this.client = client; this.json = json;
    }

    private void requireXiaomi(Long user, Long deviceId) {
        var device = devices.owned(user, deviceId, false);
        if (!PROVIDER.equals(device.getProviderCode())) throw new ApiException(400, "该数据来源不是小米运动健康");
    }

    /** 发起扫码登录：返回二维码内容，后端后台长轮询等待确认。 */
    public Map<String, Object> startQr(Long user, Long deviceId) {
        requireXiaomi(user, deviceId);
        cipher.requireConfigured();
        var challenge = client.requestQr();
        String sessionId = UUID.randomUUID().toString();
        var state = new QrState();
        qrStates.entrySet().removeIf(e -> e.getValue().expiresAt < System.currentTimeMillis());
        qrStates.put(sessionId, state);
        pollers.submit(() -> {
            try {
                var session = client.pollQr(challenge);
                saveSession(user, deviceId, session);
                state.status = "AUTHORIZED";
                state.message = "扫码登录成功，可以同步运动记录了";
            } catch (Exception e) {
                state.status = "FAILED";
                state.message = e instanceof ApiException api ? api.getMessage() : "扫码登录失败，请重试";
            }
        });
        return Map.of("sessionId", sessionId, "qr", challenge.qrPayload(), "loginUrl", challenge.loginUrl(),
            "status", "WAITING", "message", "请用小米账号扫码确认（手机设置→小米账号扫一扫，或米家/小米商城扫码）");
    }

    public Map<String, Object> qrStatus(Long user, Long deviceId, String sessionId) {
        requireXiaomi(user, deviceId);
        var state = qrStates.get(sessionId);
        if (state == null || state.expiresAt < System.currentTimeMillis())
            return Map.of("status", "EXPIRED", "message", "二维码已过期，请重新生成");
        return Map.of("status", state.status, "message", state.message);
    }

    private DeviceAuthorization authRow(Long user, Long deviceId) {
        var auth = authorizations.selectOne(new QueryWrapper<DeviceAuthorization>()
            .eq("user_id", user).eq("device_config_id", deviceId));
        if (auth == null) {
            auth = new DeviceAuthorization();
            auth.setDeviceConfigId(deviceId); auth.setUserId(user); auth.setProviderCode(PROVIDER);
            auth.setAuthorizationStatus("NOT_AUTHORIZED");
            auth.setCreatedAt(DeviceService.now()); auth.setUpdatedAt(auth.getCreatedAt());
            authorizations.insert(auth);
        }
        return auth;
    }

    /** 会话凭证加密保存：access 槽存服务会话 JSON，refresh 槽存 passToken，均不回传前端。 */
    private void saveSession(Long user, Long deviceId, XiaomiClient.Session session) {
        try {
            var payload = new LinkedHashMap<String, String>();
            payload.put("userId", session.userId());
            payload.put("cUserId", session.cUserId());
            payload.put("serviceToken", session.serviceToken());
            payload.put("ssecurity", session.ssecurity());
            payload.put("deviceId", session.deviceId() == null ? "" : session.deviceId());
            var auth = authRow(user, deviceId);
            auth.setAccessTokenCiphertext(cipher.encrypt(json.writeValueAsString(payload), user, deviceId, PROVIDER));
            auth.setRefreshTokenCiphertext(cipher.encrypt(session.passToken(), user, deviceId, PROVIDER));
            auth.setKeyId(cipher.keyId());
            auth.setCryptoVersion(1);
            auth.setPlatformAccountId(session.userId());
            auth.setAccountLabel("小米账号 " + session.userId());
            auth.setAuthorizationStatus("AUTHORIZED");
            auth.setExpiresAt(null);
            auth.setUpdatedAt(DeviceService.now());
            authorizations.updateById(auth);
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(503, "小米凭证保存失败"); }
    }

    private XiaomiClient.Session loadSession(Long user, Long deviceId) {
        var auth = authorizations.selectOne(new QueryWrapper<DeviceAuthorization>()
            .eq("user_id", user).eq("device_config_id", deviceId));
        if (auth == null || auth.getAccessTokenCiphertext() == null)
            throw new ApiException(409, "尚未扫码登录小米账号，请先扫码连接");
        try {
            var node = json.readTree(cipher.decrypt(auth.getAccessTokenCiphertext(), user, deviceId, PROVIDER));
            String passToken = auth.getRefreshTokenCiphertext() == null ? ""
                : cipher.decrypt(auth.getRefreshTokenCiphertext(), user, deviceId, PROVIDER);
            return new XiaomiClient.Session(node.path("userId").asText(), node.path("cUserId").asText(),
                node.path("serviceToken").asText(), node.path("ssecurity").asText(),
                passToken, node.path("deviceId").asText(""));
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(409, "小米凭证已损坏，请重新扫码"); }
    }

    private void markExpired(Long user, Long deviceId) {
        var auth = authorizations.selectOne(new QueryWrapper<DeviceAuthorization>()
            .eq("user_id", user).eq("device_config_id", deviceId));
        if (auth != null) {
            auth.setAuthorizationStatus("EXPIRED");
            auth.setUpdatedAt(DeviceService.now());
            authorizations.updateById(auth);
        }
    }

    public Map<String, Object> status(Long user, Long deviceId) {
        requireXiaomi(user, deviceId);
        var view = devices.authorization(user, deviceId);
        return Map.of("authorizationStatus", view.status(),
            "accountLabel", view.accountLabel() == null ? "" : view.accountLabel(),
            "hasCredentials", view.hasCredentials());
    }

    /**
     * 按同步范围拉取（默认最近 90 天，全部=近 3 年，最新 N 条按开始时间截断；180 天分窗）
     * 并去重入库；已存在记录只补空字段，软删除记录重新同步时恢复。
     * 401 先用 passToken 续期重试一次，仍失败提示重新扫码。
     */
    public Map<String, Object> sync(Long user, Long deviceId, com.running.studio.integration.SyncScope scopeInput) {
        var scope = com.running.studio.integration.SyncScope.normalized(scopeInput);
        requireXiaomi(user, deviceId);
        var device = devices.owned(user, deviceId, false);
        var log = new ProviderSyncLog();
        log.setDeviceConfigId(deviceId); log.setUserId(user); log.setProviderCode(PROVIDER);
        log.setDeviceNameSnapshot(device.getDisplayName());
        log.setOperationKind("ACTIVITY_SYNC");
        log.setRequestId(UUID.randomUUID().toString());
        log.setIdempotencyKey("xiaomi-" + log.getRequestId());
        log.setTriggerType("MANUAL");
        log.setStatus("RUNNING");
        log.setStartedAt(DeviceService.now());
        logs.insert(log);
        try {
            var session = loadSession(user, deviceId);
            long end = Instant.now().getEpochSecond();
            long start = (scope.isAll() || scope.hasLimit())
                ? end - 3L * 365 * 24 * 3600
                : end - (long) scope.daysOrDefault() * 24 * 3600;
            int received = 0, created = 0, existing = 0;
            java.util.List<JsonNode> allRows = new java.util.ArrayList<>();
            boolean renewed = false;
            for (long windowStart = start; windowStart < end; windowStart += 180L * 24 * 3600) {
                long windowEnd = Math.min(end, windowStart + 180L * 24 * 3600);
                java.util.List<JsonNode> rows;
                try {
                    rows = client.fetchSportRecords(session, windowStart, windowEnd);
                } catch (XiaomiClient.AuthExpired e) {
                    if (renewed) throw e;
                    renewed = true;
                    session = client.renew(session);
                    saveSession(user, deviceId, session);
                    rows = client.fetchSportRecords(session, windowStart, windowEnd);
                }
                allRows.addAll(rows);
            }
            allRows.sort((a, b) -> Long.compare(b.path("start_time").asLong(0), a.path("start_time").asLong(0)));
            if (scope.hasLimit() && allRows.size() > scope.limit()) allRows = allRows.subList(0, scope.limit());
            for (var row : allRows) {
                received++;
                int r = upsert(user, deviceId, row);
                if (r > 0) created++; else if (r == 0) existing++;
            }
            log.setStatus("SUCCEEDED"); log.setEndedAt(DeviceService.now());
            log.setTotalCount(received); log.setSuccessCount(created + existing); log.setFailureCount(0);
            log.setErrorMessage("小米同步完成（" + scope.label() + "）：拉取 " + received + " 条，新增/恢复 " + created + " 条，已存在 " + existing + " 条");
            logs.updateById(log);
            return Map.of("received", received, "created", created, "existing", existing,
                "message", log.getErrorMessage());
        } catch (XiaomiClient.AuthExpired e) {
            markExpired(user, deviceId);
            failLog(log, "小米登录已失效，请重新扫码后再同步");
            throw new ApiException(409, "小米登录已失效，请重新扫码后再同步");
        } catch (ApiException e) {
            failLog(log, e.getMessage());
            throw e;
        }
    }

    private void failLog(ProviderSyncLog log, String message) {
        log.setStatus("FAILED"); log.setEndedAt(DeviceService.now());
        log.setErrorMessage(message == null ? "小米同步失败" : message.substring(0, Math.min(500, message.length())));
        logs.updateById(log);
    }

    /** 返回 1=新增/恢复，0=已存在，-1=跳过。 */
    private int upsert(Long user, Long deviceId, JsonNode v) {
        long start = v.path("start_time").asLong(0);
        if (start <= 0) return -1;
        int sportCode = v.path("sport_type").asInt(0);
        String externalId = "mi-" + start + "-" + sportCode;
        String sportType = switch (sportCode) {
            case 1 -> "OUTDOOR_RUN";
            case 6 -> "CYCLING";
            case 308 -> "STRENGTH";
            default -> "OTHER";
        };
        String name = switch (sportType) {
            case "OUTDOOR_RUN" -> "户外跑步";
            case "CYCLING" -> "骑行";
            case "STRENGTH" -> "力量训练";
            default -> "运动记录";
        };
        Integer duration = positiveInt(v, "duration");
        BigDecimal distance = positiveDecimal(v, "distance");
        Integer avgHr = positiveInt(v, "avg_hrm");
        Integer maxHr = positiveInt(v, "max_hrm");
        Integer cadence = positiveInt(v, "avg_cadence");
        if (cadence == null) cadence = positiveInt(v, "cadence");
        BigDecimal calories = positiveDecimal(v, "calories");
        var prior = activities.selectOne(new QueryWrapper<RunningActivity>()
            .eq("user_id", user).eq("provider_code", PROVIDER).eq("external_activity_id", externalId));
        if (prior != null && Boolean.TRUE.equals(prior.getDeleted())) {
            activities.update(null, new UpdateWrapper<RunningActivity>()
                .eq("id", prior.getId()).eq("user_id", user)
                .set("deleted", false).set("deleted_at", null).set("device_config_id", deviceId)
                .set("external_sport_type", sportCode).set("sport_type", sportType).set("activity_name", name)
                .set("distance_m", distance).set("duration_s", duration)
                .set("average_heart_rate", avgHr).set("max_heart_rate", maxHr)
                .set("average_cadence", cadence).set("calories", calories)
                .setSql("version=version+1").set("updated_at", DeviceService.now()));
            return 1;
        }
        if (prior != null) return 0;
        var row = new RunningActivity();
        row.setUserId(user); row.setProviderCode(PROVIDER); row.setExternalActivityId(externalId);
        row.setDeviceConfigId(deviceId); row.setExternalSportType(sportCode);
        row.setSportType(sportType); row.setActivityName(name);
        row.setStartTime(LocalDateTime.ofInstant(Instant.ofEpochSecond(start), ZoneOffset.UTC));
        row.setDistanceM(distance); row.setDurationS(duration);
        row.setAverageHeartRate(avgHr); row.setMaxHeartRate(maxHr);
        row.setAverageCadence(cadence); row.setCalories(calories);
        row.setRouteStatus("NOT_FETCHED");
        row.setVersion(0); row.setDeleted(false);
        row.setCreatedAt(DeviceService.now()); row.setUpdatedAt(row.getCreatedAt());
        activities.insert(row);
        return 1;
    }

    private static Integer positiveInt(JsonNode v, String field) {
        long n = v.path(field).asLong(0);
        return n > 0 && n <= Integer.MAX_VALUE ? (int) n : null;
    }
    private static BigDecimal positiveDecimal(JsonNode v, String field) {
        double n = v.path(field).asDouble(0);
        return n > 0 ? BigDecimal.valueOf(n) : null;
    }
}
