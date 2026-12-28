package com.running.studio.race;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 赛事自动识别与标注（2026-12-28 批次1）。
 *
 * <p>保守匹配规则，三条全满足才自动标注：
 * <ol>
 *   <li>日期：活动开始时间（Asia/Shanghai 自然日）= race_event.race_date；</li>
 *   <li>距离：活动距离命中赛事组别（解析 events：马拉松 42.195km / 半程 21.0975km /
 *       N 公里 / NK 等），容差取 ±5% 与 ±1km 的较大者
 *       （全程 ±2.11km、半程 ±1.05km、10K/5K ±1km）；</li>
 *   <li>地点：轨迹起点距赛事城市中心 ≤50km（城市中心坐标见 {@link CityCoordinates}，
 *       race_event.city_lat/city_lng 优先）。无轨迹不自动标（证据不足）。</li>
 * </ol>
 * 同日多场候选同时命中（同城多赛、或邻近城市半径重叠）不自动标，宁缺毋滥。
 * 手动标注（MANUAL）与手动取消（race_match_dismissed）永不被自动覆盖；
 * 自动标注（AUTO）在活动数据更新后会重新评估，不再命中则清除。
 * AI 用户的生成记录不参与自动识别。
 */
@Service
public class RaceMatchService {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    /** 起点距城市中心的最大半径：覆盖横琴（距珠海中心约 15km）等市辖区/新区赛事。 */
    static final double CITY_RADIUS_KM = 50.0;
    private static final List<String> RUN_TYPES = List.of("OUTDOOR_RUN", "TRAIL_RUN");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public RaceMatchService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public record Category(String label, double distanceM) {}
    public record Candidate(long raceId, String name, String shortName, LocalDate raceDate,
                            String city, Double cityLat, Double cityLng, String events) {}
    public record Match(long raceId, String category) {}
    public record RescanResult(int scanned, int matched, int newlyTagged) {}
    public record RaceOption(long id, String name, String shortName, LocalDate raceDate,
                             String city, String events, List<Category> categories, String derivedCategory) {}
    public record TagEligibility(boolean eligible, String category, String city, List<RaceOption> options) {}

    // ---------- 纯逻辑（可单测） ----------

    private static final Pattern KM_PATTERN =
        Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:公里|千米|km|KM|Km)");
    private static final Pattern K_PATTERN =
        Pattern.compile("(?i)(\\d+(?:\\.\\d+)?)\\s*K(?![a-zA-Z])");

    /** 解析 events 组别，如「马拉松、半程马拉松、10公里」→ 全程/半程/10公里。无法识别的组别跳过不猜。 */
    public static List<Category> categories(String events) {
        Map<String, Category> found = new LinkedHashMap<>();
        if (events == null || events.isBlank()) return List.of();
        for (String raw : events.split("[、,，/;；|+]")) {
            String token = raw.trim();
            if (token.isEmpty() || token.contains("轮椅")) continue; // 竞速轮椅非跑步组别
            if (token.contains("半程") || token.contains("半马")) {
                found.putIfAbsent("半程", new Category("半程", 21097.5));
                continue;
            }
            Matcher km = KM_PATTERN.matcher(token);
            Matcher k = K_PATTERN.matcher(token);
            if (km.find()) {
                double distance = Double.parseDouble(km.group(1));
                if (distance > 0 && distance <= 200)
                    found.putIfAbsent(label(distance), new Category(label(distance), distance * 1000));
                continue;
            }
            if (k.find()) {
                double distance = Double.parseDouble(k.group(1));
                if (distance > 0 && distance <= 200)
                    found.putIfAbsent(label(distance), new Category(label(distance), distance * 1000));
                continue;
            }
            if (token.contains("马拉松") || token.contains("全程") || token.contains("全马")) {
                found.putIfAbsent("全程", new Category("全程", 42195));
            }
            // 迷你/欢乐跑等无明确距离的组别不参与自动匹配，手动标注仍可选全程/半程等已解析组别
        }
        return List.copyOf(found.values());
    }

    private static String label(double km) {
        return (km == Math.floor(km) ? String.valueOf((long) km) : String.valueOf(km)) + "公里";
    }

    /** 距离容差：±5% 与 ±1km 取大。 */
    public static boolean distanceMatches(double activityM, double categoryM) {
        double tolerance = Math.max(categoryM * 0.05, 1000.0);
        return Math.abs(activityM - categoryM) <= tolerance;
    }

    public static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1), dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
            * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6371.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /**
     * 对一条活动在候选赛事中做判定。候选应已按 race_date 过滤（这里再校验一次）。
     * 恰好一场命中才返回；零场或多场返回空（多场不自动标）。
     */
    public static Optional<Match> decide(LocalDate activityDate, double distanceM,
                                         Double startLat, Double startLng,
                                         List<Candidate> candidates) {
        if (activityDate == null || distanceM <= 0 || startLat == null || startLng == null)
            return Optional.empty();
        List<Match> hits = new ArrayList<>();
        for (Candidate race : candidates) {
            if (!activityDate.equals(race.raceDate())) continue;
            Double lat = race.cityLat(), lng = race.cityLng();
            if (lat == null || lng == null) {
                CityCoordinates.LatLng center = CityCoordinates.of(race.city());
                if (center == null) continue; // 城市坐标未知不猜
                lat = center.lat(); lng = center.lng();
            }
            if (haversineKm(startLat, startLng, lat, lng) > CITY_RADIUS_KM) continue;
            Category best = null;
            double bestRatio = Double.MAX_VALUE;
            for (Category category : categories(race.events())) {
                if (!distanceMatches(distanceM, category.distanceM())) continue;
                double ratio = Math.abs(distanceM - category.distanceM()) / category.distanceM();
                if (ratio < bestRatio) { bestRatio = ratio; best = category; }
            }
            if (best != null) hits.add(new Match(race.raceId(), best.label()));
        }
        return hits.size() == 1 ? Optional.of(hits.get(0)) : Optional.empty();
    }

    // ---------- 落库 ----------

    private boolean isAiUser(long userId) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM ai_user_config WHERE user_id=?", Integer.class, userId);
        return count != null && count > 0;
    }

    /** 轨迹起点：running_activity_route.payload_json 第一段第一个有效坐标点。无轨迹返回 null。 */
    private double[] routeStart(long userId, long activityId) {
        var rows = jdbc.queryForList(
            "SELECT payload_json FROM running_activity_route WHERE user_id=? AND activity_id=? AND status='AVAILABLE'",
            userId, activityId);
        if (rows.isEmpty() || rows.get(0).get("payload_json") == null) return null;
        try {
            JsonNode segments = json.readTree(String.valueOf(rows.get(0).get("payload_json"))).path("segments");
            for (JsonNode segment : segments) {
                for (JsonNode point : segment) {
                    double lat = point.path("latitude").asDouble(Double.NaN);
                    double lng = point.path("longitude").asDouble(Double.NaN);
                    if (Double.isFinite(lat) && Double.isFinite(lng)
                            && Math.abs(lat) <= 90 && Math.abs(lng) <= 180 && (lat != 0 || lng != 0))
                        return new double[] {lat, lng};
                }
            }
        } catch (Exception ignored) {
            // 轨迹缓存损坏按无轨迹处理，不阻断同步
        }
        return null;
    }

    private List<Candidate> candidatesOn(LocalDate date) {
        return jdbc.query(
            "SELECT id,name,short_name,race_date,city,city_lat,city_lng,events FROM race_event WHERE race_date=?",
            (row, i) -> new Candidate(row.getLong("id"), row.getString("name"), row.getString("short_name"),
                row.getDate("race_date") == null ? null : row.getDate("race_date").toLocalDate(),
                row.getString("city"),
                row.getObject("city_lat") == null ? null : row.getDouble("city_lat"),
                row.getObject("city_lng") == null ? null : row.getDouble("city_lng"),
                row.getString("events")),
            Date.valueOf(date));
    }

    /**
     * 对一条活动尝试自动匹配（同步/导入写入或轨迹落库后调用）。
     * 返回 true 表示本次新标注或标注发生变化。任何异常都吞掉，绝不阻断同步主流程。
     */
    public boolean tryMatch(long userId, long activityId) {
        try {
            return matchOne(userId, activityId);
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean matchOne(long userId, long activityId) {
        var rows = jdbc.queryForList(
            "SELECT sport_type,start_time,distance_m,race_event_id,race_category,race_match_type,race_match_dismissed "
                + "FROM running_activity WHERE id=? AND user_id=? AND deleted=FALSE",
            activityId, userId);
        if (rows.isEmpty()) return false;
        Map<String, Object> row = rows.get(0);
        if ("MANUAL".equals(row.get("race_match_type"))) return false; // 手动标注不覆盖
        if (com.running.studio.common.DbValues.bool(row.get("race_match_dismissed"))) return false; // 手动取消不再自动标
        if (!RUN_TYPES.contains(String.valueOf(row.get("sport_type")))) return false;
        if (isAiUser(userId)) return false; // AI 生成记录不参与
        Object startTime = row.get("start_time");
        Object distance = row.get("distance_m");
        if (startTime == null || distance == null) return false;
        LocalDateTime startUtc = startTime instanceof Timestamp ts
            ? ts.toLocalDateTime() : LocalDateTime.parse(String.valueOf(startTime).replace(' ', 'T'));
        LocalDate date = startUtc.toInstant(ZoneOffset.UTC).atZone(ZONE).toLocalDate();
        double[] start = routeStart(userId, activityId);
        Optional<Match> match = start == null ? Optional.empty()
            : decide(date, ((Number) distance).doubleValue(), start[0], start[1], candidatesOn(date));
        Long currentRace = row.get("race_event_id") == null ? null : ((Number) row.get("race_event_id")).longValue();
        String currentCategory = row.get("race_category") == null ? null : String.valueOf(row.get("race_category"));
        if (match.isPresent()) {
            if (currentRace != null && currentRace == match.get().raceId()
                    && match.get().category().equals(currentCategory)) return false; // 幂等
            jdbc.update("UPDATE running_activity SET race_event_id=?,race_category=?,race_match_type='AUTO',"
                    + "updated_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=? AND deleted=FALSE "
                    + "AND (race_match_type IS NULL OR race_match_type='AUTO') AND race_match_dismissed=FALSE",
                match.get().raceId(), match.get().category(), activityId, userId);
            return true;
        }
        // 不再命中：只清除此前自动标注，手动标注已在上方返回
        if (currentRace != null && "AUTO".equals(row.get("race_match_type"))) {
            jdbc.update("UPDATE running_activity SET race_event_id=NULL,race_category=NULL,race_match_type=NULL,"
                    + "updated_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=? AND race_match_type='AUTO'",
                activityId, userId);
            return true;
        }
        return false;
    }

    /** 存量补匹配：扫描本人全部跑步记录幂等补标，不覆盖手动标注/手动取消。 */
    @Transactional
    public RescanResult rescan(long userId) {
        if (isAiUser(userId)) return new RescanResult(0, 0, 0);
        List<Long> ids = jdbc.queryForList(
            "SELECT id FROM running_activity WHERE user_id=? AND deleted=FALSE "
                + "AND sport_type IN ('OUTDOOR_RUN','TRAIL_RUN') "
                + "AND (race_match_type IS NULL OR race_match_type='AUTO') AND race_match_dismissed=FALSE "
                + "ORDER BY start_time DESC",
            Long.class, userId);
        int newly = 0;
        for (Long id : ids) {
            // 只统计「从无标注到有标注」；AUTO 标注变更/清除不算新增
            Integer before = jdbc.queryForObject(
                "SELECT COUNT(*) FROM running_activity WHERE id=? AND race_event_id IS NOT NULL",
                Integer.class, id);
            boolean changed = tryMatch(userId, id);
            if (changed && (before == null || before == 0)) {
                Integer after = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM running_activity WHERE id=? AND race_event_id IS NOT NULL",
                    Integer.class, id);
                if (after != null && after > 0) newly++;
            }
        }
        Integer matched = jdbc.queryForObject(
            "SELECT COUNT(*) FROM running_activity WHERE user_id=? AND deleted=FALSE AND race_event_id IS NOT NULL",
            Integer.class, userId);
        return new RescanResult(ids.size(), matched == null ? 0 : matched, newly);
    }

    /** 按距离在赛事组别中定组别（容差同自动匹配），不命中返回 null。 */
    static String categoryForDistance(List<Category> categories, double distanceM) {
        String best = null; double bestRatio = Double.MAX_VALUE;
        for (Category c : categories) {
            if (!distanceMatches(distanceM, c.distanceM())) continue;
            double ratio = Math.abs(distanceM - c.distanceM()) / c.distanceM();
            if (ratio < bestRatio) { bestRatio = ratio; best = c.label(); }
        }
        return best;
    }

    private record ActivityFacts(LocalDate date, double distanceM, double[] start) {}

    /** 活动事实：跑步类型、日期、距离、GPS 起点；任一缺失返回 null（不满足标注条件）。 */
    private ActivityFacts activityFacts(long userId, long activityId) {
        var rows = jdbc.queryForList(
            "SELECT sport_type,start_time,distance_m FROM running_activity "
                + "WHERE id=? AND user_id=? AND deleted=FALSE", activityId, userId);
        if (rows.isEmpty()) return null;
        Map<String, Object> row = rows.get(0);
        if (!RUN_TYPES.contains(String.valueOf(row.get("sport_type")))) return null;
        if (row.get("start_time") == null || row.get("distance_m") == null) return null;
        Object startTime = row.get("start_time");
        LocalDateTime startUtc = startTime instanceof Timestamp ts
            ? ts.toLocalDateTime() : LocalDateTime.parse(String.valueOf(startTime).replace(' ', 'T'));
        LocalDate date = startUtc.toInstant(ZoneOffset.UTC).atZone(ZONE).toLocalDate();
        double[] start = routeStart(userId, activityId);
        if (start == null) return null; // 无 GPS 轨迹不满足标注条件
        return new ActivityFacts(date, ((Number) row.get("distance_m")).doubleValue(), start);
    }

    /** 同日、同城（起点距城市中心≤50km）、距离命中组别的赛事选项；组别按距离定。 */
    private List<RaceOption> eligibleOptions(ActivityFacts facts, String keyword) {
        String kw = keyword == null ? "" : keyword.trim();
        List<RaceOption> result = new ArrayList<>();
        for (Candidate race : candidatesOn(facts.date())) {
            Double lat = race.cityLat(), lng = race.cityLng();
            if (lat == null || lng == null) {
                CityCoordinates.LatLng center = CityCoordinates.of(race.city());
                if (center == null) continue;
                lat = center.lat(); lng = center.lng();
            }
            if (haversineKm(facts.start()[0], facts.start()[1], lat, lng) > CITY_RADIUS_KM) continue;
            List<Category> cats = categories(race.events());
            String derived = categoryForDistance(cats, facts.distanceM());
            if (derived == null) continue;
            if (!kw.isEmpty() && !(race.name() != null && race.name().contains(kw))
                    && !(race.city() != null && race.city().contains(kw))
                    && !(race.shortName() != null && race.shortName().contains(kw))) continue;
            result.add(new RaceOption(race.raceId(), race.name(), race.shortName(), race.raceDate(),
                race.city(), race.events(), cats, derived));
        }
        return result;
    }

    /**
     * 手动标注资格：距离达到组别标准、活动日期对应、GPS 轨迹存在、
     * 马历该日期有同城赛事——全满足才 eligible（前端据此显示标注按钮）。
     */
    public TagEligibility tagEligibility(long userId, long activityId) {
        ActivityFacts facts = activityFacts(userId, activityId);
        if (facts == null) return new TagEligibility(false, null, null, List.of());
        List<RaceOption> options = eligibleOptions(facts, "");
        if (options.isEmpty()) return new TagEligibility(false, null, null, List.of());
        return new TagEligibility(true, options.get(0).derivedCategory(), options.get(0).city(), options);
    }

    /** 标注弹窗赛事列表：只能是同城（GPS 判定）、同年同日、距离达标的赛事。 */
    public List<RaceOption> optionsForActivity(long userId, long activityId, String keyword) {
        ActivityFacts facts = activityFacts(userId, activityId);
        if (facts == null) return List.of();
        return eligibleOptions(facts, keyword);
    }

    /**
     * 手动标注/修改标注，规则收紧：GPS 存在、赛事日期=活动日期、赛事城市与轨迹起点同城、
     * 距离达到组别标准；组别按距离自动定，提交的 category 不采信。
     */
    @Transactional
    public void manualTag(long userId, long activityId, long raceId, String ignoredCategory) {
        ActivityFacts facts = activityFacts(userId, activityId);
        if (facts == null)
            throw new ApiException(400, "这条记录不满足赛事标注条件（需跑步记录、带 GPS 轨迹且距离达到组别标准）");
        var races = jdbc.queryForList(
            "SELECT name,race_date,city,city_lat,city_lng,events FROM race_event WHERE id=?", raceId);
        if (races.isEmpty()) throw new ApiException(404, "赛事不存在");
        Map<String, Object> race = races.get(0);
        Object raceDate = race.get("race_date");
        LocalDate expected = raceDate instanceof Date d ? d.toLocalDate()
            : raceDate == null ? null : LocalDate.parse(String.valueOf(raceDate).substring(0, 10));
        if (expected == null || !expected.equals(facts.date()))
            throw new ApiException(400, "只能标注活动当天（" + facts.date() + "）的赛事");
        Double lat = race.get("city_lat") == null ? null : ((Number) race.get("city_lat")).doubleValue();
        Double lng = race.get("city_lng") == null ? null : ((Number) race.get("city_lng")).doubleValue();
        if (lat == null || lng == null) {
            CityCoordinates.LatLng center = CityCoordinates.of(
                race.get("city") == null ? null : String.valueOf(race.get("city")));
            if (center == null) throw new ApiException(400, "该赛事城市坐标未知，无法判定是否同城");
            lat = center.lat(); lng = center.lng();
        }
        if (haversineKm(facts.start()[0], facts.start()[1], lat, lng) > CITY_RADIUS_KM)
            throw new ApiException(400, "只能标注轨迹所在城市的赛事（该赛事在"
                + String.valueOf(race.get("city")) + "，与轨迹起点不在同一城市）");
        String chosen = categoryForDistance(
            categories(race.get("events") == null ? null : String.valueOf(race.get("events"))),
            facts.distanceM());
        if (chosen == null)
            throw new ApiException(400, "这条记录的距离未达到该赛事任一组别标准，无法标注");
        jdbc.update("UPDATE running_activity SET race_event_id=?,race_category=?,race_match_type='MANUAL',"
                + "race_match_dismissed=FALSE,updated_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=? AND deleted=FALSE",
            raceId, chosen, activityId, userId);
    }

    /** 手动取消标注：清除并置 dismissed，之后不再自动标注。 */
    @Transactional
    public void dismiss(long userId, long activityId) {
        int changed = jdbc.update(
            "UPDATE running_activity SET race_event_id=NULL,race_category=NULL,race_match_type=NULL,"
                + "race_match_dismissed=TRUE,updated_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=? AND deleted=FALSE",
            activityId, userId);
        if (changed == 0) throw new ApiException(404, "运动记录不存在");
    }

    /** 手动标注的赛事搜索下拉：关键词匹配名称/城市；给活动日期时按日期接近度排序。 */
    public List<RaceOption> options(String keyword, LocalDate nearDate) {
        String kw = keyword == null ? "" : keyword.trim();
        var rows = jdbc.queryForList(
            "SELECT id,name,short_name,race_date,city,events FROM race_event "
                + "WHERE (?='' OR name LIKE CONCAT('%',?,'%') OR city LIKE CONCAT('%',?,'%') "
                + "OR short_name LIKE CONCAT('%',?,'%')) "
                + "ORDER BY race_date IS NULL, "
                + (nearDate == null ? "race_date DESC" : "ABS(DATEDIFF(race_date,?)) ASC, race_date DESC")
                + " LIMIT 50",
            nearDate == null
                ? new Object[] {kw, kw, kw, kw}
                : new Object[] {kw, kw, kw, kw, Date.valueOf(nearDate)});
        List<RaceOption> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String events = row.get("events") == null ? null : String.valueOf(row.get("events"));
            Object raceDate = row.get("race_date");
            result.add(new RaceOption(
                ((Number) row.get("id")).longValue(),
                row.get("name") == null ? null : String.valueOf(row.get("name")),
                row.get("short_name") == null ? null : String.valueOf(row.get("short_name")),
                raceDate == null ? null : ((Date) raceDate).toLocalDate(),
                row.get("city") == null ? null : String.valueOf(row.get("city")),
                events, categories(events), null));
        }
        return result;
    }

    /** 活动 View 用的赛事名（短名优先由前端决定，这里两个都给）。 */
    public Map<String, String> raceNames(Long raceId) {
        if (raceId == null) return Map.of();
        var rows = jdbc.queryForList("SELECT name,short_name FROM race_event WHERE id=?", raceId);
        if (rows.isEmpty()) return Map.of();
        Map<String, String> names = new LinkedHashMap<>();
        if (rows.get(0).get("name") != null) names.put("name", String.valueOf(rows.get(0).get("name")));
        if (rows.get(0).get("short_name") != null) names.put("shortName", String.valueOf(rows.get(0).get("short_name")));
        return names;
    }
}
