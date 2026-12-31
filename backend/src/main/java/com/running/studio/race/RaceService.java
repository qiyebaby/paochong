package com.running.studio.race;

import com.running.studio.common.ApiException;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 马拉松赛事日历：赛事库只认官方源，查不到标待官方确认；报名状态按日期自动推导。 */
@Service
public class RaceService {
    private final JdbcTemplate jdbc;
    public RaceService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Race(long id, String name, String shortName, String edition, LocalDate raceDate,
        String startTime, String province, String city, String district, String countryRegion,
        String startPoint, String finishPoint, String events, Integer scale,
        String levelWa, String levelCaa, String status, LocalDate registrationStart,
        LocalDate registrationEnd, LocalDate lotteryDate, LocalDate paymentDeadline,
        String entryFee, String officialWebsite, String registrationUrl, String routeMapUrl,
        String statusNote, String sourceUrl, String imageUrl, String landmark, String sourceVerifiedAt, boolean favorite,
        Double cityLat, Double cityLng, String courseIntro, String elevationGain, String cutoffTime, boolean hasRoute, String seriesKey, String intro,
        String routePageUrl, String routeDescription, String fullRouteTrackUrl, String halfRouteTrackUrl) {}
    public record Announcement(long id, long raceId, String category, String title, String url,
        String sourceName, LocalDate publishedAt, boolean official) {}
    public record Board(List<Race> races, List<String> provinces, long monthCount, long upcomingCount,
        long yearCount, long finishedCount, String updatedAt) {}
    public record Detail(Race race, List<Announcement> announcements, List<Edition> editions) {}
    /** 同系列其他年份届次（年份切换用）：label 按真实数据，实测优先，其次官方资料，否则仅赛历。 */
    public record Edition(long id, Integer year, String name, LocalDate raceDate,
        int sampleCount, boolean hasOfficial, String label, boolean current) {}
    public record Reminder(long raceId, String raceName, String type, LocalDate dueDate, long daysLeft) {}
    public record MyRaces(List<Race> favorites, List<Reminder> reminders) {}
    public record RaceInput(String name, String shortName, String edition, LocalDate raceDate, String startTime,
        String province, String city, String district, String countryRegion, String startPoint, String finishPoint,
        String events, Integer scale, String levelWa, String levelCaa, String statusOverride,
        LocalDate registrationStart, LocalDate registrationEnd, LocalDate lotteryDate, LocalDate paymentDeadline,
        String entryFee, String officialWebsite, String registrationUrl, String routeMapUrl, String statusNote,
        String sourceUrl, String imageUrl, String landmark, String courseIntro, String elevationGain, String cutoffTime, String seriesKey, String intro,
        String routePageUrl, String routeDescription, String fullRouteTrackUrl, String halfRouteTrackUrl) {}
    public record AnnouncementInput(String category, String title, String url, String sourceName,
        LocalDate publishedAt, Boolean official) {}

    static LocalDate today() { return LocalDate.now(ZoneId.of("Asia/Shanghai")); }

    /**
     * 近期赛事/全部赛事/我的收藏统一排序：今天及以后未举办在前、日期近的在前（升序），
     * 同日有轨迹优先；已完赛排后面、最近完赛在前（降序），同日有轨迹优先；无日期最后。
     */
    static Comparator<Race> raceOrder(LocalDate today) {
        return (a, b) -> {
            int ga = group(a, today), gb = group(b, today);
            if (ga != gb) return Integer.compare(ga, gb);
            if (a.raceDate() != null && b.raceDate() != null) {
                int byDate = ga == 1 ? b.raceDate().compareTo(a.raceDate())
                                      : a.raceDate().compareTo(b.raceDate());
                if (byDate != 0) return byDate;
            }
            if (a.hasRoute() != b.hasRoute()) return a.hasRoute() ? -1 : 1;
            return Long.compare(a.id(), b.id());
        };
    }
    private static int group(Race r, LocalDate today) {
        if (r.raceDate() == null) return 2;
        return r.raceDate().isBefore(today) ? 1 : 0;
    }

    static String deriveStatus(String override, LocalDate raceDate, LocalDate regStart, LocalDate regEnd, LocalDate today) {
        if (override != null && Set.of("延期", "取消", "抽签中", "待缴费").contains(override)) return override;
        if (raceDate != null && raceDate.isBefore(today)) return "已完赛";
        if (regEnd != null && regEnd.isBefore(today)) return "已截止";
        if (regStart != null && regStart.isAfter(today)) return "未开始";
        if (regStart != null && regEnd != null) return "报名中";
        if (regStart != null) return "报名中";
        return "待官方确认";
    }

    private Race map(Map<String, Object> r) {
        LocalDate raceDate = date(r.get("race_date")), rs = date(r.get("registration_start")), re = date(r.get("registration_end"));
        return new Race(num(r.get("id")), str(r.get("name")), str(r.get("short_name")), str(r.get("edition")),
            raceDate, str(r.get("start_time")), str(r.get("province")), str(r.get("city")), str(r.get("district")),
            str(r.get("country_region")), str(r.get("start_point")), str(r.get("finish_point")), str(r.get("events")),
            r.get("scale") == null ? null : ((Number) r.get("scale")).intValue(), str(r.get("level_wa")), str(r.get("level_caa")),
            deriveStatus(str(r.get("status_override")), raceDate, rs, re, today()), rs, re,
            date(r.get("lottery_date")), date(r.get("payment_deadline")), str(r.get("entry_fee")),
            str(r.get("official_website")), str(r.get("registration_url")), str(r.get("route_map_url")),
            str(r.get("status_note")), str(r.get("source_url")), str(r.get("image_url")), str(r.get("landmark")),
            r.get("source_verified_at") == null ? null : r.get("source_verified_at").toString(),
            com.running.studio.common.DbValues.bool(r.get("favorite")),
            r.get("city_lat") == null ? null : ((Number) r.get("city_lat")).doubleValue(),
            r.get("city_lng") == null ? null : ((Number) r.get("city_lng")).doubleValue(),
            str(r.get("course_intro")), str(r.get("elevation_gain")), str(r.get("cutoff_time")),
            com.running.studio.common.DbValues.bool(r.get("has_route")), str(r.get("series_key")),
            str(r.get("intro")), str(r.get("route_page_url")), str(r.get("route_description")),
            str(r.get("full_route_track_url")), str(r.get("half_route_track_url")));
    }
    private static LocalDate date(Object v) { return v == null ? null : ((Date) v).toLocalDate(); }
    private static String str(Object v) {
        if (v == null) return null;
        if (v instanceof java.sql.Clob clob) {
            try { return clob.getSubString(1, (int) clob.length()); }
            catch (Exception e) { return null; }
        }
        return v.toString();
    }
    private static long num(Object v) { return ((Number) v).longValue(); }

    private static final String HAS_ROUTE = "(EXISTS(SELECT 1 FROM race_route_sample s WHERE s.race_id=r.id AND s.status='APPROVED') OR EXISTS(SELECT 1 FROM race_route_official o WHERE o.race_id=r.id AND o.image_url IS NOT NULL AND o.image_url<>'') OR (r.route_map_url IS NOT NULL AND r.route_map_url<>'')) AS has_route";
    private static final String SELECT =
        "SELECT r.*, (f.race_id IS NOT NULL) AS favorite, " + HAS_ROUTE + " FROM race_event r LEFT JOIN user_race_favorite f ON f.race_id=r.id AND f.user_id=? ";

    public Board board(long userId, String month, String province, String level, String status, String keyword) {
        var rows = jdbc.queryForList(SELECT + "ORDER BY r.race_date IS NULL, r.race_date ASC, r.id ASC", userId);
        List<Race> all = rows.stream().map(this::map).toList();
        LocalDate t = today();
        List<Race> filtered = all.stream()
            .filter(r -> month == null || month.isBlank() || (r.raceDate() != null && r.raceDate().toString().startsWith(month)))
            .filter(r -> province == null || province.isBlank() || province.equals(r.province()))
            .filter(r -> level == null || level.isBlank() || level.equals(r.levelCaa()) || level.equals(r.levelWa()))
            .filter(r -> status == null || status.isBlank() || status.equals(r.status()))
            .filter(r -> keyword == null || keyword.isBlank()
                || (r.name() != null && r.name().contains(keyword)) || (r.city() != null && r.city().contains(keyword)))
            .sorted(raceOrder(t))
            .toList();
        List<String> provinces = all.stream().map(Race::province).filter(Objects::nonNull).distinct().sorted().toList();
        long monthCount = all.stream().filter(r -> r.raceDate() != null && r.raceDate().getYear() == t.getYear()
            && r.raceDate().getMonth() == t.getMonth()).count();
        long upcoming = all.stream().filter(r -> r.raceDate() != null && !r.raceDate().isBefore(t)
            && !r.raceDate().isAfter(t.plusDays(30))).count();
        long year = all.stream().filter(r -> r.raceDate() != null && r.raceDate().getYear() == t.getYear()).count();
        long finished = all.stream().filter(r -> "已完赛".equals(r.status())).count();
        String updated = jdbc.queryForObject("SELECT CAST(MAX(source_verified_at) AS CHAR) FROM race_event", String.class);
        return new Board(filtered, provinces, monthCount, upcoming, year, finished, updated);
    }

    public Detail detail(long userId, long id) {
        var rows = jdbc.queryForList(SELECT + "WHERE r.id=?", userId, id);
        if (rows.isEmpty()) throw new ApiException(404, "赛事不存在");
        var anns = jdbc.queryForList("SELECT * FROM race_announcement WHERE race_id=? ORDER BY category, published_at DESC, id DESC", id)
            .stream().map(r -> new Announcement(num(r.get("id")), num(r.get("race_id")), str(r.get("category")),
                str(r.get("title")), str(r.get("url")), str(r.get("source_name")), date(r.get("published_at")),
                com.running.studio.common.DbValues.bool(r.get("is_official")))).toList();
        Race race = map(rows.get(0));
        return new Detail(race, anns, editions(race));
    }

    /** 同系列届次列表：判定口径见 RaceSeries；每一年只留一卡（当前届优先，其次实测样本多者）。 */
    private List<Edition> editions(Race current) {
        var cur = new RaceSeries.Facts(current.id(), current.name(), current.shortName(),
            current.seriesKey(), current.city(), current.district(), current.raceDate());
        var rows = jdbc.queryForList(
            "SELECT r.id,r.name,r.short_name,r.series_key,r.city,r.district,r.race_date,r.route_map_url,"
            + "(SELECT COUNT(*) FROM race_route_sample s WHERE s.race_id=r.id AND s.status='APPROVED') AS sample_count,"
            + "EXISTS(SELECT 1 FROM race_route_official o WHERE o.race_id=r.id AND o.image_url IS NOT NULL AND o.image_url<>'') AS has_official"
            + " FROM race_event r");
        Map<Integer, Edition> byYear = new TreeMap<>(Comparator.reverseOrder());
        for (var r : rows) {
            var f = new RaceSeries.Facts(num(r.get("id")), str(r.get("name")), str(r.get("short_name")),
                str(r.get("series_key")), str(r.get("city")), str(r.get("district")), date(r.get("race_date")));
            if (!RaceSeries.sameSeries(cur, f)) continue;
            Integer year = RaceSeries.yearOf(f);
            if (year == null) continue;
            int samples = r.get("sample_count") == null ? 0 : ((Number) r.get("sample_count")).intValue();
            boolean official = com.running.studio.common.DbValues.bool(r.get("has_official"))
                || (str(r.get("route_map_url")) != null && !str(r.get("route_map_url")).isBlank());
            String label = samples > 0 ? samples + " 份实测" : official ? "官方资料" : "仅赛历";
            Edition e = new Edition(f.id(), year, f.name(), f.raceDate(), samples, official, label, f.id() == current.id());
            Edition prev = byYear.get(year);
            if (prev == null || e.current() || (!prev.current() && e.sampleCount() > prev.sampleCount()))
                byYear.put(year, e);
        }
        return List.copyOf(byYear.values());
    }

    @Transactional
    public void favorite(long userId, long raceId) {
        Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM race_event WHERE id=?", Integer.class, raceId);
        if (exists == null || exists == 0) throw new ApiException(404, "赛事不存在");
        jdbc.update("INSERT INTO user_race_favorite(user_id,race_id,kind,created_at) VALUES(?,?,'FAVORITE',CURRENT_TIMESTAMP) ON DUPLICATE KEY UPDATE kind='FAVORITE'",
            userId, raceId);
    }

    public void unfavorite(long userId, long raceId) {
        jdbc.update("DELETE FROM user_race_favorite WHERE user_id=? AND race_id=?", userId, raceId);
    }

    public MyRaces my(long userId) {
        var rows = jdbc.queryForList(SELECT + "WHERE f.user_id=? ORDER BY r.race_date IS NULL, r.race_date ASC", userId, userId);
        LocalDate t = today();
        List<Race> favorites = rows.stream().map(this::map).sorted(raceOrder(t)).toList();
        List<Reminder> reminders = new ArrayList<>();
        for (Race r : favorites) {
            if (r.registrationEnd() != null && !r.registrationEnd().isBefore(t) && !r.registrationEnd().isAfter(t.plusDays(14)))
                reminders.add(new Reminder(r.id(), r.name(), "报名截止", r.registrationEnd(),
                    java.time.temporal.ChronoUnit.DAYS.between(t, r.registrationEnd())));
            if (r.raceDate() != null && !r.raceDate().isBefore(t) && !r.raceDate().isAfter(t.plusDays(14)))
                reminders.add(new Reminder(r.id(), r.name(), "比赛日", r.raceDate(),
                    java.time.temporal.ChronoUnit.DAYS.between(t, r.raceDate())));
            if (r.paymentDeadline() != null && !r.paymentDeadline().isBefore(t) && !r.paymentDeadline().isAfter(t.plusDays(14)))
                reminders.add(new Reminder(r.id(), r.name(), "缴费截止", r.paymentDeadline(),
                    java.time.temporal.ChronoUnit.DAYS.between(t, r.paymentDeadline())));
        }
        reminders.sort(Comparator.comparing(Reminder::dueDate));
        return new MyRaces(favorites, reminders);
    }

    // ---- 管理端 ----
    public List<Race> adminList(String keyword) {
        return jdbc.queryForList("SELECT r.*, FALSE AS favorite, " + HAS_ROUTE + " FROM race_event r ORDER BY r.race_date IS NULL, r.race_date ASC")
            .stream().map(this::map)
            .filter(r -> keyword == null || keyword.isBlank() || (r.name() != null && r.name().contains(keyword))
                || (r.city() != null && r.city().contains(keyword))).toList();
    }

    @Transactional
    public long adminCreate(RaceInput in) {
        validate(in);
        jdbc.update("INSERT INTO race_event(name,short_name,edition,race_date,start_time,province,city,district,country_region,"
            + "start_point,finish_point,events,scale,level_wa,level_caa,status_override,registration_start,registration_end,"
            + "lottery_date,payment_deadline,entry_fee,official_website,registration_url,route_map_url,status_note,source_url,"
            + "image_url,landmark,city_lat,city_lng,course_intro,elevation_gain,cutoff_time,series_key,intro,route_page_url,route_description,full_route_track_url,half_route_track_url,source_verified_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP)",
            in.name(), in.shortName(), in.edition(), sqlDate(in.raceDate()), in.startTime(), in.province(), in.city(),
            in.district(), in.countryRegion() == null ? "中国大陆" : in.countryRegion(), in.startPoint(), in.finishPoint(),
            in.events(), in.scale(), in.levelWa(), in.levelCaa(), in.statusOverride(), sqlDate(in.registrationStart()),
            sqlDate(in.registrationEnd()), sqlDate(in.lotteryDate()), sqlDate(in.paymentDeadline()), RaceFieldFormat.normalizeEntryFee(in.entryFee()),
            in.officialWebsite(), in.registrationUrl(), in.routeMapUrl(), in.statusNote(), in.sourceUrl(), cleanImage(in.imageUrl()), cleanLandmark(in.landmark()), latOf(in.city()), lngOf(in.city()), cleanText(in.courseIntro(), 1000, "赛道介绍"), cleanText(in.elevationGain(), 50, "累计爬升"), RaceFieldFormat.normalizeCutoff(in.cutoffTime()), cleanText(in.seriesKey(), 100, "系列标识"), RaceFieldFormat.normalizeIntro(in.intro()), in.routePageUrl(), cleanText(in.routeDescription(), 4000, "官方路线文字"), in.fullRouteTrackUrl(), in.halfRouteTrackUrl());
        return jdbc.queryForObject("SELECT MAX(id) FROM race_event", Long.class);
    }

    @Transactional
    public void adminUpdate(long id, RaceInput in) {
        validate(in);
        int n = jdbc.update("UPDATE race_event SET name=?,short_name=?,edition=?,race_date=?,start_time=?,province=?,city=?,"
            + "district=?,country_region=?,start_point=?,finish_point=?,events=?,scale=?,level_wa=?,level_caa=?,status_override=?,"
            + "registration_start=?,registration_end=?,lottery_date=?,payment_deadline=?,entry_fee=?,official_website=?,"
            + "registration_url=?,route_map_url=?,status_note=?,source_url=?,image_url=?,landmark=?,city_lat=COALESCE(?,city_lat),city_lng=COALESCE(?,city_lng),course_intro=COALESCE(?,course_intro),elevation_gain=?,cutoff_time=?,series_key=?,intro=?,route_page_url=?,route_description=?,full_route_track_url=?,half_route_track_url=?,source_verified_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP WHERE id=?",
            in.name(), in.shortName(), in.edition(), sqlDate(in.raceDate()), in.startTime(), in.province(), in.city(),
            in.district(), in.countryRegion() == null ? "中国大陆" : in.countryRegion(), in.startPoint(), in.finishPoint(),
            in.events(), in.scale(), in.levelWa(), in.levelCaa(), in.statusOverride(), sqlDate(in.registrationStart()),
            sqlDate(in.registrationEnd()), sqlDate(in.lotteryDate()), sqlDate(in.paymentDeadline()), RaceFieldFormat.normalizeEntryFee(in.entryFee()),
            in.officialWebsite(), in.registrationUrl(), in.routeMapUrl(), in.statusNote(), in.sourceUrl(), cleanImage(in.imageUrl()), cleanLandmark(in.landmark()), latOf(in.city()), lngOf(in.city()), cleanText(in.courseIntro(), 1000, "赛道介绍"), cleanText(in.elevationGain(), 50, "累计爬升"), RaceFieldFormat.normalizeCutoff(in.cutoffTime()), cleanText(in.seriesKey(), 100, "系列标识"), RaceFieldFormat.normalizeIntro(in.intro()), in.routePageUrl(), cleanText(in.routeDescription(), 4000, "官方路线文字"), in.fullRouteTrackUrl(), in.halfRouteTrackUrl(), id);
        if (n == 0) throw new ApiException(404, "赛事不存在");
    }

    @Transactional
    public void adminDelete(long id) {
        jdbc.update("DELETE FROM race_announcement WHERE race_id=?", id);
        jdbc.update("DELETE FROM user_race_favorite WHERE race_id=?", id);
        if (jdbc.update("DELETE FROM race_event WHERE id=?", id) == 0) throw new ApiException(404, "赛事不存在");
    }

    public long adminAddAnnouncement(long raceId, AnnouncementInput in) {
        if (in.category() == null || in.title() == null || in.title().isBlank())
            throw new ApiException(400, "公告类别和标题必填");
        checkUrl(in.url());
        jdbc.update("INSERT INTO race_announcement(race_id,category,title,url,source_name,published_at,is_official) VALUES(?,?,?,?,?,?,?)",
            raceId, in.category(), in.title(), in.url(), in.sourceName(), sqlDate(in.publishedAt()),
            in.official() == null || in.official());
        return jdbc.queryForObject("SELECT MAX(id) FROM race_announcement", Long.class);
    }

    public void adminDeleteAnnouncement(long id) {
        jdbc.update("DELETE FROM race_announcement WHERE id=?", id);
    }

    private void validate(RaceInput in) {
        if (in == null || in.name() == null || in.name().isBlank()) throw new ApiException(400, "赛事名称必填");
        checkUrl(in.officialWebsite()); checkUrl(in.registrationUrl()); checkUrl(in.routeMapUrl()); checkUrl(in.sourceUrl());
        checkUrl(in.routePageUrl()); checkUrl(in.fullRouteTrackUrl()); checkUrl(in.halfRouteTrackUrl());
    }
    public record ImageAssignment(long raceId, String imageUrl) {}
    public record AssignResult(int assigned, int skipped) {}

    /** AI 生成图入库：只填当前无图的赛事，已有图的一律跳过不覆盖（失败/跳过则继续显示默认图）。 */
    @Transactional
    public AssignResult assignGeneratedImages(List<ImageAssignment> items) {
        if (items == null || items.isEmpty()) throw new ApiException(400, "没有要入库的赛事图片");
        int assigned = 0, skipped = 0;
        for (ImageAssignment item : items) {
            String image = cleanImage(item.imageUrl());
            if (image == null || !image.startsWith("/api/generated-images/"))
                throw new ApiException(400, "只能入库本系统生成的图片");
            int changed = jdbc.update("UPDATE race_event SET image_url=?,updated_at=CURRENT_TIMESTAMP "
                + "WHERE id=? AND (image_url IS NULL OR image_url='')", image, item.raceId());
            if (changed == 1) assigned++; else skipped++;
        }
        return new AssignResult(assigned, skipped);
    }

    private String cleanText(String v, int max, String label) {
        if (v == null || v.isBlank()) return null;
        String t = v.trim();
        if (t.length() > max) throw new ApiException(400, label + "过长（最多" + max + "字）");
        return t;
    }
    private String cleanLandmark(String landmark) {
        if (landmark == null || landmark.isBlank()) return null;
        String v = landmark.trim();
        if (v.length() > 100) throw new ApiException(400, "地标名称过长（最多100字）");
        return v;
    }
    private String cleanImage(String image) {
        if (image == null || image.isBlank()) return null;
        if (image.length() > 600_000) throw new ApiException(400, "赛事图片过大，请压缩后重试");
        if (!image.startsWith("data:image/") && !image.startsWith("https://") && !image.startsWith("http://")
                && !image.matches("/api/generated-images/[0-9a-fA-F-]{36}\\.jpg"))
            throw new ApiException(400, "赛事图片只支持图片上传或 http/https 链接");
        return image;
    }
    private void checkUrl(String url) {
        if (url != null && !url.isBlank() && !url.startsWith("https://") && !url.startsWith("http://"))
            throw new ApiException(400, "链接须为 http/https 官方地址");
    }
    // 城市中心坐标按内置表自动填（赛事自动识别用），查不到留空不猜，匹配时再按 city 兜底
    private static Double latOf(String city) { var c = CityCoordinates.of(city); return c == null ? null : c.lat(); }
    private static Double lngOf(String city) { var c = CityCoordinates.of(city); return c == null ? null : c.lng(); }
    private static Date sqlDate(LocalDate d) { return d == null ? null : Date.valueOf(d); }
}
