package com.running.studio.integration.garmin;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.activity.TrainingLabelDeriver;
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
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * 佳明 Personal API 同步：密钥加密保存、24h token 内存缓存、活动列表去重入库、
 * 新旧活动补齐指标及 FIT 轨迹/采样/分圈。key 过期或区域不对给出明确提示。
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
    private final GarminSummaryMapper summaryMapper;
    private final GarminDetailService details;
    private final com.running.studio.activity.service.ActivityHardDelete hardDelete;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private record CachedToken(String token, long expiresAt) {}
    private final Map<Long, CachedToken> tokenCache = new ConcurrentHashMap<>();

    public GarminService(DeviceService devices, DeviceAuthorizationMapper authorizations,
                         ProviderSyncLogMapper logs, RunningActivityMapper activities,
                         CredentialCipher cipher, GarminClient client,
                         ActivityRouteService routes, ObjectMapper json,
                         GarminSummaryMapper summaryMapper, GarminDetailService details,
                         com.running.studio.activity.service.ActivityHardDelete hardDelete,
                         org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.devices = devices; this.authorizations = authorizations; this.logs = logs;
        this.activities = activities; this.cipher = cipher; this.client = client;
        this.routes = routes; this.json = json; this.summaryMapper = summaryMapper; this.details = details; this.hardDelete = hardDelete; this.jdbc = jdbc;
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
            auth.setAccountLabel("佳明 Personal API（" + ("CN".equals(normalized) ? "佳明中国" : "佳明国际") + "）");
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

    /** 拉近 3 年活动去重入库；已有活动更新缺失指标并重试 FIT，单条失败不拖整批。 */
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
            var effectiveScope = com.running.studio.integration.SyncScope.normalized(scope);
            String start = (effectiveScope.isAll() || effectiveScope.hasLimit() ? LocalDate.now().minusYears(3) : LocalDate.now().minusDays(effectiveScope.daysOrDefault())).toString();
            java.util.List<JsonNode> rows;
            try {
                rows = client.searchActivities(region, token(user, deviceId, credential, false), start, end, 5000);
            } catch (GarminClient.AuthFailed e) {
                // token 可能提前失效，强制换新重试一次
                rows = client.searchActivities(region, token(user, deviceId, credential, true), start, end, 5000);
            }
            if (effectiveScope.hasLimit() && rows.size() > effectiveScope.limit()) rows = rows.subList(0, effectiveScope.limit());
            int received = 0, created = 0, existing = 0, updated = 0, fitOk = 0, fitFail = 0, fitUnavailable = 0, trackPending = 0, failed = 0;
            String firstFitError = null;
            String token = token(user, deviceId, credential, false);
            for (var row : rows) {
                received++;
                try {
                    var result = upsert(user, deviceId, row);
                    if (result == null) { failed++; continue; }
                    if (result.created()) created++; else existing++;
                    details.save(user, result.id(), row);
                    boolean changed = result.updated();
                    try {
                        boolean local = false;
                        try { local = routes.restoreLocalFit(user, result.id()); }
                        catch (ApiException ignored) { /* A damaged local cache can be repaired from the provider. */ }
                        if (!local) {
                            byte[] fit;
                            try { fit = client.downloadFit(region, token, row.path("activityId").asText()); }
                            catch (GarminClient.AuthFailed expired) {
                                token = token(user, deviceId, credential, true);
                                fit = client.downloadFit(region, token, row.path("activityId").asText());
                            }
                            if (fit != null && fit.length > 0) routes.persistFit(user, result.id(), fit);
                            else fitUnavailable++;
                        }
                        // 与列表实际轨迹对账：只有轨迹 AVAILABLE 才算补齐，其余计轨迹待获取
                        if ("AVAILABLE".equals(routes.get(user, result.id()).status())) fitOk++; else trackPending++;
                        changed |= enrich(user, result.id(), details.get(user, result.id()).summary());
                    } catch (GarminClient.AuthFailed e) { throw e; }
                    catch (Exception e) { fitFail++; trackPending++; if (firstFitError == null) firstFitError = e.getMessage(); }
                    if (!result.created() && changed) updated++;
                } catch (GarminClient.AuthFailed e) { throw e; }
                catch (Exception e) { failed++; }
            }
            String status = failed > 0 || fitFail > 0 ? "PARTIAL" : "SUCCEEDED";
            // provider_sync_log has a fixed status CHECK; partial outcomes retain explicit counters/messages.
            log.setStatus("PARTIAL".equals(status) ? "FAILED" : "SUCCEEDED"); log.setEndedAt(DeviceService.now());
            log.setTotalCount(received); log.setSuccessCount(received - failed); log.setFailureCount(failed + fitFail);
            // 简洁结果：只列非零项，失败保留原因
            StringBuilder msg = new StringBuilder("佳明同步完成：");
            msg.append(created > 0 ? "新增 " + created + " 条" : "没有新记录");
            if (fitOk > 0) msg.append("，轨迹已补齐 ").append(fitOk).append(" 条");
            if (existing > 0) msg.append("，已存在跳过 ").append(existing).append(" 条");
            if (updated > 0) msg.append("，更新指标 ").append(updated).append(" 条");
            if (trackPending > 0) msg.append("，轨迹待获取 ").append(trackPending).append(" 条");
            if (fitUnavailable > 0) msg.append("（暂未提供 FIT ").append(fitUnavailable).append(" 条）");
            if (fitFail > 0) msg.append("，补齐失败 ").append(fitFail).append(" 条：").append(firstFitError).append("，下次同步重试");
            if (failed > 0) msg.append("，处理失败 ").append(failed).append(" 条，下次同步重试");
            log.setErrorMessage(msg.toString());
            logs.updateById(log);
            return Map.ofEntries(Map.entry("received", received), Map.entry("created", created), Map.entry("existing", existing), Map.entry("updated", updated),
                Map.entry("fitOk", fitOk), Map.entry("trackPending", trackPending), Map.entry("fitFail", fitFail), Map.entry("fitUnavailable", fitUnavailable), Map.entry("failed", failed),
                Map.entry("status", status), Map.entry("message", log.getErrorMessage()));
        } catch (GarminClient.AuthFailed e) {
            markExpired(user, deviceId);
            failLog(log, e.getMessage());
            throw new ApiException(409, e.getMessage());
        } catch (ApiException e) {
            failLog(log, e.getMessage());
            throw e;
        } catch (Exception e) {
            failLog(log, "佳明同步暂时失败，请稍后重试");
            throw new ApiException(503, "佳明同步暂时失败，请稍后重试");
        }
    }

    private void failLog(ProviderSyncLog log, String message) {
        log.setStatus("FAILED"); log.setEndedAt(DeviceService.now());
        log.setErrorMessage(message == null ? "佳明同步失败" : message.substring(0, Math.min(500, message.length())));
        logs.updateById(log);
    }

    private record Upsert(Long id, boolean created, boolean updated) {}
    private Upsert upsert(Long user, Long deviceId, JsonNode v) {
        String externalId = v.path("activityId").asText("");
        if (externalId.isBlank()) return null;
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
        if (name.length() > 100) name = name.substring(0, 100);
        LocalDateTime startTime = parseGmt(v.path("startTimeGMT").asText(""));
        if (startTime == null) startTime = parseGmt(v.path("startTimeLocal").asText(""));
        var prior = activities.selectOne(new QueryWrapper<RunningActivity>()
            .eq("user_id", user).eq("provider_code", PROVIDER).eq("external_activity_id", externalId));
        // 旧版软删除残留行先彻底删除，再按新记录入库
        if (prior != null && Boolean.TRUE.equals(prior.getDeleted())) { hardDelete.delete(user, prior.getId()); prior = null; }
        if (startTime == null && prior == null) return null;
        var summary = summaryMapper.summary(v);
        if (prior != null) {
            var update = new UpdateWrapper<RunningActivity>().eq("id", prior.getId()).eq("user_id", user).eq("version", prior.getVersion());
            boolean changed = patchMetrics(prior, summary, update);
            changed |= patchTraining(user, prior, v, summary, update);
            if (!Objects.equals(prior.getDeviceConfigId(), deviceId)) { update.set("device_config_id", deviceId); changed = true; }
            if (typeId > 0 && !Objects.equals(prior.getExternalSportType(), typeId)) { update.set("external_sport_type", typeId); changed = true; }
            if (!typeKey.isBlank() && !Objects.equals(prior.getSportType(), sportType)) { update.set("sport_type", sportType); changed = true; }
            if (!v.path("activityName").asText("").isBlank() && !Objects.equals(prior.getActivityName(), name)) { update.set("activity_name", name); changed = true; }
            if (startTime != null && !Objects.equals(prior.getStartTime(), startTime)) { update.set("start_time", startTime); changed = true; }
            if (changed) {
                update.setSql("version=version+1").set("updated_at", DeviceService.now());
                if (activities.update(null, update) != 1) throw new ApiException(409, "佳明记录已被修改，请重新同步");
            }
            return new Upsert(prior.getId(), false, changed);
        }
        var row = new RunningActivity();
        row.setUserId(user); row.setProviderCode(PROVIDER); row.setExternalActivityId(externalId);
        row.setDeviceConfigId(deviceId); row.setExternalSportType(typeId);
        row.setSportType(sportType); row.setActivityName(name);
        row.setStartTime(startTime);
        summaryMapper.apply(row, summary);
        var training = summaryMapper.training(v);
        if (training != null) { row.setTrainingCode(training.code()); row.setTrainingKind("focus"); row.setTrainingLabel(training.label()); row.setTrainingLabelEn(training.english()); }
        else { // 佳明部分记录无 trainingEffectLabel：心率强度推导补齐（DERIVED_ 标注）
            var derived = TrainingLabelDeriver.derive(row.getAverageHeartRate(), row.getMaxHeartRate(),
                row.getDurationS(), row.getDistanceM(), benchmarkMaxHr(user));
            if (derived != null) { row.setTrainingCode(derived.code()); row.setTrainingKind("focus");
                row.setTrainingLabel(derived.label()); row.setTrainingLabelEn(derived.english()); }
        }
        row.setRouteStatus("NOT_FETCHED");
        row.setVersion(0); row.setDeleted(false);
        row.setCreatedAt(DeviceService.now()); row.setUpdatedAt(row.getCreatedAt());
        activities.insert(row);
        return new Upsert(row.getId(), true, false);
    }

    private static final Map<String,String> COLUMNS = Map.ofEntries(
        Map.entry("distanceM", "distance_m"), Map.entry("durationS", "duration_s"), Map.entry("movingDurationS", "moving_duration_s"),
        Map.entry("averageHeartRate", "average_heart_rate"), Map.entry("maxHeartRate", "max_heart_rate"), Map.entry("averageCadence", "average_cadence"),
        Map.entry("totalAscent", "total_ascent"), Map.entry("calories", "calories"), Map.entry("vo2max", "vo2max"), Map.entry("trainingLoadValue", "training_load_value"));
    private boolean patchMetrics(RunningActivity row, Map<String,BigDecimal> summary, UpdateWrapper<RunningActivity> update) {
        boolean changed = false;
        for (var entry : summary.entrySet()) {
            String key = entry.getKey();
            if (!COLUMNS.containsKey(key)) continue;
            BigDecimal value = entry.getValue();
            if (java.util.Set.of("durationS", "movingDurationS", "averageHeartRate", "maxHeartRate", "averageCadence").contains(key)) value = value.setScale(0, java.math.RoundingMode.HALF_UP);
            if (key.equals("movingDurationS")) {
                BigDecimal total = summary.getOrDefault("durationS", row.getDurationS() == null ? null : BigDecimal.valueOf(row.getDurationS()));
                if (total != null && value.compareTo(total) > 0) continue;
            }
            Object previous = switch (key) {
                case "distanceM" -> row.getDistanceM(); case "durationS" -> row.getDurationS(); case "movingDurationS" -> row.getMovingDurationS();
                case "averageHeartRate" -> row.getAverageHeartRate(); case "maxHeartRate" -> row.getMaxHeartRate(); case "averageCadence" -> row.getAverageCadence();
                case "totalAscent" -> row.getTotalAscent(); case "calories" -> row.getCalories(); case "vo2max" -> row.getVo2max(); default -> row.getTrainingLoadValue();
            };
            if (value.scale() > 3) value = value.setScale(3, java.math.RoundingMode.HALF_UP);
            if (previous == null || new BigDecimal(previous.toString()).compareTo(value) != 0) { update.set(COLUMNS.get(key), value); changed = true; }
        }
        return changed;
    }
    private boolean enrich(Long user, Long id, Map<String,BigDecimal> summary) {
        var row = activities.selectOne(new QueryWrapper<RunningActivity>().eq("id", id).eq("user_id", user).eq("provider_code", PROVIDER).eq("deleted", false));
        if (row == null) throw new ApiException(404, "运动记录不存在");
        var update = new UpdateWrapper<RunningActivity>().eq("id", id).eq("user_id", user).eq("deleted", false).eq("version", row.getVersion());
        if (!patchMetrics(row, summary, update)) return false;
        update.setSql("version=version+1").set("updated_at", DeviceService.now());
        if (activities.update(null, update) != 1) throw new ApiException(409, "佳明记录已被修改，请重新同步");
        return true;
    }
    private Integer benchmarkMaxHr(Long user) {
        return com.running.studio.integration.huawei.HuaweiTrainingDeriver.baseMaxHeartRate(jdbc, user);
    }
    private boolean patchTraining(Long user, RunningActivity row, JsonNode source,
                                  Map<String, BigDecimal> summary, UpdateWrapper<RunningActivity> update) {
        var training = summaryMapper.training(source);
        if (training == null) {
            // 无显式类型不覆盖已有显式标签；仅补空缺或刷新此前推导值
            if (row.getTrainingCode() != null && !row.getTrainingCode().startsWith("DERIVED_")) return false;
            Integer avgHr = summary.containsKey("averageHeartRate") ? summary.get("averageHeartRate").intValue() : row.getAverageHeartRate();
            Integer maxHr = summary.containsKey("maxHeartRate") ? summary.get("maxHeartRate").intValue() : row.getMaxHeartRate();
            Integer duration = summary.containsKey("durationS") ? summary.get("durationS").intValue() : row.getDurationS();
            BigDecimal distance = summary.getOrDefault("distanceM", row.getDistanceM());
            var derived = TrainingLabelDeriver.derive(avgHr, maxHr, duration, distance, benchmarkMaxHr(user));
            if (derived == null) return false;
            training = new GarminSummaryMapper.Training(derived.code(), derived.label(), derived.english());
        }
        if (Objects.equals(row.getTrainingCode(), training.code()) && Objects.equals(row.getTrainingLabel(), training.label())
                && Objects.equals(row.getTrainingLabelEn(), training.english()) && "focus".equals(row.getTrainingKind())) return false;
        update.set("training_code", training.code()).set("training_kind", "focus").set("training_label", training.label()).set("training_label_en", training.english());
        return true;
    }

    private static final DateTimeFormatter GMT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static LocalDateTime parseGmt(String text) {
        if (text == null || text.isBlank()) return null;
        try { return LocalDateTime.parse(text.trim(), GMT_FMT); }
        catch (Exception e) {
            try { return LocalDateTime.ofInstant(java.time.OffsetDateTime.parse(text.trim()).toInstant(), ZoneOffset.UTC); }
            catch (Exception ignored) {
                try { return LocalDateTime.parse(text.trim().replace(' ', 'T')); }
                catch (Exception invalid) { return null; }
            }
        }
    }
}
