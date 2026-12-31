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
 * 隐私：points_json 只存 [lat,lng] 或 [lat,lng,海拔m] 轨迹点快照，不含心率/时间/配速；
 * 分圈详情只下发每公里聚合（距离/海拔/爬升/下降/坡度/配速建议），不含分享者任何个人数据；
 * 未审核/已拒绝/已撤回样本的轨迹点不下发普通用户端。
 */
@Service
public class RaceRouteService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final com.running.studio.config.StudioProperties properties;
    public RaceRouteService(JdbcTemplate jdbc, ObjectMapper json,
            com.running.studio.config.StudioProperties properties) {
        this.jdbc = jdbc; this.json = json; this.properties = properties;
    }

    // activityId 用 String：活动 id 是雪花 ID（>2^53），JSON 数字到前端会丢精度导致提交归属校验找不到记录（与活动 DTO 一致）。
    public record Candidate(String activityId, String startTime, Double distanceM, String category, boolean hasRoute) {}
    public record MyShare(long id, String activityId, String status) {}
    /** 分圈一行：只含赛道聚合数据（公里/累计距离/海拔/爬升/下降/坡度/配速建议秒），无分享者个人数据。 */
    public record Split(int km, double cumulativeKm, Double altitudeM, Double ascentM,
        Double descentM, Double gradePercent, Integer paceAdviceSeconds) {}
    /** 跑友实测汇总：已公开样本聚合（多份取平均），只含赛道统计，无个人数据。无海拔样本相关项为 null。 */
    public record MeasuredSummary(int sampleCount, Double avgDistanceKm, Double avgAscentM,
        Double avgDescentM, Double avgMaxAltitudeM, Double avgMinAltitudeM,
        Double avgGradePercent, Double maxGradePercent) {}
    public record CategoryRoute(String category, double distanceM, int sampleCount,
        List<List<Double>> points, String officialImageUrl,
        List<Candidate> myCandidates, MyShare myShare,
        List<Split> splits, List<List<Double>> elevationProfile, boolean hasElevation,
        MeasuredSummary measuredSummary) {}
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
                "SELECT id,user_id,activity_id,points_json,source FROM race_route_sample WHERE race_id=? AND category=? AND status='APPROVED' "
                    + "ORDER BY (source='OFFICIAL') DESC, (source='ADMIN') DESC, created_at ASC, id ASC", raceId, category.label());
            var measured = approved.stream().filter(s -> !"OFFICIAL".equals(str(s.get("source")))).toList();
            List<List<Double>> raw = approved.isEmpty() ? List.of()
                : withElevationBackfill(approved.get(0));
            // 地图只下发 [lat,lng]；海拔只进分圈聚合与剖面，不随轨迹点下发
            List<List<Double>> points = raw.stream().map(pt -> List.of(pt.get(0), pt.get(1))).toList();
            List<Split> splits = raw.isEmpty() ? List.of() : computeSplits(raw);
            List<List<Double>> profile = raw.isEmpty() ? List.of() : elevationProfile(raw);
            result.add(new CategoryRoute(category.label(), category.distanceM(), measured.size(), points,
                official.getOrDefault(category.label(), fallbackOfficial),
                mine.stream().filter(c -> category.label().equals(c.category())).toList(), myShare(userId, raceId, category.label()),
                splits, profile, !profile.isEmpty(), measuredSummary(measured)));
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

    /**
     * AI 查到的官方轨迹文件（GPX/KML/FIT/TCX 直链）下载解析入轨：
     * SSRF 公网校验+逐跳重定向复检、大小上限、距离须与组别匹配（容差同自动识别），
     * 通过才存为 OFFICIAL 样本（同组别旧官方样本替换）；任何失败返回说明不抛异常、不编造坐标。
     */
    @Transactional
    public String importOfficialTrack(long raceId, String category, String url) {
        if (url == null || url.isBlank()) return null;
        try {
            requireCategory(raceId, category);
            byte[] bytes = downloadTrack(url.trim());
            List<List<Double>> points = parseTrackBytes(url.trim(), bytes);
            List<List<Double>> clean = cleanPoints(points);
            if (clean.size() < 10) return category + "官方轨迹文件轨迹点太少，未入轨（链接已保留）";
            double distanceM = trackDistanceM(clean);
            double expected = RaceMatchService.categories(str(raceRow(raceId).get("events"))).stream()
                .filter(c -> c.label().equals(category)).findFirst().map(RaceMatchService.Category::distanceM)
                .orElse(0.0);
            if (expected <= 0 || !RaceMatchService.distanceMatches(distanceM, expected))
                return category + "官方轨迹距离 " + Math.round(distanceM / 100) / 10.0
                    + "km 与组别不符，未入轨（链接已保留）";
            jdbc.update("DELETE FROM race_route_sample WHERE race_id=? AND category=? AND source='OFFICIAL'",
                raceId, category);
            insertSample(raceId, category, "OFFICIAL", null, null, clean, "APPROVED");
            return category + "官方轨迹已下载解析入轨（" + clean.size() + " 点，"
                + Math.round(distanceM / 100) / 10.0 + "km）";
        } catch (Exception error) {
            return category + "官方轨迹入轨失败（"
                + RaceSearchService.describeError(error) + "，链接已保留）";
        }
    }

    /** 轨迹文件下载：手动跟随重定向逐跳 SSRF 复检，流式限长 30MB，浏览器 UA。 */
    static byte[] downloadTrack(String url) throws Exception {
        String current = url;
        var client = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .followRedirects(java.net.http.HttpClient.Redirect.NEVER).build();
        for (int hop = 0; hop <= 4; hop++) {
            RaceSearchService.assertPublicUrl(current);
            var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(current))
                .timeout(java.time.Duration.ofSeconds(30))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
                .header("Accept", "application/gpx+xml,application/vnd.google-earth.kml+xml,application/octet-stream,*/*")
                .GET().build();
            var response = client.send(request, java.net.http.HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                String location = response.headers().firstValue("Location").orElse(null);
                try (var in = response.body()) { in.readAllBytes(); } catch (Exception ignored) {}
                if (location == null || location.isBlank()) throw new ApiException(400, "轨迹链接重定向无地址");
                current = java.net.URI.create(current).resolve(location).toString();
                continue;
            }
            if (status < 200 || status >= 300) {
                try (var in = response.body()) { in.readAllBytes(); } catch (Exception ignored) {}
                throw new ApiException(400, "轨迹文件下载失败 HTTP " + status);
            }
            try (var in = response.body()) {
                byte[] body = in.readNBytes(30 * 1024 * 1024 + 1);
                if (body.length > 30 * 1024 * 1024) throw new ApiException(400, "轨迹文件过大（上限 30MB）");
                if (body.length == 0) throw new ApiException(400, "轨迹文件为空");
                return body;
            }
        }
        throw new ApiException(400, "轨迹链接重定向次数过多");
    }

    /** 按扩展名/内容嗅探解析 GPX/KML/TCX/FIT 为 [lat,lng(,海拔)] 点。 */
    static List<List<Double>> parseTrackBytes(String url, byte[] bytes) {
        String path = url.split("[?#]")[0].toLowerCase(Locale.ROOT);
        String head = new String(bytes, 0, Math.min(bytes.length, 4096),
            java.nio.charset.StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        FitRouteParser.Route route = null;
        if (path.endsWith(".kml") || head.contains("<kml")) return parseKml(bytes);
        if (path.endsWith(".fit")) route = new FitRouteParser().parse(bytes);
        else if (path.endsWith(".tcx") || head.contains("trainingcenterdatabase"))
            route = new XmlRouteParser().parseTcx(bytes);
        else if (path.endsWith(".gpx") || head.contains("<gpx")) {
            // 官方路线 GPX 常无时间戳，手动导入解析器要求时间；先直解析 trkpt/rtept 坐标+海拔
            List<List<Double>> gpx = parseGpxPoints(bytes);
            if (gpx.size() >= 10) return gpx;
            route = new XmlRouteParser().parseGpx(bytes);
        }
        else throw new ApiException(400, "不是 GPX/KML/FIT/TCX 轨迹文件");
        List<List<Double>> points = new ArrayList<>();
        for (var smp : route.samples())
            if (smp.latitude() != null && smp.longitude() != null)
                points.add(smp.altitudeM() == null ? List.of(smp.latitude(), smp.longitude())
                    : List.of(smp.latitude(), smp.longitude(), smp.altitudeM()));
        if (points.size() < 10) {
            points.clear();
            for (var segment : route.segments())
                for (var pt : segment) points.add(List.of(pt.latitude(), pt.longitude()));
        }
        return points;
    }

    /** GPX 坐标直解析：trkpt/rtept/wpt 的 lat/lon 属性与 ele 子元素（无时间也可）。 */
    static List<List<Double>> parseGpxPoints(byte[] bytes) {
        String xml = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        List<List<Double>> points = new ArrayList<>();
        var tag = java.util.regex.Pattern.compile(
            "(?is)<(?:trkpt|rtept|wpt)\\b([^>]*?)(?:/>|>(.*?)</(?:trkpt|rtept|wpt)>)").matcher(xml);
        var lat = java.util.regex.Pattern.compile("(?is)\\blat=\"([-0-9.eE+]+)\"");
        var lon = java.util.regex.Pattern.compile("(?is)\\blon=\"([-0-9.eE+]+)\"");
        var ele = java.util.regex.Pattern.compile("(?is)<ele>\\s*([-0-9.eE+]+)\\s*</ele>");
        while (tag.find()) {
            var la = lat.matcher(tag.group(1)); var lo = lon.matcher(tag.group(1));
            if (!la.find() || !lo.find()) continue;
            double laV = Double.parseDouble(la.group(1)), loV = Double.parseDouble(lo.group(1));
            var e = tag.group(2) == null ? null : ele.matcher(tag.group(2));
            points.add(e != null && e.find()
                ? List.of(laV, loV, Double.parseDouble(e.group(1))) : List.of(laV, loV));
        }
        return points;
    }

    /** KML 解析：LineString/Track 的 coordinates（lng,lat[,海拔] 空格分隔）与 gx:coord。 */
    static List<List<Double>> parseKml(byte[] bytes) {
        String xml = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        List<List<Double>> points = new ArrayList<>();
        var blocks = java.util.regex.Pattern.compile(
            "(?is)<coordinates>(.*?)</coordinates>").matcher(xml);
        while (blocks.find()) {
            for (String token : blocks.group(1).trim().split("\s+")) {
                String[] parts = token.split(",");
                if (parts.length < 2) continue;
                try {
                    double lng = Double.parseDouble(parts[0]), lat = Double.parseDouble(parts[1]);
                    points.add(parts.length > 2
                        ? List.of(lat, lng, Double.parseDouble(parts[2])) : List.of(lat, lng));
                } catch (NumberFormatException ignored) {}
            }
        }
        if (points.size() < 10) {
            var gx = java.util.regex.Pattern.compile(
                "(?is)<gx:coord>\s*([-0-9.eE+]+)\s+([-0-9.eE+]+)(?:\s+([-0-9.eE+]+))?\s*</gx:coord>").matcher(xml);
            while (gx.find()) {
                double lng = Double.parseDouble(gx.group(1)), lat = Double.parseDouble(gx.group(2));
                points.add(gx.group(3) == null ? List.of(lat, lng)
                    : List.of(lat, lng, Double.parseDouble(gx.group(3))));
            }
        }
        return points;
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
        // 采样带海拔（GPX ele / TCX AltitudeMeters / FIT altitude），优先用采样组点存入海拔；
        // 无采样或采样无经纬度时回退轨迹段（只有经纬度，分圈海拔列显「-」不编造）。
        for (var smp : route.samples())
            if (smp.latitude() != null && smp.longitude() != null)
                points.add(smp.altitudeM() == null ? List.of(smp.latitude(), smp.longitude())
                    : List.of(smp.latitude(), smp.longitude(), smp.altitudeM()));
        if (points.size() < 10) {
            points.clear();
            for (var segment : route.segments())
                for (var p : segment) points.add(List.of(p.latitude(), p.longitude()));
        }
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

    /** 从已保存轨迹快照取点（经纬度+海拔，心率/配速/时间等采样不进样本）。 */
    private List<List<Double>> activityPoints(long userId, long activityId) {
        // 采样缓存（samples.json）带海拔，优先用它组点；无采样文件回退轨迹快照 segments（只有经纬度）。
        List<List<Double>> fromSamples = samplePoints(userId, activityId);
        if (fromSamples.size() >= 10) return fromSamples;
        var rows = jdbc.queryForList(
            "SELECT payload_json FROM running_activity_route WHERE user_id=? AND activity_id=?",
            userId, activityId);
        if (rows.isEmpty() || rows.get(0).get("payload_json") == null)
            throw new ApiException(400, "该记录无 GPS 轨迹点，无法分享（轨迹未同步完成时请先打开记录详情等轨迹加载后再试）");
        try {
            var root = json.readTree(str(rows.get(0).get("payload_json")));
            List<List<Double>> points = new ArrayList<>();
            for (var segment : root.path("segments"))
                for (var pt : segment) {
                    double lat = pt.has("latitude") ? pt.path("latitude").asDouble(Double.NaN)
                        : pt.path("lat").asDouble(Double.NaN);
                    double lng = pt.has("longitude") ? pt.path("longitude").asDouble(Double.NaN)
                        : pt.path("lng").asDouble(Double.NaN);
                    if (!Double.isFinite(lat) || !Double.isFinite(lng)) continue;
                    Double alt = pt.hasNonNull("altitudeM") ? pt.path("altitudeM").asDouble()
                        : pt.hasNonNull("altitude") ? pt.path("altitude").asDouble() : null;
                    points.add(alt == null ? List.of(lat, lng) : List.of(lat, lng, alt));
                }
            return points;
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(500, "轨迹读取失败"); }
    }

    /** 读活动采样缓存组 [lat,lng,海拔] 点（只取经纬度与海拔，其余采样字段不读不存）。 */
    private List<List<Double>> samplePoints(long userId, long activityId) {
        try {
            java.nio.file.Path file = properties.dataDirectory().toAbsolutePath().normalize()
                .resolve("activity-routes").resolve(String.valueOf(userId))
                .resolve(activityId + ".samples.json");
            if (!java.nio.file.Files.isRegularFile(file)
                    || java.nio.file.Files.size(file) > 4 * 1024 * 1024) return List.of();
            var root = json.readTree(java.nio.file.Files.readAllBytes(file));
            List<List<Double>> points = new ArrayList<>();
            for (var smp : root.path("samples")) {
                if (!smp.hasNonNull("latitude") || !smp.hasNonNull("longitude")) continue;
                double lat = smp.path("latitude").asDouble(), lng = smp.path("longitude").asDouble();
                points.add(smp.hasNonNull("altitudeM")
                    ? List.of(lat, lng, smp.path("altitudeM").asDouble())
                    : List.of(lat, lng));
            }
            return points;
        } catch (Exception e) { return List.of(); }
    }

    /**
     * 存量样本海拔回填：旧样本 points_json 只有 [lat,lng]；若关联源记录且采样缓存带海拔，
     * 读时按源记录重组带海拔点并写回样本（只补海拔，不改轨迹/归属），之后直接用存量。
     * 无源记录（管理端上传）或源采样无海拔时原样返回，分圈海拔列显「-」。
     */
    private List<List<Double>> withElevationBackfill(Map<String, Object> sample) {
        List<List<Double>> points = parsePoints(str(sample.get("points_json")));
        boolean hasAlt = points.stream().anyMatch(pt -> pt.size() > 2);
        if (hasAlt || sample.get("activity_id") == null || sample.get("user_id") == null) return points;
        try {
            List<List<Double>> fresh = cleanPoints(activityPoints(
                num(sample.get("user_id")), num(sample.get("activity_id"))));
            if (fresh.size() < 10 || fresh.stream().noneMatch(pt -> pt.size() > 2)) return points;
            jdbc.update("UPDATE race_route_sample SET points_json=?,point_count=?,distance_m=? WHERE id=?",
                json.writeValueAsString(fresh), fresh.size(),
                Math.round(trackDistanceM(fresh) * 10) / 10.0, num(sample.get("id")));
            return fresh;
        } catch (Exception e) { return points; }
    }

    /**
     * 跑友实测汇总：对该组别全部已公开样本逐份计算后取平均。
     * 平均坡度 = 累计爬升 / 实测距离；最大坡度 = 该份分圈坡度绝对值最大者（与分圈口径一致）。
     * 无海拔的样本只计入距离平均，海拔相关项只平均有海拔的样本；全无海拔时为 null。
     */
    private MeasuredSummary measuredSummary(List<Map<String, Object>> approved) {
        if (approved.isEmpty()) return null;
        double distSum = 0; int distN = 0;
        double ascSum = 0, descSum = 0, maxAltSum = 0, minAltSum = 0, avgGradeSum = 0, maxGradeSum = 0;
        int altN = 0;
        for (Map<String, Object> sample : approved) {
            List<List<Double>> pts = withElevationBackfill(sample);
            if (pts.size() < 2) continue;
            double distM = trackDistanceM(pts);
            if (distM <= 0) continue;
            distSum += distM; distN++;
            List<Split> sp = computeSplits(pts);
            if (sp.stream().anyMatch(x -> x.ascentM() != null)) {
                double asc = sp.stream().mapToDouble(x -> x.ascentM() == null ? 0 : x.ascentM()).sum();
                double desc = sp.stream().mapToDouble(x -> x.descentM() == null ? 0 : x.descentM()).sum();
                double maxAlt = pts.stream().filter(pt -> pt.size() > 2).mapToDouble(pt -> pt.get(2)).max().orElse(0);
                double minAlt = pts.stream().filter(pt -> pt.size() > 2).mapToDouble(pt -> pt.get(2)).min().orElse(0);
                double maxGrade = sp.stream().filter(x -> x.gradePercent() != null)
                    .mapToDouble(x -> Math.abs(x.gradePercent())).max().orElse(0);
                ascSum += asc; descSum += desc; maxAltSum += maxAlt; minAltSum += minAlt;
                avgGradeSum += asc / distM * 100; maxGradeSum += maxGrade; altN++;
            }
        }
        if (distN == 0) return null;
        return new MeasuredSummary(approved.size(), round2(distSum / distN / 1000),
            altN == 0 ? null : round1(ascSum / altN), altN == 0 ? null : round1(descSum / altN),
            altN == 0 ? null : round1(maxAltSum / altN), altN == 0 ? null : round1(minAltSum / altN),
            altN == 0 ? null : round2(avgGradeSum / altN), altN == 0 ? null : round1(maxGradeSum / altN));
    }

    // ---------- 分圈详情（只下发聚合，无分享者个人数据） ----------
    /**
     * 每公里分圈：距离按轨迹点累计（haversine），海拔取公里边界插值，
     * 爬升/下降为该公里内海拔正/负差累计（1m 滞回滤噪，与导入解析一致），
     * 坡度 = 净高差 / 该段距离；配速建议按 Minetti 能耗模型、以平地 5'00"/km 为基准换算增减秒。
     * 末段不足 1km 且 >50m 时单独一行（累计距离为实际值）；无海拔时相关列为 null（前端显「-」）。
     */
    static List<Split> computeSplits(List<List<Double>> points) {
        int n = points.size();
        if (n < 2) return List.of();
        double[] cum = new double[n];
        for (int i = 1; i < n; i++)
            cum[i] = cum[i - 1] + haversineM(points.get(i - 1).get(0), points.get(i - 1).get(1),
                points.get(i).get(0), points.get(i).get(1));
        double total = cum[n - 1];
        if (total < 100) return List.of();
        List<Double> bounds = new ArrayList<>();
        for (double b = 1000; b < total - 50; b += 1000) bounds.add(b);
        bounds.add(total);
        List<Split> splits = new ArrayList<>();
        double prevBound = 0;
        for (int k = 0; k < bounds.size(); k++) {
            double bound = bounds.get(k);
            Double altStart = altitudeAt(points, cum, prevBound);
            Double altEnd = altitudeAt(points, cum, bound);
            Double ascent = null, descent = null, grade = null;
            Integer advice = null;
            if (altStart != null && altEnd != null) {
                double[] upDown = ascentDescent(points, cum, prevBound, bound, altStart, altEnd);
                ascent = round1(upDown[0]); descent = round1(upDown[1]);
                grade = round1((altEnd - altStart) / (bound - prevBound) * 100);
                advice = paceAdviceSeconds((altEnd - altStart) / (bound - prevBound));
            }
            splits.add(new Split(k + 1, round2(bound / 1000),
                altEnd == null ? null : round1(altEnd), ascent, descent, grade, advice));
            prevBound = bound;
        }
        return splits;
    }

    /** 海拔剖面：[累计km, 海拔m] 抽稀到 ≤400 点；无海拔返回空（前端给无海拔提示）。 */
    static List<List<Double>> elevationProfile(List<List<Double>> points) {
        int n = points.size();
        List<List<Double>> profile = new ArrayList<>();
        double cum = 0;
        for (int i = 0; i < n; i++) {
            if (i > 0) cum += haversineM(points.get(i - 1).get(0), points.get(i - 1).get(1),
                points.get(i).get(0), points.get(i).get(1));
            if (points.get(i).size() > 2)
                profile.add(List.of(round2(cum / 1000), round1(points.get(i).get(2))));
        }
        if (profile.size() < 2) return List.of();
        if (profile.size() <= 400) return profile;
        List<List<Double>> sampled = new ArrayList<>(400);
        for (int i = 0; i < 400; i++)
            sampled.add(profile.get((int) Math.round((double) i * (profile.size() - 1) / 399)));
        return sampled;
    }

    private static Double altitudeAt(List<List<Double>> points, double[] cum, double distM) {
        int n = points.size();
        if (distM <= 0) return points.get(0).size() > 2 ? points.get(0).get(2) : null;
        for (int i = 1; i < n; i++) {
            if (cum[i] < distM) continue;
            List<Double> a = points.get(i - 1), b = points.get(i);
            if (a.size() <= 2 || b.size() <= 2) return null;
            double span = cum[i] - cum[i - 1];
            double t = span <= 0 ? 0 : (distM - cum[i - 1]) / span;
            return a.get(2) + (b.get(2) - a.get(2)) * t;
        }
        return points.get(n - 1).size() > 2 ? points.get(n - 1).get(2) : null;
    }

    /** 段内爬升/下降：1m 滞回，只在海拔相对参考点移动 ≥1m 时累计，滤 GPS 海拔抖动。 */
    private static double[] ascentDescent(List<List<Double>> points, double[] cum,
            double fromM, double toM, double altStart, double altEnd) {
        double up = 0, down = 0, reference = altStart;
        for (int i = 0; i < points.size(); i++) {
            if (cum[i] <= fromM || cum[i] >= toM || points.get(i).size() <= 2) continue;
            double alt = points.get(i).get(2), diff = alt - reference;
            if (diff >= 1) { up += diff; reference = alt; }
            else if (diff <= -1) { down += -diff; reference = alt; }
        }
        double tail = altEnd - reference;
        if (tail >= 1) up += tail; else if (tail <= -1) down += -tail;
        return new double[] {up, down};
    }

    /**
     * 配速建议：Minetti 能耗模型 Cr(坡度) 与平地 Cr(0)=3.6 的比值，
     * 以平地配速 5'00"/km（300 秒）为基准换算每公里增减秒数（上坡为正=放慢，下坡为负=可提速）。
     * 例：+1% 坡约 +16s，-1% 坡约 -16s，+0.2% 约 +3s。
     */
    static int paceAdviceSeconds(double gradeFraction) {
        double i = Math.max(-0.45, Math.min(0.45, gradeFraction));
        double cost = 155.4 * Math.pow(i, 5) - 30.4 * Math.pow(i, 4) - 43.3 * Math.pow(i, 3)
            + 46.3 * i * i + 19.5 * i + 3.6;
        return (int) Math.round(300 * (cost / 3.6 - 1));
    }

    private static double round1(double v) { return Math.round(v * 10) / 10.0; }
    private static double round2(double v) { return Math.round(v * 100) / 100.0; }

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
            valid.add(p.size() > 2 && p.get(2) != null && Double.isFinite(p.get(2))
                ? List.of(round6(lat), round6(lng), round1(p.get(2)))
                : List.of(round6(lat), round6(lng)));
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
            for (var p : json.readTree(pointsJson))
                points.add(p.size() > 2 && !p.get(2).isNull()
                    ? List.of(p.get(0).asDouble(), p.get(1).asDouble(), p.get(2).asDouble())
                    : List.of(p.get(0).asDouble(), p.get(1).asDouble()));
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
