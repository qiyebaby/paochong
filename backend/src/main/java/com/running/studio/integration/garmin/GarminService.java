package com.running.studio.integration.garmin;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.common.ApiException;
import com.running.studio.device.entity.DeviceAuthorization;
import com.running.studio.device.entity.ProviderSyncLog;
import com.running.studio.device.mapper.DeviceAuthorizationMapper;
import com.running.studio.device.mapper.ProviderSyncLogMapper;
import com.running.studio.device.service.DeviceService;
import com.running.studio.security.CredentialCipher;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * 佳明 Personal API 同步：密钥加密保存、24h token 内存缓存、活动列表去重入库、
 * 新活动下载 FIT 解析轨迹/采样/分圈。key 过期或区域不对给出明确提示。
 */
@Service
public class GarminService {
    public static final String PROVIDER = "GARMIN";
    private final DeviceService devices;
    private final DeviceAuthorizationMapper authorizations;
    private final ProviderSyncLogMapper logs;
    private final RunningActivityMapper activities;
    private final CredentialCipher cipher;
    private final GarminClient client;
    private final ActivityRouteService routes;
    private final ObjectMapper json;
    private record CachedToken(String token, long expiresAt) {}
    private final Map<Long, CachedToken> tokenCache = new ConcurrentHashMap<>();

    public GarminService(DeviceService devices, DeviceAuthorizationMapper authorizations,
                         ProviderSyncLogMapper logs, RunningActivityMapper activities,
                         CredentialCipher cipher, GarminClient client,
                         ActivityRouteService routes, ObjectMapper json) {
        this.devices = devices; this.authorizations = authorizations; this.logs = logs;
        this.activities = activities; this.cipher = cipher; this.client = client;
        this.routes = routes; this.json = json;
    }

    private void requireGarmin(Long user, Long deviceId) {
        var device = devices.owned(user, deviceId, false);
        if (!PROVIDER.equals(device.getProviderCode())) throw new ApiException(400, "该数据来源不是佳明");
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

    /** 验证 key 后加密保存（key+区域），不回传前端。 */
    public Map<String, Object> connect(Long user, Long deviceId, String apiKey, String region) {
        requireGarmin(user, deviceId);
        cipher.requireConfigured();
        String normalized = GarminClient.normalizeRegion(region);
        try {
            client.exchangeToken(normalized, apiKey);
        } catch (GarminClient.AuthFailed e) {
            throw new ApiException(400, e.getMessage());
        }
        try {
            var payload = new LinkedHashMap<String, String>();
            payload.put("apiKey", apiKey.trim());
            payload.put("region", normalized);
            var auth = authRow(user, deviceId);
            auth.setAccessTokenCiphertext(cipher.encrypt(json.writeValueAsString(payload), user, deviceId, PROVIDER));
            auth.setKeyId(cipher.keyId());
            auth.setCryptoVersion(1);
            auth.setAccountLabel("佳明 Personal API（" + ("CN".equals(normalized) ? "中国区" : "全球") + "）");
            auth.setAuthorizationStatus("AUTHORIZED");
            auth.setUpdatedAt(DeviceService.now());
            authorizations.updateById(auth);
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(503, "佳明密钥保存失败"); }
        tokenCache.remove(deviceId);
        return Map.of("ok", true, "region", normalized,
            "message", "佳明密钥验证成功并已加密保存。密钥有有效期（最长 365 天），到期后需在佳明网页版重新创建并更新。现在可以同步运动记录了。");
    }

    public Map<String, Object> status(Long user, Long deviceId) {
        requireGarmin(user, deviceId);
        var view = devices.authorization(user, deviceId);
        String region = "";
        try { region = loadCredential(user, deviceId)[1]; } catch (Exception ignored) {}
        return Map.of("authorizationStatus", view.status(),
            "accountLabel", view.accountLabel() == null ? "" : view.accountLabel(),
            "hasCredentials", view.hasCredentials(), "region", region);
    }

    private String[] loadCredential(Long user, Long deviceId) {
        var auth = authorizations.selectOne(new QueryWrapper<DeviceAuthorization>()
            .eq("user_id", user).eq("device_config_id", deviceId));
        if (auth == null || auth.getAccessTokenCiphertext() == null)
            throw new ApiException(409, "尚未保存佳明密钥，请先粘贴密钥完成连接");
        try {
            var node = json.readTree(cipher.decrypt(auth.getAccessTokenCiphertext(), user, deviceId, PROVIDER));
            return new String[]{node.path("apiKey").asText(), GarminClient.normalizeRegion(node.path("region").asText("CN"))};
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(409, "佳明凭证已损坏，请重新粘贴密钥"); }
    }

    private String token(Long user, Long deviceId, String[] credential, boolean forceRefresh) {
        var cached = tokenCache.get(deviceId);
        if (!forceRefresh && cached != null && cached.expiresAt() > System.currentTimeMillis())
            return cached.token();
        String token = client.exchangeToken(credential[1], credential[0]);
        // token 24h，提前 1 小时刷新
        tokenCache.put(deviceId, new CachedToken(token, System.currentTimeMillis() + 23L * 3600 * 1000));
        return token;
    }

    private void markExpired(Long user, Long deviceId) {
        var auth = authorizations.selectOne(new QueryWrapper<DeviceAuthorization>()
            .eq("user_id", user).eq("device_config_id", deviceId));
        if (auth != null) {
            auth.setAuthorizationStatus("EXPIRED");
            auth.setUpdatedAt(DeviceService.now());
            authorizations.updateById(auth);
        }
        tokenCache.remove(deviceId);
    }

    /** 一次性拉近 3 年活动去重入库；新/恢复活动下载 FIT 补轨迹采样，单条失败不拖整批。 */
    public Map<String, Object> sync(Long user, Long deviceId, com.running.studio.integration.SyncScope scope) {
        requireGarmin(user, deviceId);
        var device = devices.owned(user, deviceId, false);
        var log = new ProviderSyncLog();
        log.setDeviceConfigId(deviceId); log.setUserId(user); log.setProviderCode(PROVIDER);
        log.setDeviceNameSnapshot(device.getDisplayName());
        log.setOperationKind("ACTIVITY_SYNC");
        log.setRequestId(UUID.randomUUID().toString());
        log.setIdempotencyKey("garmin-" + log.getRequestId());
        log.setTriggerType("MANUAL");
        log.setStatus("RUNNING");
        log.setStartedAt(DeviceService.now());
        logs.insert(log);
        try {
            String[] credential = loadCredential(user, deviceId);
            String region = credential[1];
            String end = LocalDate.now().toString();
            String start = LocalDate.now().minusDays(scope==null?1095:scope.daysOr(1095)).toString();
            java.util.List<JsonNode> rows;
            try {
                rows = client.searchActivities(region, token(user, deviceId, credential, false), start, end, scope==null?5000:scope.limitOr(5000));
            } catch (GarminClient.AuthFailed e) {
                // token 可能提前失效，强制换新重试一次
                rows = client.searchActivities(region, token(user, deviceId, credential, true), start, end, scope==null?5000:scope.limitOr(5000));
            }
            int received = 0, created = 0, existing = 0, fitOk = 0, fitFail = 0;
            String token = token(user, deviceId, credential, false);
            for (var row : rows) {
                received++;
                long[] result = upsert(user, deviceId, row);
                if (result[0] > 0) {
                    created++;
                    try {
                        byte[] fit = client.downloadFit(region, token, row.path("activityId").asText());
                        if (fit != null && fit.length > 0) { routes.persistFit(user, result[1], fit); fitOk++; }
                    } catch (GarminClient.AuthFailed e) { throw e; }
                    catch (Exception e) { fitFail++; }
                } else if (result[0] == 0) existing++;
            }
            log.setStatus("SUCCEEDED"); log.setEndedAt(DeviceService.now());
            log.setTotalCount(received); log.setSuccessCount(created + existing); log.setFailureCount(fitFail);
            log.setErrorMessage("佳明同步完成：拉取 " + received + " 条，新增/恢复 " + created
                + " 条，已存在 " + existing + " 条，FIT 轨迹补齐 " + fitOk + " 条"
                + (fitFail > 0 ? "，FIT 失败 " + fitFail + " 条（下次同步重试）" : ""));
            logs.updateById(log);
            return Map.of("received", received, "created", created, "existing", existing,
                "fitOk", fitOk, "fitFail", fitFail, "message", log.getErrorMessage());
        } catch (GarminClient.AuthFailed e) {
            markExpired(user, deviceId);
            failLog(log, e.getMessage());
            throw new ApiException(409, e.getMessage());
        } catch (ApiException e) {
            failLog(log, e.getMessage());
            throw e;
        }
    }

    private void failLog(ProviderSyncLog log, String message) {
        log.setStatus("FAILED"); log.setEndedAt(DeviceService.now());
        log.setErrorMessage(message == null ? "佳明同步失败" : message.substring(0, Math.min(500, message.length())));
        logs.updateById(log);
    }

    /** 返回 [1=新增/恢复 0=已存在 -1=跳过, activityId]。 */
    private long[] upsert(Long user, Long deviceId, JsonNode v) {
        String externalId = v.path("activityId").asText("");
        if (externalId.isEmpty()) return new long[]{-1, 0};
        String typeKey = v.path("activityType").path("typeKey").asText("");
        int typeId = v.path("activityType").path("typeId").asInt(0);
        String sportType = switch (typeKey) {
            case "running", "track_running", "street_running" -> "OUTDOOR_RUN";
            case "treadmill_running", "indoor_running" -> "INDOOR_RUN";
            case "trail_running" -> "TRAIL_RUN";
            case "cycling", "road_biking", "mountain_biking", "indoor_cycling", "virtual_ride" -> "CYCLING";
            case "strength_training" -> "STRENGTH";
            case "walking", "hiking", "casual_walking" -> "WALKING";
            case "swimming", "lap_swimming", "open_water_swimming" -> "SWIMMING";
            default -> typeKey.contains("running") ? "OUTDOOR_RUN" : "OTHER";
        };
        String name = v.path("activityName").asText("");
        if (name.isBlank()) name = "佳明运动记录";
        LocalDateTime startTime = parseGmt(v.path("startTimeGMT").asText(""));
        if (startTime == null) startTime = parseGmt(v.path("startTimeLocal").asText(""));
        if (startTime == null) return new long[]{-1, 0};
        BigDecimal distance = positiveDecimal(v, "distance");
        Integer duration = positiveInt(v, "duration");
        Integer moving = positiveInt(v, "movingDuration");
        Integer avgHr = positiveInt(v, "averageHR");
        Integer maxHr = positiveInt(v, "maxHR");
        Integer cadence = positiveInt(v, "averageRunningCadenceInStepsPerMinute");
        if (cadence == null) cadence = positiveInt(v, "averageBikingCadenceInRevPerMinute");
        BigDecimal ascent = positiveDecimal(v, "elevationGain");
        BigDecimal calories = positiveDecimal(v, "calories");
        BigDecimal vo2 = positiveDecimal(v, "vO2MaxValue");
        BigDecimal load = positiveDecimal(v, "activityTrainingLoad");

        var prior = activities.selectOne(new QueryWrapper<RunningActivity>()
            .eq("user_id", user).eq("provider_code", PROVIDER).eq("external_activity_id", externalId));
        if (prior != null && Boolean.TRUE.equals(prior.getDeleted())) {
            activities.update(null, new UpdateWrapper<RunningActivity>()
                .eq("id", prior.getId()).eq("user_id", user)
                .set("deleted", false).set("deleted_at", null).set("device_config_id", deviceId)
                .set("external_sport_type", typeId).set("sport_type", sportType).set("activity_name", name)
                .set("start_time", startTime).set("distance_m", distance).set("duration_s", duration)
                .set("moving_duration_s", moving).set("average_heart_rate", avgHr).set("max_heart_rate", maxHr)
                .set("average_cadence", cadence).set("total_ascent", ascent).set("calories", calories)
                .set("vo2max", vo2).set("training_load_value", load)
                .setSql("version=version+1").set("updated_at", DeviceService.now()));
            return new long[]{1, prior.getId()};
        }
        if (prior != null) return new long[]{0, prior.getId()};
        var row = new RunningActivity();
        row.setUserId(user); row.setProviderCode(PROVIDER); row.setExternalActivityId(externalId);
        row.setDeviceConfigId(deviceId); row.setExternalSportType(typeId);
        row.setSportType(sportType); row.setActivityName(name);
        row.setStartTime(startTime);
        row.setDistanceM(distance); row.setDurationS(duration); row.setMovingDurationS(moving);
        row.setAverageHeartRate(avgHr); row.setMaxHeartRate(maxHr);
        row.setAverageCadence(cadence); row.setTotalAscent(ascent); row.setCalories(calories);
        row.setVo2max(vo2); row.setTrainingLoadValue(load);
        row.setRouteStatus("NOT_FETCHED");
        row.setVersion(0); row.setDeleted(false);
        row.setCreatedAt(DeviceService.now()); row.setUpdatedAt(row.getCreatedAt());
        activities.insert(row);
        return new long[]{1, row.getId()};
    }

    private static final DateTimeFormatter GMT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static LocalDateTime parseGmt(String text) {
        if (text == null || text.isBlank()) return null;
        try { return LocalDateTime.parse(text.trim(), GMT_FMT); }
        catch (Exception e) {
            try { return LocalDateTime.ofInstant(java.time.Instant.parse(text.trim()), ZoneOffset.UTC); }
            catch (Exception ignored) { return null; }
        }
    }
    private static Integer positiveInt(JsonNode v, String field) {
        double n = v.path(field).asDouble(0);
        return n > 0 ? (int) Math.round(n) : null;
    }
    private static BigDecimal positiveDecimal(JsonNode v, String field) {
        double n = v.path(field).asDouble(0);
        return n > 0 ? BigDecimal.valueOf(n) : null;
    }
}
