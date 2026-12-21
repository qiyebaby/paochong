package com.running.studio.integration;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.running.studio.admin.PlatformPolicyService;
import com.running.studio.device.entity.DeviceConfig;
import com.running.studio.device.entity.ProviderSyncLog;
import com.running.studio.device.mapper.DeviceConfigMapper;
import com.running.studio.device.mapper.ProviderSyncLogMapper;
import com.running.studio.device.service.DeviceService;
import com.running.studio.integration.coros.CorosSyncService;
import com.running.studio.integration.garmin.GarminService;
import com.running.studio.integration.huawei.HuaweiService;
import com.running.studio.integration.huawei.HuaweiTrainingCampService;
import com.running.studio.integration.xiaomi.XiaomiService;
import com.running.studio.security.LocalAccountService;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.stereotype.Service;

/**
 * 进入工作台/运动记录页时触发当前来源增量同步。
 * 距上次同步尝试超过 {@link #STALE_AFTER} 才触发，避免页面切换反复打平台接口；
 * 高驰走既有队列增量，其余平台后台异步拉最近 7 天，前端轮询状态后刷新列表。
 */
@Service
public class CurrentSourceAutoSyncService {
    static final Duration STALE_AFTER = Duration.ofMinutes(3);
    private static final Duration RUNNING_STALE_AFTER = Duration.ofMinutes(30);
    private static final Map<String, String> PROVIDER_NAMES = Map.of(
            "COROS", "高驰", "GARMIN", "佳明", "HUAWEI", "华为运动健康", "XIAOMI", "小米运动健康");

    public record Result(boolean triggered, String state, String providerCode, String providerName,
                         String displayName, Instant lastSyncAt, String message) {}

    private final DeviceConfigMapper devices;
    private final DeviceService deviceService;
    private final ProviderSyncLogMapper logs;
    private final PlatformPolicyService policy;
    private final LocalAccountService accounts;
    private final CorosSyncService coros;
    private final GarminService garmin;
    private final HuaweiService huawei;
    private final HuaweiTrainingCampService huaweiTrainingCamp;
    private final XiaomiService xiaomi;
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private final ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "current-source-auto-sync");
        thread.setDaemon(true);
        return thread;
    });

    public CurrentSourceAutoSyncService(DeviceConfigMapper devices, DeviceService deviceService,
            ProviderSyncLogMapper logs, PlatformPolicyService policy, LocalAccountService accounts,
            CorosSyncService coros, GarminService garmin, HuaweiService huawei, HuaweiTrainingCampService huaweiTrainingCamp, XiaomiService xiaomi) {
        this.devices = devices;
        this.deviceService = deviceService;
        this.logs = logs;
        this.policy = policy;
        this.accounts = accounts;
        this.coros = coros;
        this.garmin = garmin;
        this.huawei = huawei;
        this.huaweiTrainingCamp = huaweiTrainingCamp;
        this.xiaomi = xiaomi;
    }

    @PreDestroy
    public void stop() {
        executor.shutdownNow();
    }

    private DeviceConfig current(Long user) {
        var rows = devices.selectList(new QueryWrapper<DeviceConfig>()
                .eq("user_id", user).eq("deleted", false).eq("enabled", true)
                .orderByDesc("updated_at", "id").last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Result result(boolean triggered, String state, DeviceConfig device, Instant lastSyncAt, String message) {
        if (device == null) return new Result(triggered, state, null, null, null, lastSyncAt, message);
        return new Result(triggered, state, device.getProviderCode(),
                PROVIDER_NAMES.getOrDefault(device.getProviderCode(), device.getProviderCode()),
                device.getDisplayName(), lastSyncAt, message);
    }

    /** 返回不可自动同步的原因结果；可同步时返回 null。 */
    private Result blocked(Long user, DeviceConfig device) {
        if (device == null) return result(false, "SKIPPED", null, null, "尚未启用数据来源");
        if (!PROVIDER_NAMES.containsKey(device.getProviderCode()))
            return result(false, "SKIPPED", device, null, "当前来源不支持自动同步");
        if (!accounts.canSync(user))
            return result(false, "SKIPPED", device, null, "当前账号未开放设备同步权限");
        if (!policy.enabled(device.getProviderCode()))
            return result(false, "SKIPPED", device, null, "该平台已由管理员关闭");
        // 华为默认训练营网页拉取：已连接训练营即可自动同步，不要求云同步授权
        if ("HUAWEI".equals(device.getProviderCode()) && huaweiTrainingCamp.hasCredentials(user, device.getId()))
            return null;
        var auth = deviceService.authorization(user, device.getId());
        if (!"AUTHORIZED".equals(auth.status()) || !auth.hasCredentials())
            return result(false, "SKIPPED", device, null, "当前来源尚未完成连接授权");
        return null;
    }

    private ProviderSyncLog latestLog(Long user, Long deviceId) {
        var rows = logs.selectList(new QueryWrapper<ProviderSyncLog>()
                .eq("user_id", user).eq("device_config_id", deviceId)
                .eq("operation_kind", "ACTIVITY_SYNC")
                .orderByDesc("started_at", "id").last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private boolean logRunning(ProviderSyncLog log) {
        if (log == null || !"RUNNING".equals(log.getStatus()) || log.getStartedAt() == null) return false;
        return DeviceService.instant(log.getStartedAt()).isAfter(Instant.now().minus(RUNNING_STALE_AFTER));
    }

    public Result trigger(Long user) {
        var device = current(user);
        var blocked = blocked(user, device);
        if (blocked != null) return blocked;
        if ("COROS".equals(device.getProviderCode())) {
            var incremental = coros.requestIncrementalIfStale(user, device.getId(), STALE_AFTER);
            return result(incremental.triggered(), incremental.state(), device,
                    incremental.lastSyncAt(), incremental.message());
        }
        String key = user + ":" + device.getId();
        var latest = latestLog(user, device.getId());
        Instant lastEnded = latest == null ? null : DeviceService.instant(latest.getEndedAt());
        if (running.contains(key) || logRunning(latest))
            return result(false, "SYNCING", device, lastEnded, "正在同步最新运动记录");
        if (lastEnded != null && lastEnded.isAfter(Instant.now().minus(STALE_AFTER))) {
            if ("FAILED".equals(latest.getStatus()))
                return result(false, "FAILED", device, lastEnded,
                        latest.getErrorMessage() == null ? "上次同步失败，稍后将自动重试" : latest.getErrorMessage());
            return result(false, "FRESH", device, lastEnded, "运动记录已是最新");
        }
        if (!running.add(key))
            return result(false, "SYNCING", device, lastEnded, "正在同步最新运动记录");
        executor.execute(() -> {
            try {
                var scope = new SyncScope(null, 7, null);
                switch (device.getProviderCode()) {
                    case "GARMIN" -> garmin.sync(user, device.getId(), scope);
                    case "HUAWEI" -> {
                        if (huaweiTrainingCamp.hasCredentials(user, device.getId()))
                            huaweiTrainingCamp.sync(user, device.getId(), scope);
                        else huawei.sync(user, device.getId(), scope);
                    }
                    case "XIAOMI" -> xiaomi.sync(user, device.getId(), scope);
                    default -> { }
                }
            } catch (Exception ignored) {
                // 失败原因已写入同步日志，前端轮询状态时展示。
            } finally {
                running.remove(key);
            }
        });
        return result(true, "SYNCING", device, lastEnded, "正在同步最新运动记录");
    }

    public Result status(Long user) {
        var device = current(user);
        var blocked = blocked(user, device);
        if (blocked != null) return blocked;
        if ("COROS".equals(device.getProviderCode())) {
            var view = coros.view(user, device.getId());
            String status = view.path("status").asText("");
            Instant last = parseInstant(view.path("lastSuccessAt").asText(null));
            if (last == null) last = parseInstant(view.path("lastFinishedAt").asText(null));
            if (status.equals("RUNNING") || status.equals("QUEUED"))
                return result(false, "SYNCING", device, last, "正在同步最新运动记录");
            if (status.equals("PAUSED"))
                return result(false, "PAUSED", device, last, "自动同步已暂停");
            if (status.equals("FAILED") || status.equals("PARTIAL")) {
                if (last != null && last.isBefore(Instant.now().minus(Duration.ofHours(1))))
                    return result(false, "SKIPPED", device, last, "上次同步未完成，将自动重试");
                return result(false, "FAILED", device, last, view.path("message").asText("部分记录暂未同步完成"));
            }
            return result(false, "SUCCEEDED", device, last, "运动记录已同步");
        }
        var latest = latestLog(user, device.getId());
        Instant lastEnded = latest == null ? null : DeviceService.instant(latest.getEndedAt());
        if (running.contains(user + ":" + device.getId()) || logRunning(latest))
            return result(false, "SYNCING", device, lastEnded, "正在同步最新运动记录");
        if (latest == null)
            return result(false, "SKIPPED", device, null, "尚未同步过运动记录");
        if ("FAILED".equals(latest.getStatus())) {
            // 只提示最近一次失败：超过 1 小时的旧失败不再常驻提示，下次进入页面会重新触发自动同步。
            if (lastEnded != null && lastEnded.isBefore(Instant.now().minus(Duration.ofHours(1))))
                return result(false, "SKIPPED", device, lastEnded, "上次同步未完成，将自动重试");
            return result(false, "FAILED", device, lastEnded,
                    latest.getErrorMessage() == null ? "同步失败，请到设备管理查看" : latest.getErrorMessage());
        }
        return result(false, "SUCCEEDED", device, lastEnded, "运动记录已同步");
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value);
        } catch (Exception ignored) {
            return null;
        }
    }
}
