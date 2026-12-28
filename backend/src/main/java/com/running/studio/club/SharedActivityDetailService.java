package com.running.studio.club;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.running.studio.activity.dto.ActivityDtos;
import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.activity.route.FitRouteParser;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.common.ApiException;
import com.running.studio.integration.coros.CorosDetailService;
import com.running.studio.integration.fitimport.FitDetailService;
import com.running.studio.integration.garmin.GarminDetailService;
import com.running.studio.integration.huawei.HuaweiDetailService;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 跑友共享运动详情：与本人运动记录详情同形状（activity + 设备详情 + 轨迹 + 采样），
 * 前端复用同一详情页。脱敏在后端下发前完成：
 * GPS 未开放不返回轨迹点、采样坐标置空；心率未开放清心率字段/采样/分圈；
 * 跑步动态未开放清步频/步幅/功率/触地等；详细指标未开放只给基础数据（无设备详情与采样）。
 * 备注、FIT 下载链接永不下发给他人。
 */
@Service
public class SharedActivityDetailService {
    public record Sharing(boolean detail, boolean heartRate, boolean dynamics, boolean gps, String gpsDisplayMode) {}
    public record FullDetail(String ownerUserId, String ownerNickname, String ownerAvatar, boolean self,
                             Sharing sharing, ActivityDtos.View activity, JsonNode providerDetail,
                             ActivityRouteService.View route, ActivityRouteService.Samples samples,
                             Integer ownerMaxHeartRate, Integer ownerRestingHeartRate,
                             com.running.studio.hrzone.HeartRateZoneEngine.Result heartRateZones) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ActivityService activities;
    private final ActivityRouteService routes;
    private final CorosDetailService coros;
    private final GarminDetailService garmin;
    private final HuaweiDetailService huawei;
    private final FitDetailService fit;
    private final com.running.studio.hrzone.HeartRateZoneService heartZones;

    public SharedActivityDetailService(JdbcTemplate jdbc, ObjectMapper json, ActivityService activities,
                                       ActivityRouteService routes, CorosDetailService coros,
                                       GarminDetailService garmin, HuaweiDetailService huawei,
                                       FitDetailService fit,
                                       com.running.studio.hrzone.HeartRateZoneService heartZones) {
        this.jdbc = jdbc; this.json = json; this.activities = activities; this.routes = routes;
        this.coros = coros; this.garmin = garmin; this.huawei = huawei; this.fit = fit; this.heartZones = heartZones;
    }

    public FullDetail fullDetail(Long viewer, long target, long activityId) {
        var rows = jdbc.queryForList("""
                SELECT u.nickname,p.avatar,p.max_heart_rate,p.resting_heart_rate,
                  COALESCE(s.share_activity,TRUE) AS share_activity,
                  COALESCE(s.share_detail,FALSE) AS share_detail,
                  COALESCE(s.share_heart_rate,FALSE) AS share_hr,
                  COALESCE(s.share_running_dynamics,FALSE) AS share_dyn,
                  COALESCE(s.share_gps,FALSE) AS share_gps,COALESCE(s.share_history_days,30) AS share_history_days,
                  COALESCE(s.homepage_visible,TRUE) AS homepage_visible,COALESCE(s.gps_display_mode,'DEFAULT') AS gps_display_mode
                FROM sys_user u
                LEFT JOIN user_profile p ON p.user_id=u.id
                LEFT JOIN running_data_sharing s ON s.user_id=u.id
                WHERE u.id=? AND u.role='USER' AND u.enabled=TRUE
                """, target);
        if (rows.isEmpty()) throw new ApiException(404, "跑友不存在");
        var profile = rows.get(0);
        boolean self = viewer == target;
        if (!self && !com.running.studio.common.DbValues.bool(profile.get("homepage_visible")))
            throw new ApiException(403, "该跑友已关闭跑友主页");
        if (!self && !com.running.studio.common.DbValues.bool(profile.get("share_activity")))
            throw new ApiException(403, "该跑友未开放运动记录查看");

        var row = activities.owned(target, activityId);
        if (!List.of("OUTDOOR_RUN", "INDOOR_RUN", "TRAIL_RUN").contains(row.getSportType()))
            throw new ApiException(404, "运动记录不存在");
        if (!self) {
            var hidden = jdbc.queryForList(
                    "SELECT hidden FROM running_activity_visibility WHERE activity_id=?", activityId);
            if (!hidden.isEmpty() && com.running.studio.common.DbValues.bool(hidden.get(0).get("hidden")))
                throw new ApiException(403, "该跑友未共享这条运动记录");
            int historyDays = ((Number) profile.get("share_history_days")).intValue();
            if (historyDays > 0 && row.getStartTime() != null
                    && row.getStartTime().toInstant(java.time.ZoneOffset.UTC)
                            .isBefore(Instant.now().minusSeconds(historyDays * 24L * 3600)))
                throw new ApiException(403, "该记录不在该跑友的历史共享范围内");
        }

        Sharing sharing = new Sharing(
                self || com.running.studio.common.DbValues.bool(profile.get("share_detail")),
                self || com.running.studio.common.DbValues.bool(profile.get("share_hr")),
                self || com.running.studio.common.DbValues.bool(profile.get("share_dyn")),
                self || com.running.studio.common.DbValues.bool(profile.get("share_gps")),
                profile.get("gps_display_mode") == null ? "DEFAULT" : String.valueOf(profile.get("gps_display_mode")));

        ActivityDtos.View base = activities.view(row);
        ActivityDtos.View activity = new ActivityDtos.View(
                base.id(), base.activityName(), base.sportType(), base.providerCode(), base.sourceLabel(),
                base.startTime(), base.distanceM(), base.durationS(), base.movingDurationS(),
                base.averagePaceSeconds(), base.paceBasis(),
                sharing.heartRate() ? base.averageHeartRate() : null,
                sharing.heartRate() ? base.maxHeartRate() : null,
                sharing.dynamics() ? base.averageCadence() : null,
                base.totalAscent(), base.calories(),
                sharing.detail() ? base.vo2max() : null,
                sharing.detail() ? base.trainingLoadValue() : null,
                null, 0, false,
                sharing.gps() && base.gpsAvailable(),
                sharing.detail() && base.samplesAvailable(),
                base.createdAt(), base.updatedAt(),
                base.trainingCode(), base.trainingKind(), base.trainingLabel(), base.trainingLabelEn(),
                sharing.gps() ? base.routeStatus() : "NOT_SHARED",
                // 赛事标注是公开信息，共享详情同样显示徽章（无编辑入口由前端 sharedMode 控制）
                base.raceEventId(), base.raceName(), base.raceShortName(), base.raceCategory(), base.raceMatchType());

        JsonNode providerDetail = null;
        ActivityRouteService.Samples samples = null;
        if (sharing.detail()) {
            providerDetail = providerDetail(target, activityId, base.providerCode(), sharing);
            samples = scrubSamples(safeSamples(target, activityId), sharing);
        }
        ActivityRouteService.View route = sharing.gps()
                ? safeRoute(target, activityId)
                : new ActivityRouteService.View("NOT_SHARED", "对方未共享 GPS 路线", "WGS84",
                        List.of(), 0, Instant.now(), null);

        // 跑步分区必须用记录主人自己的最大/静息心率，不能用查看者的；仅在详细+心率开放时下发。
        boolean zoneParams = sharing.detail() && sharing.heartRate();
        com.running.studio.hrzone.HeartRateZoneEngine.Result zones = null;
        if (zoneParams && samples != null) {
            var hrSamples = samples.samples().stream()
                    .map(x -> new com.running.studio.hrzone.HeartRateZoneEngine.Sample(x.timestamp(), x.heartRate()))
                    .toList();
            Instant start = row.getStartTime() == null ? Instant.now()
                    : row.getStartTime().toInstant(java.time.ZoneOffset.UTC);
            zones = heartZones.forSharedActivity(target, start, hrSamples);
        }
        return new FullDetail(String.valueOf(target), (String) profile.get("nickname"),
                (String) profile.get("avatar"), self, sharing, activity, providerDetail, route, samples,
                zoneParams && profile.get("max_heart_rate") instanceof Number n ? n.intValue() : null,
                zoneParams && profile.get("resting_heart_rate") instanceof Number n ? n.intValue() : null,
                zones);
    }

    private ActivityRouteService.View safeRoute(long owner, long activityId) {
        try { return routes.get(owner, activityId); }
        catch (Exception e) {
            return new ActivityRouteService.View("NOT_FETCHED", "轨迹暂时无法读取", "WGS84",
                    List.of(), 0, Instant.now(), null);
        }
    }

    private ActivityRouteService.Samples safeSamples(long owner, long activityId) {
        try { return routes.samples(owner, activityId); }
        catch (Exception e) { return null; }
    }

    private JsonNode providerDetail(long owner, long activityId, String provider, Sharing sharing) {
        Object view;
        try {
            view = switch (provider == null ? "" : provider) {
                case "COROS" -> coros.get(owner, activityId);
                case "GARMIN" -> garmin.get(owner, activityId);
                case "HUAWEI" -> huawei.get(owner, activityId);
                case "FIT_FILE" -> fit.get(owner, activityId);
                default -> null;
            };
        } catch (Exception e) {
            return null;
        }
        if (view == null) return null;
        JsonNode node = json.valueToTree(view);
        if (node instanceof ObjectNode object) {
            object.remove("fitUrls");
            object.put("fitCached", false);
            scrub(object, sharing);
        }
        return node;
    }

    private ActivityRouteService.Samples scrubSamples(ActivityRouteService.Samples in, Sharing sharing) {
        if (in == null) return null;
        List<FitRouteParser.Sample> samples = (in.samples() == null ? List.<FitRouteParser.Sample>of() : in.samples())
                .stream().map(s -> new FitRouteParser.Sample(
                        s.timestamp(), s.distanceM(), s.paceSeconds(),
                        sharing.heartRate() ? s.heartRate() : null,
                        sharing.dynamics() ? s.cadence() : null,
                        s.altitudeM(),
                        sharing.gps() ? s.latitude() : null,
                        sharing.gps() ? s.longitude() : null,
                        sharing.dynamics() ? s.powerW() : null,
                        sharing.dynamics() ? s.stanceTimeMs() : null)).toList();
        List<FitRouteParser.Lap> laps = (in.laps() == null ? List.<FitRouteParser.Lap>of() : in.laps())
                .stream().map(l -> new FitRouteParser.Lap(
                        l.index(), l.startTime(), l.endTime(), l.distanceM(), l.seconds(), l.intensity(),
                        sharing.heartRate() ? l.avgHeartRate() : null,
                        sharing.heartRate() ? l.maxHeartRate() : null,
                        sharing.dynamics() ? l.avgCadence() : null,
                        sharing.dynamics() ? l.avgPowerW() : null,
                        l.totalAscentM(), l.totalDescentM())).toList();
        Map<String, Double> summary = new java.util.LinkedHashMap<>();
        if (in.summary() != null) in.summary().forEach((k, v) -> {
            if (!blocked(k, sharing)) summary.put(k, v);
        });
        return new ActivityRouteService.Samples(in.status(), in.message(), in.source(), samples,
                in.originalCount(), in.bestPaceSeconds(),
                sharing.heartRate() ? in.maxHeartRate() : null,
                in.fetchedAt(), in.cacheVersion(), laps, summary);
    }

    /** 递归清除未开放类别的键；fields 列表按 key/label 过滤，series 心率置空。 */
    private void scrub(JsonNode node, Sharing sharing) {
        if (node instanceof ObjectNode object) {
            List<String> remove = new ArrayList<>();
            Iterator<Map.Entry<String, JsonNode>> it = object.fields();
            while (it.hasNext()) {
                var entry = it.next();
                if (blocked(entry.getKey(), sharing)) remove.add(entry.getKey());
            }
            remove.forEach(object::remove);
            // fields: [{key,label,value,category}] 按 key/label 再过滤一遍
            if (object.get("fields") instanceof ArrayNode fields) {
                ArrayNode kept = json.createArrayNode();
                for (JsonNode field : fields) {
                    String key = field.path("key").asText("");
                    String label = field.path("label").asText("");
                    if (!blocked(key, sharing) && !blocked(label, sharing)) kept.add(field);
                }
                object.set("fields", kept);
            }
            if (!sharing.heartRate() && object.get("series") instanceof ArrayNode series) {
                for (JsonNode point : series)
                    if (point instanceof ObjectNode p && p.has("heartRate")) p.putNull("heartRate");
            }
            object.fields().forEachRemaining(e -> scrub(e.getValue(), sharing));
        } else if (node instanceof ArrayNode array) {
            array.forEach(child -> scrub(child, sharing));
        }
    }

    private boolean blocked(String key, Sharing sharing) {
        if (key == null) return false;
        String k = key.toLowerCase(Locale.ROOT);
        if (!sharing.heartRate() && (k.contains("heart") || k.contains("心率")
                || k.matches(".*(^|[^a-z])hr([^a-z]|$).*"))) return true;
        if (!sharing.dynamics() && (k.contains("cadence") || k.contains("stride") || k.contains("power")
                || k.contains("ground") || k.contains("vertical") || k.contains("stance")
                || k.contains("oscillation") || k.contains("步频") || k.contains("步幅")
                || k.contains("功率") || k.contains("触地") || k.contains("垂直"))) return true;
        if (!sharing.gps() && (k.contains("latitude") || k.contains("longitude")
                || k.contains("lat") && k.contains("lng") || k.contains("coordinate")
                || k.contains("纬度") || k.contains("经度"))) return true;
        return false;
    }
}
