package com.running.studio.integration.huawei;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * 华为运动健康实验同步：授权链接登录、粘贴回调完成连接、凭证加密保存、运动记录拉取入库。
 * 非官方协议，失败只影响本来源；token 失效先自动续期，仍失败提示重新授权。
 */
@Service
public class HuaweiService {
    public static final String PROVIDER = "HUAWEI";
    private final DeviceService devices;
    private final DeviceAuthorizationMapper authorizations;
    private final ProviderSyncLogMapper logs;
    private final RunningActivityMapper activities;
    private final CredentialCipher cipher;
    private final HuaweiClient client;
    private final HuaweiDetailService detail;
    private final ObjectMapper json;
    private final com.running.studio.activity.service.ActivityHardDelete hardDelete;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public HuaweiService(DeviceService devices, DeviceAuthorizationMapper authorizations,
                         ProviderSyncLogMapper logs, RunningActivityMapper activities,
                         CredentialCipher cipher, HuaweiClient client, ObjectMapper json,
                         HuaweiDetailService detail,
                         com.running.studio.activity.service.ActivityHardDelete hardDelete,
                         org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.devices = devices; this.authorizations = authorizations; this.logs = logs;
        this.activities = activities; this.cipher = cipher; this.client = client; this.json = json;
        this.detail = detail; this.hardDelete = hardDelete; this.jdbc = jdbc;
    }

    private void requireHuawei(Long user, Long deviceId) {
        var device = devices.owned(user, deviceId, false);
        if (!PROVIDER.equals(device.getProviderCode())) throw new ApiException(400, "该数据来源不是华为运动健康");
    }

    public Map<String, Object> authorizeUrl(Long user, Long deviceId) {
        requireHuawei(user, deviceId);
        cipher.requireConfigured();
        return Map.of("url", client.authorizationUrl(),
            "message", "在浏览器打开链接，登录华为账号并同意授权；跳转失败后把地址栏完整链接粘贴回来");
    }

    /** 粘贴授权回调（完整 hms:// 链接或裸 code）换 token 并加密保存。 */
    public Map<String, Object> connect(Long user, Long deviceId, String answer) {
        requireHuawei(user, deviceId);
        cipher.requireConfigured();
        String code = HuaweiClient.extractCode(answer);
        if (code == null || code.isEmpty())
            throw new ApiException(400, "没有识别到授权码，请粘贴授权后地址栏的完整链接（hms://redirect_url?code=...）");
        try {
            var tokens = client.exchangeCode(code);
            saveTokens(user, deviceId, tokens);
            return Map.of("message", "华为账号连接成功，可以同步运动记录了");
        } catch (HuaweiClient.AuthExpired e) {
            throw new ApiException(400, "授权码已失效，请重新生成授权链接完成授权后尽快粘贴");
        }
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

    private void saveTokens(Long user, Long deviceId, HuaweiClient.Tokens tokens) {
        try {
            var payload = new LinkedHashMap<String, Object>();
            payload.put("accessToken", tokens.accessToken());
            payload.put("uid", tokens.uid() == null ? "" : tokens.uid());
            payload.put("siteId", tokens.siteId() == null ? "" : tokens.siteId());
            payload.put("expiresAtMs", tokens.expiresAtMs());
            payload.put("refreshExpiresAtMs", tokens.refreshExpiresAtMs());
            var auth = authRow(user, deviceId);
            auth.setAccessTokenCiphertext(cipher.encrypt(json.writeValueAsString(payload), user, deviceId, PROVIDER));
            auth.setRefreshTokenCiphertext(cipher.encrypt(
                tokens.refreshToken() == null ? "" : tokens.refreshToken(), user, deviceId, PROVIDER));
            auth.setKeyId(cipher.keyId());
            auth.setCryptoVersion(1);
            auth.setPlatformAccountId(tokens.uid());
            auth.setAccountLabel("华为账号" + (tokens.uid() == null || tokens.uid().isEmpty() ? "" : " " + tokens.uid()));
            auth.setAuthorizationStatus("AUTHORIZED");
            auth.setExpiresAt(tokens.expiresAtMs() > 0
                ? LocalDateTime.ofInstant(Instant.ofEpochMilli(tokens.expiresAtMs()), ZoneOffset.UTC) : null);
            auth.setUpdatedAt(DeviceService.now());
            authorizations.updateById(auth);
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(503, "华为凭证保存失败"); }
    }

    private HuaweiClient.Tokens loadTokens(Long user, Long deviceId) {
        var auth = authorizations.selectOne(new QueryWrapper<DeviceAuthorization>()
            .eq("user_id", user).eq("device_config_id", deviceId));
        if (auth == null || auth.getAccessTokenCiphertext() == null)
            throw new ApiException(409, "尚未连接华为账号，请先完成授权连接");
        try {
            var node = json.readTree(cipher.decrypt(auth.getAccessTokenCiphertext(), user, deviceId, PROVIDER));
            String refresh = auth.getRefreshTokenCiphertext() == null ? ""
                : cipher.decrypt(auth.getRefreshTokenCiphertext(), user, deviceId, PROVIDER);
            return new HuaweiClient.Tokens(node.path("accessToken").asText(), refresh,
                node.path("uid").asText(""), node.path("siteId").asText(""),
                node.path("expiresAtMs").asLong(0), node.path("refreshExpiresAtMs").asLong(0));
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(409, "华为凭证已损坏，请重新授权连接"); }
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
        requireHuawei(user, deviceId);
        var view = devices.authorization(user, deviceId);
        return Map.of("authorizationStatus", view.status(),
            "accountLabel", view.accountLabel() == null ? "" : view.accountLabel(),
            "hasCredentials", view.hasCredentials());
    }

    /** 按同步范围拉取运动记录（默认最近 90 天，全部=近 3 年，最新 N 条按开始时间截断；10 天窗口）
     *  去重入库；删除为彻底删除，重新同步按新记录入库；失效自动续期重试一次。 */
    public Map<String, Object> sync(Long user, Long deviceId, com.running.studio.integration.SyncScope scopeInput) {
        var scope = com.running.studio.integration.SyncScope.normalized(scopeInput);
        requireHuawei(user, deviceId);
        var device = devices.owned(user, deviceId, false);
        var log = new ProviderSyncLog();
        log.setDeviceConfigId(deviceId); log.setUserId(user); log.setProviderCode(PROVIDER);
        log.setDeviceNameSnapshot(device.getDisplayName());
        log.setOperationKind("ACTIVITY_SYNC");
        log.setRequestId(UUID.randomUUID().toString());
        log.setIdempotencyKey("huawei-" + log.getRequestId());
        log.setTriggerType("MANUAL");
        log.setStatus("RUNNING");
        log.setStartedAt(DeviceService.now());
        logs.insert(log);
        try {
            var tokens = loadTokens(user, deviceId);
            if (tokens.expiresAtMs() > 0 && System.currentTimeMillis() > tokens.expiresAtMs() - 120_000) {
                tokens = client.refresh(tokens);
                saveTokens(user, deviceId, tokens);
            }
            LocalDate end = LocalDate.now();
            LocalDate start = (scope.isAll() || scope.hasLimit()) ? end.minusYears(3) : end.minusDays(scope.daysOrDefault());
            HuaweiClient.FetchResult fetched;
            try {
                fetched = client.fetchSessions(tokens, start, end);
            } catch (HuaweiClient.AuthExpired e) {
                tokens = client.refresh(tokens);
                saveTokens(user, deviceId, tokens);
                fetched = client.fetchSessions(tokens, start, end);
            }
            var sessions = fetched.sessions();
            sessions = new java.util.ArrayList<>(sessions);
            sessions.sort((a, b) -> Long.compare(b.startMs(), a.startMs()));
            if (scope.hasLimit() && sessions.size() > scope.limit()) sessions = sessions.subList(0, scope.limit());
            int created = 0, existing = 0, withHr = 0;
            for (var s : sessions) {
                int r = upsert(user, deviceId, s);
                if (r > 0) created++; else if (r == 0) existing++;
                if (s.avgHr() != null) withHr++;
            }
            log.setStatus("SUCCEEDED"); log.setEndedAt(DeviceService.now());
            log.setTotalCount(sessions.size()); log.setSuccessCount(created + existing); log.setFailureCount(0);
            log.setErrorMessage("华为同步完成（" + scope.label() + "）：拉取 " + sessions.size() + " 条，新增 " + created
                + " 条，已存在更新 " + existing + " 条，含心率 " + withHr + " 条，分圈/采样已按分钟分段补齐；"
                + "华为云端不提供GPS轨迹"
                + (fetched.warning() == null ? "" : "；" + fetched.warning()));
            logs.updateById(log);
            return Map.of("received", sessions.size(), "created", created, "existing", existing,
                "withHeartRate", withHr, "message", log.getErrorMessage());
        } catch (HuaweiClient.AuthExpired e) {
            markExpired(user, deviceId);
            failLog(log, "华为登录已失效，请重新授权连接后再同步");
            throw new ApiException(409, "华为登录已失效，请重新授权连接后再同步");
        } catch (ApiException e) {
            failLog(log, e.getMessage());
            throw e;
        }
    }

    private void failLog(ProviderSyncLog log, String message) {
        log.setStatus("FAILED"); log.setEndedAt(DeviceService.now());
        log.setErrorMessage(message == null ? "华为同步失败" : message.substring(0, Math.min(500, message.length())));
        logs.updateById(log);
    }

    private int upsert(Long user, Long deviceId, HuaweiClient.Session s) {
        if (s.startMs() <= 0) return -1;
        String externalId = "hw-" + (s.startMs() / 1000) + "-" + s.sportType();
        String sportType = switch (s.sportType()) {
            case 4 -> "OUTDOOR_RUN";
            case 3 -> "CYCLING";
            case 9 -> "SWIMMING";
            default -> "OTHER";
        };
        String name = switch (sportType) {
            case "OUTDOOR_RUN" -> "户外跑步";
            case "CYCLING" -> "骑行";
            case "SWIMMING" -> "游泳";
            default -> "运动记录";
        };
        long durationS = s.durationMin() > 0 ? s.durationMin() * 60
            : Math.max(0, (s.endMs() - s.startMs()) / 1000);
        Integer duration = durationS > 0 ? (int) Math.min(durationS, Integer.MAX_VALUE) : null;
        BigDecimal distance = s.distanceM() > 0 ? BigDecimal.valueOf(s.distanceM()) : null;
        BigDecimal calories = s.kcal() > 0 ? BigDecimal.valueOf(Math.round(s.kcal() * 10) / 10.0) : null;
        // 与训练营同一推导口径；此前云同步路径不写训练类型，列表一直显示未标注
        var training = "OUTDOOR_RUN".equals(sportType) ? HuaweiTrainingDeriver.derive(s.avgHr(), s.maxHr(),
            duration, s.distanceM() > 0 ? (double) s.distanceM() : null,
            HuaweiTrainingDeriver.baseMaxHeartRate(jdbc, user)) : null;
        var prior = activities.selectOne(new QueryWrapper<RunningActivity>()
            .eq("user_id", user).eq("provider_code", PROVIDER).eq("external_activity_id", externalId));
        // 旧版软删除残留行先彻底删除，再按新记录入库
        if (prior != null && Boolean.TRUE.equals(prior.getDeleted())) { hardDelete.delete(user, prior.getId()); prior = null; }
        if (prior != null) {
            // 已存在也更新指标并补齐详情/采样/分圈（旧记录心率为空靠重同步修复）
            var update = new UpdateWrapper<RunningActivity>();
            if (training != null && (prior.getTrainingCode() == null
                    || prior.getTrainingCode().startsWith("DERIVED_")))
                update.set("training_code", training.code()).set("training_kind", "focus")
                    .set("training_label", training.label()).set("training_label_en", training.english());
            activities.update(null, update
                .eq("id", prior.getId()).eq("user_id", user)
                .set("device_config_id", deviceId)
                .set("distance_m", distance).set("duration_s", duration)
                .set("average_heart_rate", s.avgHr()).set("max_heart_rate", s.maxHr())
                .set("average_cadence", s.cadence())
                .set("total_ascent", s.totalAscentM() == null ? null : BigDecimal.valueOf(s.totalAscentM()))
                .set("calories", calories)
                .setSql("version=version+1").set("updated_at", DeviceService.now()));
            detail.save(user, prior.getId(), s);
            return 0;
        }
        var row = new RunningActivity();
        row.setUserId(user); row.setProviderCode(PROVIDER); row.setExternalActivityId(externalId);
        row.setDeviceConfigId(deviceId); row.setExternalSportType(s.sportType());
        row.setSportType(sportType); row.setActivityName(name);
        row.setStartTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(s.startMs()), ZoneOffset.UTC));
        row.setDistanceM(distance); row.setDurationS(duration);
        row.setAverageHeartRate(s.avgHr()); row.setMaxHeartRate(s.maxHr());
        row.setAverageCadence(s.cadence());
        if (s.totalAscentM() != null) row.setTotalAscent(BigDecimal.valueOf(s.totalAscentM()));
        row.setCalories(calories);
        if (training != null) { row.setTrainingCode(training.code()); row.setTrainingKind("focus");
            row.setTrainingLabel(training.label()); row.setTrainingLabelEn(training.english()); }
        row.setRouteStatus("NOT_FETCHED");
        row.setVersion(0); row.setDeleted(false);
        row.setCreatedAt(DeviceService.now()); row.setUpdatedAt(row.getCreatedAt());
        activities.insert(row);
        detail.save(user, row.getId(), s);
        return 1;
    }
}
