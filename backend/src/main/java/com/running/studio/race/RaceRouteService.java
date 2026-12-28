package com.running.studio.race;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.route.FitRouteParser;
import com.running.studio.activity.route.XmlRouteParser;
import com.running.studio.common.ApiException;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 马历详情轨迹：按组别（全程/半程/10公里…，与批次1标注 category 同源）展示实测轨迹与官方图。
 * 实测样本两来源：管理端上传 GPX/FIT/TCX 或选自己已标注记录（直接公开）；
 * 用户分享自己已标注该赛事+组别的记录（待审核，通过才公开，可撤回）。
 * 展示策略：每组别选一条主样本（管理端样本优先，其次最早通过的用户样本）+ 显示已公开样本数。
 * 隐私：points_json 只存 [lat,lng] 轨迹点快照，不含心率/时间/配速；
 * 未审核/已拒绝/已撤回样本的轨迹点不下发普通用户端。
 */
@Service
public class RaceRouteService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public RaceRouteService(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc = jdbc; this.json = json; }

    // activityId 用 String：活动 id 是雪花 ID（>2^53），JSON 数字到前端会丢精度导致提交归属校验找不到记录（与活动 DTO 一致）。
    public record Candidate(String activityId, String startTime, Double distanceM, String category, boolean hasRoute) {}
    public record MyShare(long id, String activityId, String status) {}
    public record CategoryRoute(String category, double distanceM, int sampleCount,
        List<List<Double>> points, String officialImageUrl,
        List<Candidate> myCandidates, MyShare myShare) {}
    public record RouteView(long raceId, List<CategoryRoute> categories) {}
    public record ReviewItem(long id, long raceId, String raceName, String category, String source,
        String userNickname, long pointCount, Double distanceM, String status, String createdAt,
        List<List<Double>> points) {}
    public record ReviewPage(List<ReviewItem> items, long total, int page, int size) {}
    public record AdminSample(long id, String category, String source, String userNickname,
        long pointCount, Double distanceM, String status, String createdAt) {}
    public record AdminRouteView(List<String> categories, Map<String, String> officialImages,
        List<AdminSample> samples, List<Candidate> myCandidates, Map<String, String> candidateCategories) {}

    private static final int MAX_POINTS = 2000;

    // ---------- 普通用户端 ----------
    public RouteView view(long userId, long raceId) {
        Map<String, Object> race = raceRow(raceId);
        List<RaceMatchService.Category> categories = RaceMatchService.categories(str(race.get("events")));
        Map<String, String> official = officialImages(raceId);
        String fallbackOfficial = str(race.get("route_map_url"));
        List<Candidate> mine = myCandidates(userId, raceId);
        List<CategoryRoute> result = new ArrayList<>();
        for (RaceMatchService.Category category : categories) {
            var approved = jdbc.queryForList(
                "SELECT points_json FROM race_route_sample WHERE race_id=? AND category=? AND status='APPROVED' "
                    + "ORDER BY (source='ADMIN') DESC, created_at ASC, id ASC", raceId, category.label());
            List<List<Double>> points = approved.isEmpty() ? List.of()
                : parsePoints(str(approved.get(0).get("points_json")));
            result.add(new CategoryRoute(category.label(), category.distanceM(), approved.size(), points,
                official.getOrDefault(category.label(), fallbackOfficial),
                mine.stream().filter(c -> category.label().equals(c.category())).toList(), myShare(userId, raceId, category.label())));
        }
        return new RouteView(raceId, result);
    }

    /** 用户分享自己已标注该赛事的记录轨迹：提交待审核；同一记录已有待审核/已公开分享时拒绝重复。 */
    @Transactional
    public long share(long userId, long raceId, long activityId) {
        Map<String, Object> race = raceRow(raceId);
        var rows = jdbc.queryForList(
            "SELECT race_event_id,race_category,race_match_type,deleted,start_time,distance_m "
                + "FROM running_activity WHERE id=? AND user_id=?",
            activityId, userId);
        if (rows.isEmpty()) throw new ApiException(400, "这条运动记录不存在或不属于你，无法分享");
        Map<String, Object> row = rows.get(0);
        if (com.running.studio.common.DbValues.bool(row.get("deleted")))
            throw new ApiException(400, "这条运动记录已删除，无法分享轨迹");
        Long taggedRace = row.get("race_event_id") == null ? null : num(row.get("race_event_id"));
        String category = normalizeCategory(str(row.get("race_category")));
        if (taggedRace == null || taggedRace != raceId) {
            // 标注可能被自动识别清除、或指向同名重复赛事行：按日期+距离+轨迹起点对本赛事复核，
            // 命中则补标到本赛事再分享（手动标注到其他赛事的不覆盖，给具体提示）。
            String matched = rematchCategory(userId, activityId, race, row);
            if (matched == null) {
                if (taggedRace != null) {
                    var other = jdbc.queryForList("SELECT name FROM race_event WHERE id=?", taggedRace);
                    String name = other.isEmpty() ? "" : str(other.get(0).get("name"));
                    throw new ApiException(400, "这条记录已标注到其他赛事"
                        + (name == null || name.isBlank() ? "" : "《" + name + "》")
                        + "，请先在运动记录详情里改标到本赛事再分享");
                }
                throw new ApiException(400, "这条记录尚未标注到本赛事：请先在运动记录详情里标注本赛事"
                    + "（或点运动记录页「识别赛事」自动识别）再分享");
            }
            jdbc.update("UPDATE running_activity SET race_event_id=?,race_category=?,race_match_type='AUTO',"
                    + "race_match_dismissed=FALSE,updated_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=?",
                raceId, matched, activityId, userId);
            category = matched;
        }
        if (category == null || category.isBlank())
            category = deriveCategory(race, dbl(row.get("distance_m")));
        if (category == null || category.isBlank())
            throw new ApiException(400, "无法判断这条记录的参赛组别，请先在运动记录详情里标注组别再分享");
        Integer dup = jdbc.queryForObject(
            "SELECT COUNT(*) FROM race_route_sample WHERE user_id=? AND activity_id=? AND status IN ('PENDING','APPROVED')",
            Integer.class, userId, activityId);
        if (dup != null && dup > 0) throw new ApiException(400, "这条记录的轨迹已分享（待审核或已公开），无需重复提交");
        List<List<Double>> points = activityPoints(userId, activityId);
        return insertSample(raceId, category, "USER", userId, activityId, points, "PENDING");
    }

    /** 撤回自己的分享（待审核/已公开均可），撤回后立即不再公开。 */
    @Transactional
    public void withdraw(long userId, long raceId, long sampleId) {
        int n = jdbc.update(
            "UPDATE race_route_sample SET status='WITHDRAWN' WHERE id=? AND race_id=? AND user_id=? AND source='USER' "
                + "AND status IN ('PENDING','APPROVED')", sampleId, raceId, userId);
        if (n == 0) throw new ApiException(404, "分享不存在或已撤回");
    }

    // ---------- 管理端 ----------
    public AdminRouteView adminView(long adminUserId, long raceId) {
        Map<String, Object> race = raceRow(raceId);
        List<String> categories = RaceMatchService.categories(str(race.get("events"))).stream()
            .map(RaceMatchService.Category::label).toList();
        var samples = jdbc.queryForList(
            "SELECT s.id,s.category,s.source,s.point_count,s.distance_m,s.status,s.created_at,u.nickname "
                + "FROM race_route_sample s LEFT JOIN sys_user u ON u.id=s.user_id WHERE s.race_id=? "
                + "ORDER BY s.category, s.created_at DESC, s.id DESC", raceId).stream().map(r -> new AdminSample(
            num(r.get("id")), str(r.get("category")), str(r.get("source")), str(r.get("nickname")),
            num(r.get("point_count")), dbl(r.get("distance_m")), str(r.get("status")),
            r.get("created_at") == null ? null : r.get("created_at").toString())).toList();
        // 管理端「选已有记录」只选管理员自己已标注本赛事的记录，避免未经同意公开他人轨迹；
        // 他人轨迹走用户分享+审核。
        var mine = jdbc.queryForList(
            "SELECT id,start_time,distance_m,race_category FROM running_activity WHERE user_id=? AND deleted=FALSE "
                + "AND race_event_id=? ORDER BY start_time DESC", adminUserId, raceId);
        List<Candidate> candidates = new ArrayList<>();
        Map<String, String> candidateCategories = new LinkedHashMap<>();
        for (var r : mine) {
            long id = num(r.get("id"));
            String cat = normalizeCategory(str(r.get("race_category")));
            candidates.add(new Candidate(String.valueOf(id), r.get("start_time").toString(), dbl(r.get("distance_m")), cat, true));
            candidateCategories.put(String.valueOf(id), cat);
        }
        return new AdminRouteView(categories, officialImages(raceId), samples, candidates, candidateCategories);
    }

    @Transactional
    public void adminSetOfficial(long raceId, String category, String imageUrl) {
        requireCategory(raceId, category);
        String image = cleanOfficialImage(imageUrl);
        jdbc.update("INSERT INTO race_route_official(race_id,category,image_url,updated_at) VALUES(?,?,?,CURRENT_TIMESTAMP) "
            + "ON DUPLICATE KEY UPDATE image_url=VALUES(image_url),updated_at=CURRENT_TIMESTAMP", raceId, category, image);
    }

    @Transactional
    public void adminDeleteOfficial(long raceId, String category) {
        jdbc.update("DELETE FROM race_route_official WHERE race_id=? AND category=?", raceId, category);
    }

    /** 管理端上传 GPX/FIT/TCX 解析轨迹点（复用手动导入解析器），直接公开。 */
    @Transactional
    public long adminUploadSample(long adminUserId, long raceId, String category, String fileName, byte[] bytes) {
        requireCategory(raceId, category);
        if (bytes == null || bytes.length == 0) throw new ApiException(400, "请选择轨迹文件");
        if (bytes.length > 30 * 1024 * 1024) throw new ApiException(400, "轨迹文件过大（上限 30MB）");
        FitRouteParser.Route route;
        try {
            String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
            if (name.endsWith(".fit")) route = new FitRouteParser().parse(bytes);
            else if (name.endsWith(".tcx")) route = new XmlRouteParser().parseTcx(bytes);
            else if (name.endsWith(".gpx")) route = new XmlRouteParser().parseGpx(bytes);
            else throw new ApiException(400, "只支持 GPX / FIT / TCX 轨迹文件");
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(400, "轨迹文件解析失败，请确认是有效的 GPX/FIT/TCX 文件"); }
        List<List<Double>> points = new ArrayList<>();
        for (var segment : route.segments())
            for (var p : segment) points.add(List.of(p.latitude(), p.longitude()));
        return insertSample(raceId, category, "ADMIN", adminUserId, null, points, "APPROVED");
    }

    /** 管理端选自己已标注本赛事+组别的记录作为实测样本，直接公开。 */
    @Transactional
    public long adminSampleFromActivity(long adminUserId, long raceId, String category, long activityId) {
        requireCategory(raceId, category);
        var rows = jdbc.queryForList(
            "SELECT race_category FROM running_activity WHERE id=? AND user_id=? AND deleted=FALSE AND race_event_id=?",
            activityId, adminUserId, raceId);
        if (rows.isEmpty() || !category.trim().equals(normalizeCategory(str(rows.get(0).get("race_category")))))
            throw new ApiException(400, "只能选自己已标注到本赛事该组别的记录");
        return insertSample(raceId, category, "ADMIN", adminUserId, activityId,
            activityPoints(adminUserId, activityId), "APPROVED");
    }

    public ReviewPage reviews(String status, int page, int size) {
        String wanted = status == null || status.isBlank() ? "PENDING" : status.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("PENDING", "APPROVED", "REJECTED", "WITHDRAWN").contains(wanted))
            throw new ApiException(400, "status 只支持 PENDING/APPROVED/REJECTED/WITHDRAWN");
        int p = Math.max(1, page), s = Math.min(50, Math.max(1, size));
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM race_route_sample WHERE status=?", Long.class, wanted);
        var items = jdbc.queryForList(
            "SELECT s.id,s.race_id,s.category,s.source,s.point_count,s.distance_m,s.status,s.created_at,s.points_json,"
                + "r.name AS race_name,u.nickname FROM race_route_sample s JOIN race_event r ON r.id=s.race_id "
                + "LEFT JOIN sys_user u ON u.id=s.user_id WHERE s.status=? ORDER BY s.created_at ASC, s.id ASC LIMIT ? OFFSET ?",
            wanted, s, (p - 1) * s).stream().map(r -> new ReviewItem(
            num(r.get("id")), num(r.get("race_id")), str(r.get("race_name")), str(r.get("category")),
            str(r.get("source")), str(r.get("nickname")), num(r.get("point_count")), dbl(r.get("distance_m")),
            str(r.get("status")), r.get("created_at") == null ? null : r.get("created_at").toString(),
            parsePoints(str(r.get("points_json"))))).toList();
        return new ReviewPage(items, total == null ? 0 : total, p, s);
    }

    @Transactional
    public void review(long sampleId, boolean approve) {
        int n = jdbc.update(
            "UPDATE race_route_sample SET status=?,reviewed_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'",
            approve ? "APPROVED" : "REJECTED", sampleId);
        if (n == 0) throw new ApiException(404, "待审核样本不存在或已处理");
    }

    @Transactional
    public void adminDeleteSample(long sampleId) {
        if (jdbc.update("DELETE FROM race_route_sample WHERE id=?", sampleId) == 0)
            throw new ApiException(404, "样本不存在");
    }

    // ---------- 内部 ----------
    private Map<String, Object> raceRow(long raceId) {
        var rows = jdbc.queryForList("SELECT name,race_date,city,city_lat,city_lng,events,route_map_url FROM race_event WHERE id=?", raceId);
        if (rows.isEmpty()) throw new ApiException(404, "赛事不存在");
        return rows.get(0);
    }

    private void requireCategory(long raceId, String category) {
        Map<String, Object> race = raceRow(raceId);
        boolean ok = category != null && RaceMatchService.categories(str(race.get("events"))).stream()
            .anyMatch(c -> c.label().equals(category.trim()));
        if (!ok) throw new ApiException(400, "组别不属于本赛事（请先在赛事项目里填写全程/半程等组别）");
    }

    private Map<String, String> officialImages(long raceId) {
        Map<String, String> map = new LinkedHashMap<>();
        for (var r : jdbc.queryForList("SELECT category,image_url FROM race_route_official WHERE race_id=?", raceId))
            map.put(str(r.get("category")), str(r.get("image_url")));
        return map;
    }

    /** 本人已标注本赛事（自动/手动均可）且有可用轨迹的全部候选，组别归一后分发到各 TAB。 */
    private List<Candidate> myCandidates(long userId, long raceId) {
        Map<String, Object> race = raceRow(raceId);
        // 不按轨迹状态枚举过滤：有轨迹点就能分享，状态只是同步进度标记；
        // 无轨迹的已标注记录也列出并标 hasRoute=false，前端明确提示而不是假装未标注。
        return jdbc.queryForList(
            "SELECT a.id,a.start_time,a.distance_m,a.race_category,rt.point_count,rt.payload_json "
                + "FROM running_activity a "
                + "LEFT JOIN running_activity_route rt ON rt.activity_id=a.id AND rt.user_id=a.user_id "
                + "WHERE a.user_id=? AND a.deleted=FALSE AND a.race_event_id=? ORDER BY a.start_time DESC",
            userId, raceId).stream().map(r -> {
            String cat = normalizeCategory(str(r.get("race_category")));
            if (cat == null) cat = deriveCategory(race, dbl(r.get("distance_m")));
            long pc = r.get("point_count") == null ? 0 : num(r.get("point_count"));
            boolean hasRoute = pc >= 10 || (r.get("payload_json") != null
                && str(r.get("payload_json")).contains("latitude"));
            return new Candidate(String.valueOf(num(r.get("id"))), r.get("start_time").toString(),
                dbl(r.get("distance_m")), cat, hasRoute);
        }).toList();
    }

    /** 组别为空时按距离命中赛事组别推导（容差与自动识别一致）。 */
    private String deriveCategory(Map<String, Object> race, Double distanceM) {
        if (distanceM == null) return null;
        String best = null; double bestRatio = Double.MAX_VALUE;
        for (RaceMatchService.Category c : RaceMatchService.categories(str(race.get("events")))) {
            if (!RaceMatchService.distanceMatches(distanceM, c.distanceM())) continue;
            double ratio = Math.abs(distanceM - c.distanceM()) / c.distanceM();
            if (ratio < bestRatio) { bestRatio = ratio; best = c.label(); }
        }
        return best;
    }

    /** 按自动识别三条件（日期/距离/起点距城市中心≤50km）复核活动是否属于本赛事，命中返回组别。 */
    private String rematchCategory(long userId, long activityId, Map<String, Object> race,
            Map<String, Object> row) {
        if ("MANUAL".equals(str(row.get("race_match_type"))) && row.get("race_event_id") != null)
            return null; // 手动标注到其他赛事不覆盖
        Object raceDate = race.get("race_date");
        Object startTime = row.get("start_time");
        Double distanceM = dbl(row.get("distance_m"));
        if (raceDate == null || startTime == null || distanceM == null) return null;
        java.time.LocalDate date = startTime instanceof java.sql.Timestamp ts
            ? ts.toLocalDateTime().toInstant(java.time.ZoneOffset.UTC)
                .atZone(RaceMatchService.ZONE).toLocalDate()
            : java.time.LocalDateTime.parse(String.valueOf(startTime).replace(' ', 'T'))
                .toInstant(java.time.ZoneOffset.UTC).atZone(RaceMatchService.ZONE).toLocalDate();
        java.time.LocalDate expected = raceDate instanceof java.sql.Date d ? d.toLocalDate()
            : java.time.LocalDate.parse(String.valueOf(raceDate).substring(0, 10));
        if (!date.equals(expected)) return null;
        String category = deriveCategory(race, distanceM);
        if (category == null) return null;
        List<List<Double>> points;
        try { points = activityPoints(userId, activityId); }
        catch (ApiException e) { return null; }
        if (points.isEmpty()) return null;
        Double lat = dbl(race.get("city_lat")), lng = dbl(race.get("city_lng"));
        if (lat == null || lng == null) {
            CityCoordinates.LatLng center = CityCoordinates.of(str(race.get("city")));
            if (center == null) return null;
            lat = center.lat(); lng = center.lng();
        }
        double km = RaceMatchService.haversineKm(points.get(0).get(0), points.get(0).get(1), lat, lng);
        return km <= RaceMatchService.CITY_RADIUS_KM ? category : null;
    }

    /** 组别别名归一：标注存量可能是「半程马拉松/半马/全马/10K」等写法，TAB 组别是全程/半程/N公里。 */
    static String normalizeCategory(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String v = raw.trim();
        if (v.contains("半程") || v.contains("半马")) return "半程";
        if (v.equals("全程") || v.contains("全马") || v.equals("马拉松") || v.equals("全程马拉松")) return "全程";
        var km = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:公里|千米|km|KM|Km|K|k)").matcher(v);
        if (km.find()) {
            double d = Double.parseDouble(km.group(1));
            return (d == Math.floor(d) ? String.valueOf((long) d) : String.valueOf(d)) + "公里";
        }
        return v;
    }

    private MyShare myShare(long userId, long raceId, String category) {
        var rows = jdbc.queryForList(
            "SELECT id,activity_id,status FROM race_route_sample WHERE user_id=? AND race_id=? AND category=? "
                + "AND source='USER' AND status IN ('PENDING','APPROVED') ORDER BY created_at DESC, id DESC LIMIT 1",
            userId, raceId, category);
        if (rows.isEmpty()) return null;
        var r = rows.get(0);
        return new MyShare(num(r.get("id")), r.get("activity_id") == null ? null : String.valueOf(num(r.get("activity_id"))), str(r.get("status")));
    }

    /** 从已保存轨迹快照取点（只取经纬度，心率等采样不进样本）。 */
    private List<List<Double>> activityPoints(long userId, long activityId) {
        var rows = jdbc.queryForList(
            "SELECT payload_json FROM running_activity_route WHERE user_id=? AND activity_id=?",
            userId, activityId);
        if (rows.isEmpty() || rows.get(0).get("payload_json") == null)
            throw new ApiException(400, "该记录无 GPS 轨迹点，无法分享（轨迹未同步完成时请先打开记录详情等轨迹加载后再试）");
        try {
            var root = json.readTree(str(rows.get(0).get("payload_json")));
            List<List<Double>> points = new ArrayList<>();
            for (var segment : root.path("segments"))
                for (var p : segment) {
                    double lat = p.has("latitude") ? p.path("latitude").asDouble(Double.NaN)
                        : p.path("lat").asDouble(Double.NaN);
                    double lng = p.has("longitude") ? p.path("longitude").asDouble(Double.NaN)
                        : p.path("lng").asDouble(Double.NaN);
                    if (Double.isFinite(lat) && Double.isFinite(lng)) points.add(List.of(lat, lng));
                }
            return points;
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(500, "轨迹读取失败"); }
    }

    private long insertSample(long raceId, String category, String source, Long userId, Long activityId,
            List<List<Double>> rawPoints, String status) {
        List<List<Double>> points = cleanPoints(rawPoints);
        if (points.size() < 10) throw new ApiException(400, "轨迹点太少（至少 10 个有效 GPS 点），无法作为实测轨迹");
        String pointsJson;
        try { pointsJson = json.writeValueAsString(points); }
        catch (Exception e) { throw new ApiException(500, "轨迹保存失败"); }
        jdbc.update("INSERT INTO race_route_sample(race_id,category,source,user_id,activity_id,points_json,"
                + "point_count,distance_m,status,created_at,reviewed_at) VALUES(?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP,?)",
            raceId, category, source, userId, activityId, pointsJson, points.size(),
            Math.round(trackDistanceM(points) * 10) / 10.0, status,
            "APPROVED".equals(status) ? new java.sql.Timestamp(System.currentTimeMillis()) : null);
        return jdbc.queryForObject("SELECT MAX(id) FROM race_route_sample", Long.class);
    }

    /** 过滤无效/跳点、去重、抽稀到上限、坐标保留 6 位小数。 */
    static List<List<Double>> cleanPoints(List<List<Double>> raw) {
        List<List<Double>> valid = new ArrayList<>();
        for (List<Double> p : raw) {
            if (p == null || p.size() < 2) continue;
            double lat = p.get(0), lng = p.get(1);
            if (!Double.isFinite(lat) || !Double.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) continue;
            if (lat == 0 && lng == 0) continue;
            if (!valid.isEmpty()) {
                List<Double> last = valid.get(valid.size() - 1);
                double step = haversineM(last.get(0), last.get(1), lat, lng);
                if (step < 1) continue;              // 原地抖动
                if (step > 2000) continue;           // GPS 跳点
            }
            valid.add(List.of(round6(lat), round6(lng)));
        }
        if (valid.size() <= MAX_POINTS) return valid;
        List<List<Double>> sampled = new ArrayList<>(MAX_POINTS);
        for (int i = 0; i < MAX_POINTS; i++)
            sampled.add(valid.get((int) Math.round((double) i * (valid.size() - 1) / (MAX_POINTS - 1))));
        return sampled;
    }

    static double trackDistanceM(List<List<Double>> points) {
        double total = 0;
        for (int i = 1; i < points.size(); i++)
            total += haversineM(points.get(i - 1).get(0), points.get(i - 1).get(1), points.get(i).get(0), points.get(i).get(1));
        return total;
    }

    static double haversineM(double lat1, double lng1, double lat2, double lng2) {
        double r = 6371000, dLat = Math.toRadians(lat2 - lat1), dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    private List<List<Double>> parsePoints(String pointsJson) {
        if (pointsJson == null || pointsJson.isBlank()) return List.of();
        try {
            List<List<Double>> points = new ArrayList<>();
            for (var p : json.readTree(pointsJson)) points.add(List.of(p.get(0).asDouble(), p.get(1).asDouble()));
            return points;
        } catch (Exception e) { return List.of(); }
    }

    private String cleanOfficialImage(String image) {
        if (image == null || image.isBlank()) throw new ApiException(400, "请上传官方路线图或填写图片链接");
        String v = image.trim();
        if (v.length() > 2_000_000) throw new ApiException(400, "官方路线图过大，请压缩后重试");
        if (!v.startsWith("data:image/") && !v.startsWith("https://") && !v.startsWith("http://"))
            throw new ApiException(400, "官方路线图只支持图片上传或 http/https 链接");
        return v;
    }

    private static double round6(double v) { return Math.round(v * 1_000_000) / 1_000_000.0; }
    private static String str(Object v) { return v == null ? null : v.toString(); }
    private static long num(Object v) { return ((Number) v).longValue(); }
    private static Double dbl(Object v) { return v == null ? null : ((Number) v).doubleValue(); }
}
