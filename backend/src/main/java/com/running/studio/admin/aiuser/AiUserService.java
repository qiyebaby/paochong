package com.running.studio.admin.aiuser;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.activity.route.FitRouteParser;
import com.running.studio.club.ClubService;
import com.running.studio.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;

/**
 * AI 用户（虚拟跑友）管理与代码模拟。
 * 身份仅由 sys_user.is_ai 内部标记识别，前台资料/社区界面不展示任何徽章。
 * 行为由规则引擎 + 定时任务驱动，不接外部 AI：按水平/时段/概率生成带 GPS 轨迹与
 * 心率采样的运动记录、加入跑团、打卡（日志）与发布动态（日志）。
 */
@Service
public class AiUserService {
    public record Overview(long total, long running, long paused, long todayActions, long todayActivities, boolean masterEnabled) {}
    public record Row(String id, String nickname, String username, String runnerCode, String avatar, String city,
                      String level, String providerCode, BigDecimal totalKm, BigDecimal recent30Km, long clubCount, long activityCount,
                      Instant lastActiveAt, boolean running, Instant createdAt, Config config) {}
    public record Config(String city, String level, String genderPref, String ageRange,
                         BigDecimal distMinKm, BigDecimal distMaxKm, int paceMinS, int paceMaxS, int weeklyDays,
                         boolean longPref, List<String> timeSlots, boolean running, boolean autoActivity,
                         boolean autoClub, boolean autoCheckin, boolean autoPost, int probability, int dailyMax,
                         String signature) {}
    public record Page(List<Row> records, long total, int page, int pageSize) {}
    public record LogRow(String id, String action, String detail, Instant createdAt) {}
    public record RunResult(int users, int activities, int clubJoins, int checkins, int posts) {}

    static final Map<String, double[]> CITIES = new LinkedHashMap<>();
    static {
        CITIES.put("北京", new double[]{39.9042, 116.4074}); CITIES.put("上海", new double[]{31.2304, 121.4737});
        CITIES.put("广州", new double[]{23.1291, 113.2644}); CITIES.put("深圳", new double[]{22.5431, 114.0579});
        CITIES.put("杭州", new double[]{30.2741, 120.1551}); CITIES.put("成都", new double[]{30.5728, 104.0668});
        CITIES.put("重庆", new double[]{29.5630, 106.5516}); CITIES.put("武汉", new double[]{30.5928, 114.3055});
        CITIES.put("西安", new double[]{34.3416, 108.9398}); CITIES.put("南京", new double[]{32.0603, 118.7969});
        CITIES.put("天津", new double[]{39.3434, 117.3616}); CITIES.put("苏州", new double[]{31.2989, 120.5853});
        CITIES.put("长沙", new double[]{28.2282, 112.9388}); CITIES.put("郑州", new double[]{34.7466, 113.6254});
        CITIES.put("青岛", new double[]{36.0671, 120.3826}); CITIES.put("厦门", new double[]{24.4798, 118.0894});
        CITIES.put("昆明", new double[]{25.0389, 102.7183}); CITIES.put("大连", new double[]{38.9140, 121.6147});
        CITIES.put("宁波", new double[]{29.8683, 121.5440}); CITIES.put("合肥", new double[]{31.8206, 117.2272});
        CITIES.put("福州", new double[]{26.0745, 119.2965}); CITIES.put("济南", new double[]{36.6512, 117.1201});
        CITIES.put("哈尔滨", new double[]{45.8038, 126.5350}); CITIES.put("沈阳", new double[]{41.8057, 123.4315});
    }

    /** 常去跑步地点：公园环线 / 滨水绿道 / 体育场跑道，坐标为地点附近的近似锚点。
     *  轨迹在锚点周边生成小环线多圈或绿道往返，避免大圆环穿河穿楼。 */
    record Venue(String name, String type, double lat, double lng, double loopM, double headingDeg) {}
    private static Venue v(String n, String t, double lat, double lng, double loop, double h) { return new Venue(n, t, lat, lng, loop, h); }
    static final Map<String, List<Venue>> VENUES = new LinkedHashMap<>();
    static {
        VENUES.put("北京", List.of(v("奥林匹克森林公园","PARK",40.002,116.392,2500,10), v("朝阳公园","PARK",39.933,116.478,2200,-15), v("奥体中心跑道","TRACK",39.983,116.390,400,0)));
        VENUES.put("上海", List.of(v("世纪公园","PARK",31.221,121.547,2800,20), v("徐汇滨江绿道","GREENWAY",31.176,121.466,0,35), v("源深体育中心跑道","TRACK",31.239,121.526,400,0)));
        VENUES.put("广州", List.of(v("天河公园","PARK",23.140,113.363,1800,5), v("珠江公园","PARK",23.122,113.337,1500,-20), v("广东奥体中心跑道","TRACK",23.137,113.415,400,0)));
        VENUES.put("深圳", List.of(v("莲花山公园","PARK",22.555,114.055,2000,15), v("深圳湾公园绿道","GREENWAY",22.526,113.967,0,80), v("深圳湾体育中心跑道","TRACK",22.523,113.952,400,0)));
        VENUES.put("杭州", List.of(v("城北体育公园","PARK",30.335,120.145,1600,0), v("钱塘江堤绿道","GREENWAY",30.255,120.205,0,70), v("黄龙体育中心跑道","TRACK",30.270,120.131,400,0)));
        VENUES.put("成都", List.of(v("桂溪生态公园","PARK",30.572,104.060,2200,25), v("锦城湖公园","PARK",30.595,104.055,2400,-10), v("双流体育中心跑道","TRACK",30.574,103.923,400,0)));
        VENUES.put("重庆", List.of(v("中央公园","PARK",29.716,106.625,2600,0), v("北滨路绿道","GREENWAY",29.568,106.575,0,85), v("奥体中心跑道","TRACK",29.528,106.512,400,0)));
        VENUES.put("武汉", List.of(v("东湖绿道","GREENWAY",30.560,114.385,0,60), v("解放公园","PARK",30.604,114.293,1700,10), v("武汉体育中心跑道","TRACK",30.503,114.176,400,0)));
        VENUES.put("西安", List.of(v("大明宫国家遗址公园","PARK",34.297,108.962,3000,0), v("曲江池遗址公园","PARK",34.197,108.986,2200,30), v("陕西省体育场跑道","TRACK",34.230,108.940,400,0)));
        VENUES.put("南京", List.of(v("玄武湖环湖路","GREENWAY",32.078,118.788,0,20), v("绿博园","PARK",32.027,118.708,2000,-15), v("南京奥体中心跑道","TRACK",32.007,118.730,400,0)));
        VENUES.put("天津", List.of(v("水上公园","PARK",39.085,117.165,2400,15), v("海河绿道","GREENWAY",39.123,117.205,0,45), v("天津奥体中心跑道","TRACK",39.080,117.169,400,0)));
        VENUES.put("苏州", List.of(v("金鸡湖环湖步道","GREENWAY",31.318,120.682,0,10), v("阳澄湖半岛步道","GREENWAY",31.402,120.728,0,55), v("苏州奥体中心跑道","TRACK",31.322,120.728,400,0)));
        VENUES.put("长沙", List.of(v("洋湖湿地公园","PARK",28.151,112.927,2600,20), v("梅溪湖公园","PARK",28.199,112.898,2200,-5), v("贺龙体育场跑道","TRACK",28.183,112.983,400,0)));
        VENUES.put("郑州", List.of(v("郑州之林","PARK",34.772,113.722,1800,0), v("北龙湖湿地公园","PARK",34.797,113.707,2400,25), v("河南省体育中心跑道","TRACK",34.819,113.663,400,0)));
        VENUES.put("青岛", List.of(v("浮山森林公园","PARK",36.078,120.402,2300,35), v("青岛湾滨海步道","GREENWAY",36.064,120.329,0,75), v("国信体育中心跑道","TRACK",36.105,120.466,400,0)));
        VENUES.put("厦门", List.of(v("五缘湾湿地公园","PARK",24.523,118.179,2100,10), v("环岛路绿道","GREENWAY",24.442,118.164,0,65), v("厦门体育中心跑道","TRACK",24.478,118.109,400,0)));
        VENUES.put("昆明", List.of(v("捞鱼河湿地公园","PARK",24.824,102.798,2000,0), v("滇池绿道","GREENWAY",24.958,102.660,0,40), v("拓东体育场跑道","TRACK",25.042,102.726,400,0)));
        VENUES.put("大连", List.of(v("星海广场","PARK",38.882,121.586,1900,-10), v("滨海路步道","GREENWAY",38.868,121.650,0,70), v("大连体育中心跑道","TRACK",39.018,121.570,400,0)));
        VENUES.put("宁波", List.of(v("鄞州公园","PARK",29.825,121.558,1700,5), v("姚江绿道","GREENWAY",29.889,121.515,0,80), v("宁波体育中心跑道","TRACK",29.870,121.607,400,0)));
        VENUES.put("合肥", List.of(v("天鹅湖公园","PARK",31.815,117.230,2000,15), v("塘西河公园","PARK",31.740,117.285,2200,-20), v("合肥奥体中心跑道","TRACK",31.845,117.230,400,0)));
        VENUES.put("福州", List.of(v("闽江公园","PARK",26.066,119.285,2300,60), v("晋安湖公园","PARK",26.103,119.340,2100,0), v("福建省奥体中心跑道","TRACK",26.035,119.278,400,0)));
        VENUES.put("济南", List.of(v("大明湖环湖路","GREENWAY",36.672,117.025,0,15), v("华山湖公园","PARK",36.716,117.053,2400,0), v("山东省体育中心跑道","TRACK",36.656,117.052,400,0)));
        VENUES.put("哈尔滨", List.of(v("太阳岛公园","PARK",45.788,126.590,2600,20), v("松花江畔绿道","GREENWAY",45.775,126.615,0,75), v("会展体育中心跑道","TRACK",45.756,126.686,400,0)));
        VENUES.put("沈阳", List.of(v("五里河公园","PARK",41.767,123.447,2200,70), v("浑河滨水绿道","GREENWAY",41.735,123.430,0,80), v("辽宁体育馆跑道","TRACK",41.750,123.455,400,0)));
    }
    // 昵称池：中文名 / 英文名 / 网名混合，避免清一色“晨跑的小虫”式假名
    private static final String[] NICK_CN = {"林小满","陈一诺","王梓涵","李子衿","张嘉树","刘思远","周晓彤","吴浩然","郑雅婷","孙亦辰",
            "胡天宇","朱雨桐","何俊杰","郭子墨","罗欣怡","梁志强","宋佳宁","谢明轩","韩雪儿","唐子豪","冯婉清","于天成","董小蕾","萧景行",
            "程思雨","曹宇航","袁梦洁","邓子睿","许安然","傅天乐","沈佳琪","曾子昂","彭小慧","吕文博","苏晴雪","卢俊熙","蒋雨泽","蔡文静",
            "贾天佑","丁小萌","魏子健","薛佳怡","叶天翔","阎小雨","余子涵","潘浩宇","杜佳乐","戴小琳","夏子峰","钟雨欣"};
    private static final String[] NICK_EN = {"Alex","Mia","Leo","Emma","Ryan","Sophia","Kevin","Lily","Jason","Anna","David","Chloe",
            "Eric","Grace","Tom","Nina","Jack","Ella","Sam","Ruby","Ben","Ivy","Max","Zoe","Luke","Amy","Owen","Eva","Noah","Maya",
            "Lucas","Aria","Ethan","Luna","Henry","Nora","Adam","Cora","Finn","Rosa"};
    private static final String[] NICK_NET = {"阿哲","小鹿乱撞","不吃香菜","半糖去冰","晚风吹过","山外山","一颗青梅","雾里看花","橘子汽水",
            "南风知我意","北岛有鱼","拾光者","行者无疆","小七同学","阿凯说","朵朵开","阿宁","晨光微熹","老陈的茶","石头记","叶子黄了",
            "May姐","大海啊大海","子非鱼","青衫客","白衣少年","红尘客栈","江湖夜雨","听雨楼","望舒","扶苏","长安故里","江南烟雨",
            "塞北的雪","椰子冻","芋圆啵啵","拿铁不加糖","冰美式续命","周末睡懒觉","早起困难户","夜猫子本猫","佛系青年","元气少女",
            "耐力怪","配速四分半","全马在路上","半马选手","越野小白","路跑爱好者","晨跑打卡","夜跑团长","跑步治愈","坚持第365天"};
    private static final String[] USER_BASE = {"alex","mia","leo","emma","ryan","kevin","lily","jason","anna","david","eric","grace",
            "xiaoman","yinuo","zihan","siyuan","haoran","yating","yichen","tianyu","yutong","jun","zimo","xinyi","jianing","mingxuan",
            "runner","jogger","marathon","pace","stride","trail","morning","nightowl","breeze","summit"};
    private static final String[] SIGNATURES = {"热爱跑步，享受运动！", "每一步都算数。", "坚持向前，慢慢变强。",
            "跑过四季，遇见更好的自己。", "清晨的风，是最好的陪伴。", "不求快，只求稳。", "用脚步丈量城市。",
            "跑步治愈一切不开心。", "目标全马，正在路上。", "小小跑虫，坚持向前。", "先完成，再完美。", "跑完这圈就回家吃饭。", "配速不重要，快乐最重要。", "Keep running, keep smiling.", "Life is short, run more."};
    private static final String[] CLUB_NAMES = {"晨光跑团", "城市追风者", "山野来信跑团", "夜跑俱乐部", "江边晨跑队", "逐光跑团"};
    private static final String[] AVATAR_COLORS = {"#269B65", "#197A4E", "#65B985", "#2E86AB", "#E07A5F", "#7C6AAE", "#D9A441", "#4A90A4"};
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final ClubService club;
    private final ActivityRouteService routes;
    private final SecureRandom random = new SecureRandom();

    public AiUserService(JdbcTemplate jdbc, PasswordEncoder encoder, ClubService club, ActivityRouteService routes) {
        this.jdbc = jdbc; this.encoder = encoder; this.club = club; this.routes = routes;
    }

    // ---------- 查询 ----------
    public Overview overview() {
        long total = count("SELECT COUNT(*) FROM ai_user_config");
        long running = count("SELECT COUNT(*) FROM ai_user_config WHERE running=TRUE");
        Instant dayStart = LocalDate.now(ZONE).atStartOfDay(ZONE).toInstant();
        long actions = count("SELECT COUNT(*) FROM ai_user_log WHERE created_at>=?", Timestamp(dayStart));
        long acts = count("SELECT COUNT(*) FROM running_activity a JOIN ai_user_config c ON c.user_id=a.user_id WHERE a.deleted=FALSE AND a.start_time>=?", Timestamp(dayStart));
        return new Overview(total, running, total - running, actions, acts, masterEnabled());
    }

    public Page list(String keyword, String city, String level, String status, String sort, int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) throw new ApiException(400, "分页参数不合法");
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (u.nickname LIKE ? OR p.runner_code LIKE ? OR u.username LIKE ?)");
            String like = "%" + keyword.trim() + "%"; args.add(like); args.add(like); args.add(like);
        }
        if (city != null && !city.isBlank()) { where.append(" AND c.city=?"); args.add(city); }
        if (level != null && !level.isBlank()) { where.append(" AND c.level=?"); args.add(level); }
        if ("RUNNING".equals(status)) where.append(" AND c.running=TRUE");
        else if ("PAUSED".equals(status)) where.append(" AND c.running=FALSE");
        String from = " FROM ai_user_config c JOIN sys_user u ON u.id=c.user_id LEFT JOIN user_profile p ON p.user_id=u.id";
        long total = count("SELECT COUNT(*)" + from + where, args.toArray());
        String order = switch (sort == null ? "" : sort) {
            case "distance" -> " ORDER BY total_km DESC";
            case "created" -> " ORDER BY u.created_at DESC";
            default -> " ORDER BY c.last_active_at IS NULL, c.last_active_at DESC, u.created_at DESC";
        };
        Instant since30 = Instant.now().minus(Duration.ofDays(30));
        List<Object> queryArgs = new ArrayList<>();
        queryArgs.add(Timestamp(since30)); queryArgs.addAll(args);
        queryArgs.add(pageSize); queryArgs.add((long) (page - 1) * pageSize);
        List<Row> rows = jdbc.query("""
                SELECT u.id,u.nickname,u.username,u.created_at,p.runner_code,p.avatar,p.signature,c.*,
                  (SELECT COALESCE(SUM(distance_m),0)/1000 FROM running_activity WHERE user_id=u.id AND deleted=FALSE) AS total_km,
                  (SELECT COALESCE(SUM(distance_m),0)/1000 FROM running_activity WHERE user_id=u.id AND deleted=FALSE AND start_time>=?) AS recent_km,
                  (SELECT COUNT(*) FROM running_club_member WHERE user_id=u.id AND status='ACTIVE') AS club_count,
                  (SELECT COUNT(*) FROM running_activity WHERE user_id=u.id AND deleted=FALSE) AS act_count
                """ + from + where + order + " LIMIT ? OFFSET ?", (rs, i) -> new Row(
                String.valueOf(rs.getLong("id")), rs.getString("nickname"), rs.getString("username"),
                rs.getString("runner_code"), rs.getString("avatar"), rs.getString("city"), rs.getString("level"), providerOf(rs),
                km(rs.getBigDecimal("total_km")), km(rs.getBigDecimal("recent_km")), rs.getLong("club_count"),
                rs.getLong("act_count"), instant(rs.getTimestamp("last_active_at")), rs.getBoolean("running"),
                instant(rs.getTimestamp("created_at")), config(rs)), queryArgs.toArray());
        return new Page(rows, total, page, pageSize);
    }

    public List<LogRow> logs(Long userId, int limit) {
        requireAi(userId);
        return jdbc.query("SELECT id,action,detail,created_at FROM ai_user_log WHERE user_id=? ORDER BY created_at DESC,id DESC LIMIT ?",
                (rs, i) -> new LogRow(String.valueOf(rs.getLong(1)), rs.getString(2), rs.getString(3), instant(rs.getTimestamp(4))),
                userId, Math.min(Math.max(limit, 1), 200));
    }

    // ---------- 创建 ----------
    @Transactional
    public Row create(String nickname, Config cfg, int historyCount) {
        long id = createOne(nickname, cfg);
        if (historyCount > 0 && cfg.autoActivity()) backfillCount(id, cfg, historyCount);
        maybeJoinClubs(id, cfg);
        return row(id);
    }

    /** 兼容旧参数：historyCount 作为中心值，每人实际条数在其附近随机，不人人相同。 */
    @Transactional
    public int batch(int count, String cityMode, String city, Map<String, Integer> levelWeights,
                     String slotMode, boolean autoEnable, int historyCount) {
        if (historyCount <= 0) return batch(count, cityMode, city, levelWeights, slotMode, autoEnable, 0, 0);
        int min = Math.max(0, (int) Math.round(historyCount * 0.45));
        int max = Math.min(200, Math.max(min + 1, (int) Math.round(historyCount * 1.7)));
        return batch(count, cityMode, city, levelWeights, slotMode, autoEnable, min, max);
    }

    @Transactional
    public int batch(int count, String cityMode, String city, Map<String, Integer> levelWeights,
                     String slotMode, boolean autoEnable, int historyMin, int historyMax) {
        if (count < 1 || count > 200) throw new ApiException(400, "生成数量需在 1-200 之间");
        // 范围写反时自动交换、越界时钳制，避免整单被拒
        int lo = Math.min(200, Math.max(0, Math.min(historyMin, historyMax)));
        int hi = Math.min(200, Math.max(0, Math.max(historyMin, historyMax)));
        historyMin = lo; historyMax = hi;
        List<String> levels = weightedLevels(levelWeights);
        List<String> cities = new ArrayList<>(CITIES.keySet());
        int created = 0;
        for (int i = 0; i < count; i++) {
            String level = levels.get(random.nextInt(levels.size()));
            String userCity = "FIXED".equals(cityMode) && CITIES.containsKey(city) ? city : cities.get(random.nextInt(cities.size()));
            List<String> slots = batchSlots(slotMode);
            Config cfg = defaultConfig(userCity, level, slots, autoEnable);
            long id = createOne(null, cfg);
            int history = randomHistoryCount(historyMin, historyMax);
            if (history > 0 && cfg.autoActivity()) backfillCount(id, cfg, history);
            maybeJoinClubs(id, cfg);
            created++;
        }
        ensureClubs();
        return created;
    }

    /** 每人历史条数在范围内随机：多数集中在中段，少数偏少/偏多，像真实用户新老不一。 */
    int randomHistoryCount(int min, int max) {
        if (max <= min) return min;
        double u = (random.nextDouble() + random.nextDouble()) / 2.0; // 三角分布
        if (random.nextInt(100) < 8) u = random.nextDouble();          // 偶尔极端
        return min + (int) Math.round(u * (max - min));
    }

    /** 批量时段：主时段为主，约三成人另有次选时段，偶尔换时间跑。 */
    private List<String> batchSlots(String slotMode) {
        String primary = switch (slotMode == null ? "RANDOM" : slotMode) {
            case "MORNING" -> random.nextInt(100) < 85 ? "MORNING" : "EVENING";
            case "EVENING" -> random.nextInt(100) < 85 ? "EVENING" : "MORNING";
            case "DAYTIME" -> random.nextBoolean() ? "FORENOON" : "AFTERNOON";
            default -> { int r = random.nextInt(100);
                yield r < 36 ? "MORNING" : r < 72 ? "EVENING" : r < 86 ? "FORENOON" : "AFTERNOON"; }
        };
        List<String> slots = new ArrayList<>(List.of(primary));
        if (random.nextInt(100) < 30) {
            String secondary = switch (primary) {
                case "MORNING" -> random.nextBoolean() ? "EVENING" : "FORENOON";
                case "EVENING" -> random.nextBoolean() ? "MORNING" : "AFTERNOON";
                default -> random.nextBoolean() ? "MORNING" : "EVENING";
            };
            if (!slots.contains(secondary)) slots.add(secondary);
        }
        return slots;
    }

    private long createOne(String nickname, Config cfg) {
        validate(cfg);
        String nick = nickname == null || nickname.isBlank() ? randomNickname() : nickname.trim();
        if (nick.length() > 100) throw new ApiException(400, "昵称过长");
        long id = IdWorker.getId();
        String username;
        do { username = pick(USER_BASE) + (random.nextBoolean() ? "_" : "") + (10 + random.nextInt(9890)); }
        while (count("SELECT COUNT(*) FROM sys_user WHERE username=?", username) > 0);
        jdbc.update("INSERT INTO sys_user(id,username,nickname,password_hash,role,enabled,is_ai,created_at) VALUES(?,?,?,?,'USER',TRUE,TRUE,CURRENT_TIMESTAMP)",
                id, username, nick, encoder.encode(UUID.randomUUID().toString()));
        int age = switch (cfg.ageRange()) { case "18-20" -> 19; case "30-40" -> 35; case "40-50" -> 45; case "50+" -> 55; default -> 26; };
        jdbc.update("INSERT INTO user_profile(user_id,avatar,birth_year,birth_approx,signature,max_heart_rate,resting_heart_rate) VALUES(?,?,?,?,?,?,?)",
                id, avatar(nick, cfg.genderPref()), java.time.LocalDate.now().getYear() - age, true, cfg.signature() == null || cfg.signature().isBlank() ? pick(SIGNATURES) : cfg.signature(),
                220 - age, 55 + random.nextInt(15));
        club.ensureRunnerCode(id);
        if (count("SELECT COUNT(*) FROM running_data_sharing WHERE user_id=?", id) == 0)
            // AI 用户 GPS 默认开启、只显示纯轨迹（不带地图）；之后其自行修改不再覆盖。
            jdbc.update("INSERT INTO running_data_sharing(user_id,share_activity,share_detail,share_heart_rate,share_running_dynamics,share_gps,share_history,share_history_days,gps_display_mode) VALUES(?,TRUE,TRUE,TRUE,TRUE,TRUE,TRUE,30,'ROUTE_ONLY')", id);
        insertConfig(id, cfg);
        log(id, "CREATE", "创建 AI 用户（" + cfg.city() + " · " + levelName(cfg.level()) + "）");
        return id;
    }

    // ---------- 维护 ----------
    @Transactional
    public Row update(Long id, String nickname, Config cfg) {
        requireAi(id); validate(cfg);
        if (nickname != null && !nickname.isBlank())
            jdbc.update("UPDATE sys_user SET nickname=? WHERE id=?", nickname.trim(), id);
        jdbc.update("""
                UPDATE ai_user_config SET city=?,level=?,gender_pref=?,age_range=?,dist_min_km=?,dist_max_km=?,
                pace_min_s=?,pace_max_s=?,weekly_days=?,long_pref=?,time_slots=?,running=?,auto_activity=?,
                auto_club=?,auto_checkin=?,auto_post=?,probability=?,daily_max=?,updated_at=CURRENT_TIMESTAMP
                WHERE user_id=?""",
                cfg.city(), cfg.level(), cfg.genderPref(), cfg.ageRange(), cfg.distMinKm(), cfg.distMaxKm(),
                cfg.paceMinS(), cfg.paceMaxS(), cfg.weeklyDays(), cfg.longPref(), String.join(",", cfg.timeSlots()),
                cfg.running(), cfg.autoActivity(), cfg.autoClub(), cfg.autoCheckin(), cfg.autoPost(),
                cfg.probability(), cfg.dailyMax(), id);
        if (cfg.signature() != null) jdbc.update("UPDATE user_profile SET signature=? WHERE user_id=?", cfg.signature(), id);
        log(id, "CONFIG", "更新资料与行为配置");
        return row(id);
    }

    /** 批量启停 / 删除 / 清空运动数据。删除用户连带删除其全部数据。 */
    @Transactional
    public int batchAction(List<Long> ids, String action) {
        if (ids == null || ids.isEmpty() || ids.size() > 500) throw new ApiException(400, "请选择 AI 用户");
        int done = 0;
        for (Long id : new LinkedHashSet<>(ids)) {
            requireAi(id);
            switch (action) {
                case "ENABLE" -> { jdbc.update("UPDATE ai_user_config SET running=TRUE,updated_at=CURRENT_TIMESTAMP WHERE user_id=?", id); log(id, "ENABLE", "启用模拟"); }
                case "PAUSE" -> { jdbc.update("UPDATE ai_user_config SET running=FALSE,updated_at=CURRENT_TIMESTAMP WHERE user_id=?", id); log(id, "PAUSE", "暂停模拟"); }
                case "CLEAR_ACTIVITIES" -> { int n = clearActivities(id); log(id, "CLEAR", "清空运动数据 " + n + " 条"); }
                case "DELETE" -> deleteUser(id);
                default -> throw new ApiException(400, "操作不合法");
            }
            done++;
        }
        return done;
    }

    /** 清空单个 AI 用户的全部运动记录（含轨迹/可见性/导入记录），保留账号与跑团关系。 */
    public int clearActivities(Long userId) {
        int n = jdbc.update("DELETE FROM running_activity_route WHERE user_id=?", userId);
        jdbc.update("DELETE FROM running_activity_visibility WHERE user_id=?", userId);
        jdbc.update("DELETE FROM manual_import_log WHERE user_id=?", userId);
        int acts = jdbc.update("DELETE FROM running_activity WHERE user_id=?", userId);
        return acts;
    }

    /** 删除 AI 用户及其全部数据：运动、跑团关系（自建跑团一并解散删除）、资料、日志。 */
    @Transactional
    public void deleteUser(Long id) {
        requireAi(id);
        clearActivities(id);
        // 自建跑团：删除成员/申请/邀请/日志后删团
        for (Long clubId : jdbc.queryForList("SELECT id FROM running_club WHERE owner_user_id=?", Long.class, id)) {
            jdbc.update("DELETE FROM running_club_member WHERE club_id=?", clubId);
            jdbc.update("DELETE FROM running_club_application WHERE club_id=?", clubId);
            jdbc.update("DELETE FROM running_club_invitation WHERE club_id=?", clubId);
            jdbc.update("DELETE FROM running_club_operation_log WHERE club_id=?", clubId);
            jdbc.update("DELETE FROM running_club WHERE id=?", clubId);
        }
        List<Long> joined = jdbc.queryForList("SELECT club_id FROM running_club_member WHERE user_id=?", Long.class, id);
        jdbc.update("DELETE FROM running_club_member WHERE user_id=?", id);
        for (Long clubId : joined)
            jdbc.update("UPDATE running_club SET member_count=(SELECT COUNT(*) FROM running_club_member WHERE club_id=? AND status='ACTIVE') WHERE id=?", clubId, clubId);
        jdbc.update("DELETE FROM running_club_application WHERE user_id=?", id);
        jdbc.update("DELETE FROM running_club_invitation WHERE invitee_user_id=? OR inviter_user_id=?", id, id);
        jdbc.update("DELETE FROM running_club_operation_log WHERE operator_user_id=? OR target_user_id=?", id, id);
        jdbc.update("DELETE FROM running_data_sharing WHERE user_id=?", id);
        jdbc.update("DELETE FROM ai_impersonation_token WHERE user_id=?", id);
        jdbc.update("DELETE FROM ai_user_log WHERE user_id=?", id);
        jdbc.update("DELETE FROM ai_user_config WHERE user_id=?", id);
        jdbc.update("DELETE FROM user_profile WHERE user_id=?", id);
        jdbc.update("DELETE FROM sys_user_permission WHERE user_id=?", id);
        jdbc.update("DELETE FROM sys_user WHERE id=? AND is_ai=TRUE", id);
    }

    // ---------- 运行控制与模拟 ----------
    public boolean masterEnabled() {
        var rows = jdbc.queryForList("SELECT setting_value FROM sys_setting WHERE setting_key='ai-user.enabled'", String.class);
        return !rows.isEmpty() && "true".equalsIgnoreCase(rows.get(0));
    }

    @Transactional
    public void setMaster(boolean enabled) {
        int changed = jdbc.update("UPDATE sys_setting SET setting_value=?,updated_at=CURRENT_TIMESTAMP WHERE setting_key='ai-user.enabled'", String.valueOf(enabled));
        if (changed == 0) jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) SELECT COALESCE(MAX(id),0)+1,'ai-user.enabled',? FROM sys_setting", String.valueOf(enabled));
    }

    /** 立即执行一次：每个运行中用户按概率生成今日运动、加入跑团、打卡、动态。 */
    @Transactional
    public RunResult runOnce(boolean force) {
        int users = 0, acts = 0, joins = 0, checkins = 0, posts = 0;
        for (Map<String, Object> u : jdbc.queryForList("SELECT user_id FROM ai_user_config WHERE running=TRUE ORDER BY user_id")) {
            long id = ((Number) u.get("user_id")).longValue();
            Config cfg = configOf(id);
            users++;
            if (!force && random.nextInt(100) >= cfg.probability()) continue;
            boolean ran = false;
            if (cfg.autoActivity() && todayCount(id) < cfg.dailyMax()) {
                generateActivity(id, cfg, LocalDate.now(ZONE));
                acts++; ran = true;
            }
            if (cfg.autoClub() && random.nextInt(100) < 12) joins += joinClubs(id, cfg, 1);
            if (ran && cfg.autoCheckin() && random.nextInt(100) < 82) { log(id, "CHECKIN", "完成今日打卡"); checkins++; }
            if (ran && cfg.autoPost() && random.nextInt(100) < 32) { log(id, "POST", "发布跑步动态"); posts++; }
            touch(id);
        }
        ensureClubs();
        return new RunResult(users, acts, joins, checkins, posts);
    }

    /** 定时模拟：每小时检查，总开关开启时按概率/时段分散执行，避免整点扎堆。 */
    @Scheduled(initialDelay = 120_000, fixedDelay = 3_600_000)
    public void scheduled() {
        try {
            if (!masterEnabled()) return;
            int hour = LocalTime.now(ZONE).getHour();
            for (Map<String, Object> u : jdbc.queryForList("SELECT user_id FROM ai_user_config WHERE running=TRUE")) {
                long id = ((Number) u.get("user_id")).longValue();
                Config cfg = configOf(id);
                if (!slotMatches(cfg.timeSlots(), hour) && random.nextInt(100) >= 6) continue; // 偶尔不在常用时段跑
                // 每周天数折算到当日概率，再分散到时段内的小时
                double daily = cfg.weeklyDays() / 7.0 * cfg.probability() / 100.0;
                if (random.nextDouble() > daily / 3.0) continue;
                if (cfg.autoActivity() && todayCount(id) < cfg.dailyMax()) {
                    generateActivity(id, cfg, LocalDate.now(ZONE));
                    if (cfg.autoCheckin() && random.nextInt(100) < 82) log(id, "CHECKIN", "完成今日打卡");
                    if (cfg.autoPost() && random.nextInt(100) < 32) log(id, "POST", "发布跑步动态");
                }
                if (cfg.autoClub() && random.nextInt(100) < 6) joinClubs(id, cfg, 1);
                touch(id);
            }
        } catch (Exception ignored) { /* 定时模拟失败不影响主服务，下轮重试 */ }
    }

    // ---------- 运动生成 ----------
    /** 历史记录按个人习惯分布：常在固定周几跑，偶尔加练/缺席/休假断档，最近一条在 1-4 天前。 */
    private void backfillCount(long id, Config cfg, int count) {
        if (count < 0 || count > 200) throw new ApiException(400, "历史记录条数需在 0-200 之间");
        Set<DayOfWeek> preferred = preferredWeekdays(id, cfg.weeklyDays());
        List<LocalDate> dates = new ArrayList<>();
        LocalDate cursor = LocalDate.now(ZONE).minusDays(1 + habit(id, 7) % 4);
        int gapLeft = 0;
        boolean gapUsed = false;
        while (dates.size() < count && cursor.isAfter(LocalDate.now(ZONE).minusDays(900))) {
            if (gapLeft > 0) { gapLeft--; cursor = cursor.minusDays(1); continue; }
            // 约四分之一的人在历史里有一次出差/生病/休假断档
            if (!gapUsed && count >= 15 && dates.size() > count / 3 && random.nextInt(100) < 4) {
                gapUsed = true; gapLeft = 5 + random.nextInt(9); continue;
            }
            double prob = preferred.contains(cursor.getDayOfWeek()) ? 0.84 : 0.09;
            if (cursor.getDayOfWeek() == DayOfWeek.SATURDAY || cursor.getDayOfWeek() == DayOfWeek.SUNDAY) prob += 0.05;
            if (random.nextDouble() < prob) dates.add(cursor);
            cursor = cursor.minusDays(1);
        }
        Collections.reverse(dates);
        for (LocalDate date : dates) generateActivity(id, cfg, date);
        touch(id);
    }

    private Set<DayOfWeek> preferredWeekdays(long id, int weeklyDays) {
        List<DayOfWeek> pool = new ArrayList<>(List.of(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SATURDAY,
                DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.SUNDAY, DayOfWeek.FRIDAY));
        Collections.rotate(pool, habit(id, 11) % pool.size());
        Set<DayOfWeek> days = new LinkedHashSet<>(pool.subList(0, Math.min(7, Math.max(1, weeklyDays))));
        if (weeklyDays >= 3 && !days.contains(DayOfWeek.SATURDAY) && !days.contains(DayOfWeek.SUNDAY)
                && habit(id, 13) % 10 < 7) { // 多数人周末至少跑一次
            days.remove(pool.get(Math.min(7, weeklyDays) - 1));
            days.add(habit(id, 17) % 2 == 0 ? DayOfWeek.SATURDAY : DayOfWeek.SUNDAY);
        }
        return days;
    }

    private void generateActivity(long userId, Config cfg, LocalDate date) {
        boolean weekend = date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY;
        Venue venue = pickVenue(userId, cfg.city());
        // 距离：以个人典型距离为中心波动，周末偏长，偶尔恢复短跑或拉长距离
        double typical = cfg.distMinKm().doubleValue()
                + (cfg.distMaxKm().doubleValue() - cfg.distMinKm().doubleValue()) * (0.32 + habit(userId, 19) % 45 / 100.0);
        double distKm = typical * Math.exp(random.nextGaussian() * 0.20);
        int kind = random.nextInt(100);
        String kindName = "轻松跑";
        if (kind < 8) { distKm *= 0.5 + random.nextDouble() * 0.25; kindName = "恢复跑"; }
        else if (kind < 8 + (cfg.longPref() ? 16 : 5)) { distKm *= 1.55 + random.nextDouble() * 0.65; kindName = "长距离"; }
        else if (weekend && random.nextInt(100) < 55) distKm *= 1.12 + random.nextDouble() * 0.28;
        distKm = Math.max(1.2, Math.min(42.2, distKm));
        if (random.nextInt(100) < 22) distKm = Math.max(1.0, Math.round(distKm * 2) / 2.0); // 有人凑整目标
        distKm = Math.round(distKm * 100) / 100.0;
        // 配速：个人基准 ± 日常波动，短跑偏快、长距离偏慢，偶尔节奏跑/放松跑
        int basePace = cfg.paceMinS() + (int) ((cfg.paceMaxS() - cfg.paceMinS()) * (0.25 + habit(userId, 23) % 55 / 100.0));
        int pace = basePace + (int) Math.round(random.nextGaussian() * 13)
                + (int) Math.round((distKm - typical) * 4);
        if ("恢复跑".equals(kindName)) pace += 28 + random.nextInt(25);
        else if (distKm >= 9 && weekend && random.nextInt(100) < 4) { pace -= 24 + random.nextInt(26); kindName = "比赛跑"; }
        else if (distKm >= 5 && distKm <= 15 && !"BEGINNER".equals(cfg.level()) && random.nextInt(100) < 8) {
            pace -= 6 + random.nextInt(14); kindName = "间歇跑";
        }
        else if (random.nextInt(100) < 10) { pace -= 18 + random.nextInt(22); kindName = "节奏跑"; }
        pace = Math.max(195, Math.min(660, pace));
        LocalDateTime localStart = startTime(userId, cfg, date, weekend);
        Instant start = localStart.atZone(ZONE).toInstant();
        // 先生成逐公里分段与逐采样生理曲线，再由采样反推平均/最大心率、步频、爬升等汇总，
        // 保证列表、详情、分圈、采样四处数值互相一致，而不是各算各的。
        Physiology phys = physiology(userId, cfg, venue, distKm, pace, kindName, date, localStart);
        int duration = phys.durationS();
        int avgHr = phys.avgHr(), maxHr = phys.maxHr(), cadence = phys.avgCadence();
        double ascent = phys.ascentM();
        double massKg = 54 + habit(userId, 67) % 30 + (habit(userId, 71) % 10) / 10.0;
        double calories = Math.round(distKm * massKg * 1.02);
        double vo2 = Math.round((switch (cfg.level()) {
            case "BEGINNER" -> 34; case "ADVANCED" -> 50; case "LONG" -> 46; default -> 42;
        } + (420 - pace) / 28.0 + (habit(userId, 73) % 30) / 10.0 - 1.5) * 10) / 10.0;
        long actId = IdWorker.getId();
        int hour = localStart.getHour();
        String timeName = hour < 9 ? "晨跑" : hour >= 18 ? "夜跑" : "户外跑";
        int nameRoll = random.nextInt(100);
        String name = nameRoll < 52 ? venue.name() + timeName
                : nameRoll < 78 ? timeName + " · " + kindName
                : nameRoll < 92 ? kindName + " " + distKm + " km" : timeName;
        jdbc.update("""
                INSERT INTO running_activity(id,user_id,provider_code,external_activity_id,sport_type,activity_name,
                start_time,distance_m,duration_s,moving_duration_s,average_heart_rate,max_heart_rate,average_cadence,
                total_ascent,calories,vo2max,training_load_value,route_status,version,deleted,created_at,updated_at)
                VALUES(?,?,?,?,'OUTDOOR_RUN',?,?,?,?,?,?,?,?,?,?,?,?,'AVAILABLE',0,FALSE,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)""",
                actId, userId, providerFor(userId), "ai-" + UUID.randomUUID(), name, Timestamp(start), distKm * 1000, duration, duration,
                avgHr, maxHr, cadence, ascent, calories, vo2,
                Math.round(duration / 60.0 * Math.max(0.6, (avgHr - 95) / 55.0)));
        persistRoute(userId, actId, venue, start, distKm, phys);
        log(userId, "ACTIVITY", date + " " + name + " " + distKm + " km");
    }

    /** 一次跑步的完整生理曲线：逐公里分段 + 50 米采样，汇总全部由采样反推。 */
    record Physiology(int durationS, int avgHr, int maxHr, int avgCadence, double ascentM, double descentM,
                      double avgStrideM, double avgPowerW, double avgStanceMs, double avgVerticalCm,
                      List<double[]> splits, List<double[]> points) {}
    // splits 每项 {距离米, 配速秒/公里, 平均心率, 最大心率}；points 每项 {累计距离米, 累计秒, 瞬时配速, 心率, 步频, 海拔, 功率, 触地毫秒}

    /**
     * 生理曲线：配速与心率由 {@link AiHeartRateModel} 生成（五级画像、六种训练类型、
     * 心率储备法、一阶滞后、漂移/环境/连续噪声、先采样后分圈、种子可复现）；
     * 本方法只补步频/触地/功率/海拔等跑姿量，汇总全部由采样反推。
     * 现有四档配置映射为五级画像：普通按个人配速/距离习惯分初级/中级，
     * 长距离按配速分进阶/高级，不改数据库结构与管理端选项。
     */
    private Physiology physiology(long userId, Config cfg, Venue venue, double distKm, int targetPace,
                                  String kindName, LocalDate date, LocalDateTime localStart) {
        String level = cfg.level();
        AiHeartRateModel.Level profileLevel = switch (level) {
            case "BEGINNER" -> AiHeartRateModel.Level.NOVICE;
            case "ADVANCED" -> AiHeartRateModel.Level.ADVANCED;
            case "LONG" -> cfg.paceMinS() <= 330 ? AiHeartRateModel.Level.ELITE : AiHeartRateModel.Level.ADVANCED;
            default -> (cfg.paceMaxS() <= 420 || cfg.distMaxKm().doubleValue() >= 12)
                    ? AiHeartRateModel.Level.INTERMEDIATE : AiHeartRateModel.Level.ELEMENTARY;
        };
        AiHeartRateModel.Training training = switch (kindName) {
            case "恢复跑" -> AiHeartRateModel.Training.RECOVERY;
            case "节奏跑" -> AiHeartRateModel.Training.TEMPO;
            case "间歇跑" -> AiHeartRateModel.Training.INTERVAL;
            case "长距离" -> AiHeartRateModel.Training.LONG;
            case "比赛跑" -> AiHeartRateModel.Training.RACE;
            default -> AiHeartRateModel.Training.EASY;
        };
        int age = switch (cfg.ageRange()) { case "18-20" -> 19; case "30-40" -> 35; case "40-50" -> 45; case "50+" -> 55; default -> 26; };
        int hrMax = 220 - age + (habit(userId, 79) % 11) - 5;
        int resting = 52 + habit(userId, 89) % 16
                - switch (profileLevel) { case ADVANCED -> 4; case ELITE -> 7; case NOVICE -> -3; default -> 0; };
        int threshold = (int) Math.round(resting + (0.82 + profileLevel.ordinal() * 0.015) * (hrMax - resting));
        // 环境随季节/城市/日期变化：夏季更热更湿，补水充足程度因人因次而异
        double seasonTemp = switch (date.getMonthValue()) {
            case 12, 1, 2 -> 6; case 3, 4, 11 -> 15; case 5, 10 -> 22; case 6, 9 -> 27; default -> 31;
        };
        double temp = seasonTemp + (habit(userId, 131) % 70) / 10.0 - 3.5
                + ("哈尔滨".equals(cfg.city()) || "沈阳".equals(cfg.city()) ? -6 : "广州".equals(cfg.city()) || "深圳".equals(cfg.city()) ? 3 : 0);
        double humidity = 45 + habit(userId, 137) % 45;
        double hydration = 0.45 + (habit(userId, 139) % 55) / 100.0;
        long seed = userId * 1_000_003L ^ date.toEpochDay() * 97_409L
                ^ (long) localStart.getHour() * 3600 + localStart.getMinute() * 60L
                ^ Double.doubleToLongBits(distKm) ^ (long) targetPace << 17 ^ training.ordinal() << 29;
        AiHeartRateModel.Result model = AiHeartRateModel.generate(new AiHeartRateModel.Input(
                new AiHeartRateModel.Profile(profileLevel, hrMax, resting, threshold, age),
                training, distKm, targetPace,
                new AiHeartRateModel.Environment(temp, humidity, hydration), seed));
        // 分圈直接取模型按累计距离边界从采样算出的结果（含平均/最大心率）
        List<double[]> splits = new ArrayList<>();
        for (AiHeartRateModel.Lap lap : model.laps())
            splits.add(new double[]{lap.distanceM(), lap.paceS(), lap.avgHeartRate(), lap.maxHeartRate()});
        // ---- 海拔与跑姿：在模型采样点上补齐 ----
        double baseAlt = 8 + habit(userId, 97) % 90;
        double amp = switch (venue.type()) { case "TRACK" -> 0.5; case "GREENWAY" -> 1.3; default -> 2.4 + habit(userId, 101) % 4 * 0.6; };
        double wave1 = 0.9 + habit(userId, 103) % 40 / 20.0, wave2 = 2.3 + habit(userId, 107) % 50 / 16.0;
        double ph1 = habit(userId, 109) % 628 / 100.0, ph2 = habit(userId, 113) % 628 / 100.0;
        double massKg = 54 + habit(userId, 67) % 30 + (habit(userId, 71) % 10) / 10.0;
        double cadBase = switch (profileLevel) {
            case NOVICE -> 170; case ELEMENTARY -> 173; case INTERMEDIATE -> 176; case ADVANCED -> 180; case ELITE -> 183;
        } + (habit(userId, 127) % 9) - 4;
        Random poseRnd = new Random(seed ^ 0x5DEECE66DL);
        List<double[]> points = new ArrayList<>();
        double totalM = distKm * 1000, ascent = 0, descent = 0, cadNoise = 0;
        double prevAlt = altAt(0, distKm, baseAlt, amp, wave1, wave2, ph1, ph2), prevDist = 0;
        for (AiHeartRateModel.Sample smp : model.samples()) {
            double frac = totalM == 0 ? 1 : smp.distanceM() / totalM;
            double alt = altAt(frac, distKm, baseAlt, amp, wave1, wave2, ph1, ph2);
            double segM = Math.max(1, smp.distanceM() - prevDist);
            double grad = smp.distanceM() == 0 ? 0 : (alt - prevAlt) / segM;
            if (smp.distanceM() > 0) { if (alt > prevAlt) ascent += alt - prevAlt; else descent += prevAlt - alt; }
            double speed = 1000.0 / smp.paceS();
            cadNoise = 0.65 * cadNoise + poseRnd.nextGaussian() * 1.6;
            double cadence = Math.max(152, Math.min(198,
                    cadBase + (speed - 2.9) * 4.5 - frac * (profileLevel == AiHeartRateModel.Level.NOVICE ? 4 : 2) + cadNoise));
            double stance = Math.max(185, Math.min(340, 302 - speed * 24
                    + switch (profileLevel) { case NOVICE -> 16; case ADVANCED -> -12; case ELITE -> -18; default -> 0; }
                    + frac * 9 + poseRnd.nextGaussian() * 4));
            double power = Math.max(60, massKg * speed * (1.04 + grad * 6)
                    * (profileLevel.ordinal() >= 3 ? 0.97 : 1.0) + poseRnd.nextGaussian() * 4);
            points.add(new double[]{smp.distanceM(), smp.timeS(), smp.paceS(), smp.heartRate(),
                    cadence, alt, power, stance});
            prevAlt = alt; prevDist = smp.distanceM();
        }
        double wTime = 0, cadSum = 0, powSum = 0, stanceSum = 0;
        for (int i = 1; i < points.size(); i++) {
            double dt = points.get(i)[1] - points.get(i - 1)[1];
            wTime += dt; cadSum += points.get(i)[4] * dt;
            powSum += points.get(i)[6] * dt; stanceSum += points.get(i)[7] * dt;
        }
        int avgHr = (int) Math.round(model.avgHeartRate());
        int avgCad = (int) Math.round(cadSum / wTime);
        double avgStride = (totalM / (model.durationS() / 60.0)) / avgCad;
        double avgVertical = Math.max(5.5, Math.min(12.5, 11.2 - (1000.0 / targetPace - 2.2) * 1.5
                + switch (profileLevel) { case NOVICE -> 0.9; case ADVANCED -> -0.8; case ELITE -> -1.1; default -> 0; }));
        return new Physiology((int) Math.round(model.durationS()), avgHr,
                Math.max((int) Math.round(model.maxHeartRate()), avgHr + 3), avgCad,
                Math.round(ascent * 10) / 10.0, Math.round(descent * 10) / 10.0,
                Math.round(avgStride * 100) / 100.0, Math.round(powSum / wTime),
                Math.round(stanceSum / wTime), Math.round(avgVertical * 10) / 10.0, splits, points);
    }

    private double altAt(double frac, double distKm, double base, double amp,
                         double wave1, double wave2, double ph1, double ph2) {
        double cycles = Math.max(1, distKm / 3.6);
        return base + amp * Math.sin(frac * cycles * wave1 * Math.PI + ph1)
                + amp * 0.45 * Math.sin(frac * cycles * wave2 * Math.PI + ph2);
    }

    /** 出发时间：多数在常用时段的习惯时刻附近，偶尔换时段；周末晨跑常睡个懒觉。 */
    private LocalDateTime startTime(long userId, Config cfg, LocalDate date, boolean weekend) {
        String slot = pickSlot(userId, cfg.timeSlots());
        if (weekend && "MORNING".equals(slot) && random.nextInt(100) < 28) slot = "FORENOON";
        int[] window = switch (slot) {
            case "MORNING" -> new int[]{5 * 60 + 20, 8 * 60 + 40};
            case "FORENOON" -> new int[]{8 * 60 + 40, 11 * 60 + 30};
            case "AFTERNOON" -> new int[]{14 * 60 + 30, 17 * 60 + 50};
            default -> new int[]{18 * 60 + 10, 21 * 60 + 40};
        };
        int habitMinute = window[0] + habit(userId, 29 + slot.hashCode() % 7) % Math.max(1, window[1] - window[0]);
        int minute = random.nextInt(100) < 72
                ? habitMinute + (int) Math.round(random.nextGaussian() * 14)
                : window[0] + random.nextInt(window[1] - window[0]);
        minute = Math.max(window[0] - 15, Math.min(window[1] + 15, minute));
        return date.atTime(minute / 60, minute % 60, random.nextInt(60));
    }

    private String pickSlot(long userId, List<String> slots) {
        int roll = random.nextInt(100);
        if (roll < 76) return slots.get(0);                                   // 常用时段
        if (roll < 92 && slots.size() > 1) return slots.get(1 + random.nextInt(slots.size() - 1)); // 次选时段
        List<String> all = List.of("MORNING", "FORENOON", "AFTERNOON", "EVENING");
        return all.get(random.nextInt(all.size()));                           // 偶尔完全换个时间
    }

    /** 常去地点：约七成去固定地点，其余去同城其他公园/绿道/跑道。 */
    private Venue pickVenue(long userId, String city) {
        List<Venue> venues = VENUES.getOrDefault(city, VENUES.get("杭州"));
        int home = habit(userId, 31) % venues.size();
        if (random.nextInt(100) < 72 || venues.size() == 1) return venues.get(home);
        int other;
        do { other = random.nextInt(venues.size()); } while (other == home);
        return venues.get(other);
    }

    /** 由用户 id 派生的稳定个人习惯值（同一人长期一致，不同人不同）。 */
    private int habit(long userId, int salt) {
        long h = userId ^ (salt * 0x9E3779B97F4A7C15L);
        h ^= h >>> 33; h *= 0xff51afd7ed558ccdL; h ^= h >>> 33;
        return (int) Math.floorMod(h, 100_000);
    }

    /** 在公园/绿道/跑道锚点周边生成合理轨迹 + 30 秒采样 + 公里分圈。
     *  公园与小区为小环线多圈、跑道为 400 米椭圆多圈、绿道为沿线往返，
     *  轨迹平滑且总长按 haversine 缩放与声明距离一致（误差 <1%）。 */
    private void persistRoute(long userId, long actId, Venue venue, Instant start, double distKm, Physiology phys) {
        List<double[]> offsets = routeOffsets(userId, venue, distKm * 1000);
        List<FitRouteParser.Point> segment = toPoints(venue.lat(), venue.lng(), offsets, 1.0);
        double measured = polylineM(segment);
        if (measured > 0) segment = toPoints(venue.lat(), venue.lng(), offsets, distKm * 1000 / measured);
        int segPts = segment.size() - 1;
        List<FitRouteParser.Sample> samples = new ArrayList<>();
        for (double[] pt : phys.points()) {
            FitRouteParser.Point p = segment.get(Math.min(segPts, (int) Math.round(pt[0] / (distKm * 1000) * segPts)));
            samples.add(new FitRouteParser.Sample(start.plusSeconds(Math.round(pt[1])), pt[0], pt[2],
                    (int) Math.round(pt[3]), (int) Math.round(pt[4]), Math.round(pt[5] * 10) / 10.0,
                    p.latitude(), p.longitude(), (int) Math.round(pt[6]), (double) Math.round(pt[7])));
        }
        // 分圈由采样聚合：配速取分段值（与总时长一致），心率/步频/功率/爬升取圈内采样
        List<FitRouteParser.Lap> laps = new ArrayList<>();
        double lapStartM = 0, lapStartT = 0;
        for (int k = 0; k < phys.splits().size(); k++) {
            double lapDist = phys.splits().get(k)[0], lapPace = phys.splits().get(k)[1];
            double lapEndM = lapStartM + lapDist, lapSeconds = lapDist / 1000.0 * lapPace;
            double hrS = 0, cadS = 0, powS = 0, asc = 0, desc = 0, w = 0; int hrMaxLap = 0;
            for (int i = 1; i < phys.points().size(); i++) {
                double[] a = phys.points().get(i - 1), b = phys.points().get(i);
                if (b[0] <= lapStartM || a[0] >= lapEndM) continue;
                double dt = b[1] - a[1];
                hrS += b[3] * dt; cadS += b[4] * dt; powS += b[6] * dt; w += dt;
                hrMaxLap = Math.max(hrMaxLap, (int) Math.round(b[3]));
                if (b[5] > a[5]) asc += b[5] - a[5]; else desc += a[5] - b[5];
            }
            laps.add(new FitRouteParser.Lap(k + 1, start.plusSeconds(Math.round(lapStartT)),
                    start.plusSeconds(Math.round(lapStartT + lapSeconds)), lapDist, lapSeconds, 0,
                    phys.splits().get(k).length > 2 ? (int) Math.round(phys.splits().get(k)[2])
                            : w > 0 ? (int) Math.round(hrS / w) : phys.avgHr(),
                    phys.splits().get(k).length > 3 ? (int) Math.round(phys.splits().get(k)[3])
                            : Math.max(hrMaxLap, phys.avgHr()),
                    w > 0 ? (int) Math.round(cadS / w) : phys.avgCadence(),
                    w > 0 ? Math.round(powS / w) : phys.avgPowerW(),
                    Math.round(asc * 10) / 10.0, Math.round(desc * 10) / 10.0));
            lapStartM = lapEndM; lapStartT += lapSeconds;
        }
        Map<String, Double> summary = new LinkedHashMap<>();
        summary.put("distanceM", distKm * 1000); summary.put("durationS", (double) phys.durationS());
        summary.put("movingDurationS", (double) phys.durationS());
        summary.put("averageHeartRate", (double) phys.avgHr()); summary.put("maxHeartRate", (double) phys.maxHr());
        summary.put("averageCadence", (double) phys.avgCadence());
        summary.put("averageStrideLengthM", phys.avgStrideM());
        summary.put("averagePowerW", phys.avgPowerW());
        summary.put("averageGroundContactTimeMs", phys.avgStanceMs());
        summary.put("averageVerticalOscillationCm", phys.avgVerticalCm());
        summary.put("averageVerticalRatio", Math.round(phys.avgVerticalCm() / (phys.avgStrideM() * 100) * 1000) / 10.0);
        summary.put("totalAscentM", phys.ascentM()); summary.put("totalDescentM", phys.descentM());
        summary.put("bestKilometerPaceSeconds", phys.splits().stream().mapToDouble(x -> x[1]).min().orElse(0));
        summary.put("movingAveragePaceSeconds", phys.durationS() / distKm);
        summary.put("adjustedPaceSeconds", Math.round((phys.durationS() / distKm
                - Math.min(18, phys.ascentM() / distKm * 1.1)) * 10) / 10.0);
        var route = new FitRouteParser.Route(List.of(segment), segment.size(), start,
                start.plusSeconds(phys.durationS()), samples, laps, summary);
        routes.persistImported(userId, actId, gpx(samples).getBytes(StandardCharsets.UTF_8), "gpx", route);
    }

    /** 以米为单位的轨迹偏移（x 东、y 北）：按地点类型生成平滑路线，采样间距约 35 米。 */
    private List<double[]> routeOffsets(long userId, Venue venue, double totalM) {
        List<double[]> pts = new ArrayList<>();
        double heading = Math.toRadians(venue.headingDeg() + (habit(userId, 37) % 40) - 20);
        double cosH = Math.cos(heading), sinH = Math.sin(heading);
        double startAngle = habit(userId, 41) % 360 * Math.PI / 180.0;
        if (random.nextInt(100) < 18) startAngle = random.nextDouble() * Math.PI * 2; // 偶尔换个入口起跑
        boolean clockwise = habit(userId, 43) % 10 < 7;
        double stepM = 35;
        if ("GREENWAY".equals(venue.type())) {
            // 沿绿道去程 + U 形掉头 + 平行回程，弯曲平缓
            double half = totalM / 2;
            double bendAmp = 14 + habit(userId, 47) % 22;
            double bendWave = 650 + habit(userId, 53) % 450;
            int n = Math.max(24, (int) (totalM / stepM));
            for (int i = 0; i <= n; i++) {
                double d = totalM * i / n;
                double along, side;
                if (d <= half) { along = d; side = bendAmp * Math.sin(d / bendWave * Math.PI * 2); }
                else { double back = d - half; along = half - back;
                       side = bendAmp * Math.sin(along / bendWave * Math.PI * 2) + 5; }
                pts.add(rotate(along, side, cosH, sinH));
            }
            return pts;
        }
        double loopM = "TRACK".equals(venue.type()) ? 400 : Math.max(700, venue.loopM());
        double laps = totalM / loopM;
        int n = Math.max(36, (int) (totalM / stepM));
        for (int i = 0; i <= n; i++) {
            double frac = (double) i / n;
            double angle = startAngle + (clockwise ? -1 : 1) * frac * laps * Math.PI * 2;
            int lap = (int) Math.floor(frac * laps);
            double lane = 1 + (((lap * 37 + habit(userId, 59)) % 5) - 2) * 0.004; // 每圈跑道位置略有不同
            double x, y;
            if ("TRACK".equals(venue.type())) {
                // 400 米标准跑道：两条直道 + 两个半圆弯道
                double r = 36.5 * lane, straight = 84.39;
                double t = ((angle / (Math.PI * 2)) % 1 + 1) % 1 * 400;
                if (t < straight) { x = -straight / 2 + t; y = -r; }
                else if (t < straight + Math.PI * r) { double a = -Math.PI / 2 + (t - straight) / r;
                    x = straight / 2 + r * Math.cos(a); y = r * Math.sin(a); }
                else if (t < 2 * straight + Math.PI * r) { x = straight / 2 - (t - straight - Math.PI * r); y = r; }
                else { double a = Math.PI / 2 + (t - 2 * straight - Math.PI * r) / r;
                    x = -straight / 2 + r * Math.cos(a); y = r * Math.sin(a); }
            } else {
                // 公园环线：椭圆略带平缓起伏，像绕湖/绕园步道，不做随机锯齿
                double rx = loopM / (2 * Math.PI) * 1.22, ry = loopM / (2 * Math.PI) * 0.82;
                double wobble = 1 + 0.07 * Math.sin(angle * 2 + startAngle) + 0.04 * Math.sin(angle * 3);
                x = rx * wobble * lane * Math.cos(angle);
                y = ry * wobble * lane * Math.sin(angle);
            }
            // 1-2 米平滑 GPS 漂移
            x += 1.6 * Math.sin(frac * 90 + startAngle);
            y += 1.6 * Math.cos(frac * 74 + startAngle);
            pts.add(rotate(x, y, cosH, sinH));
        }
        return pts;
    }

    private double[] rotate(double x, double y, double cosH, double sinH) {
        return new double[]{x * sinH + y * cosH, x * cosH - y * sinH}; // 返回 {北向, 东向} 偏移
    }

    private List<FitRouteParser.Point> toPoints(double lat0, double lng0, List<double[]> offsets, double scale) {
        List<FitRouteParser.Point> pts = new ArrayList<>();
        for (double[] o : offsets)
            pts.add(new FitRouteParser.Point(lat0 + o[0] * scale / 111_320.0,
                    lng0 + o[1] * scale / (111_320.0 * Math.cos(Math.toRadians(lat0)))));
        return pts;
    }

    public static double polylineM(List<FitRouteParser.Point> pts) {
        double total = 0;
        for (int i = 1; i < pts.size(); i++) {
            double dLat = Math.toRadians(pts.get(i).latitude() - pts.get(i - 1).latitude());
            double dLng = Math.toRadians(pts.get(i).longitude() - pts.get(i - 1).longitude());
            double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                    + Math.cos(Math.toRadians(pts.get(i - 1).latitude())) * Math.cos(Math.toRadians(pts.get(i).latitude()))
                    * Math.sin(dLng / 2) * Math.sin(dLng / 2);
            total += 2 * 6_371_000 * Math.asin(Math.sqrt(a));
        }
        return total;
    }

    private String gpx(List<FitRouteParser.Sample> samples) {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"PaoChong\"><trk><trkseg>\n");
        for (var s : samples)
            sb.append("<trkpt lat=\"").append(s.latitude()).append("\" lon=\"").append(s.longitude())
              .append("\"><time>").append(s.timestamp()).append("</time><ele>").append(s.altitudeM()).append("</ele></trkpt>\n");
        return sb.append("</trkseg></trk></gpx>").toString();
    }

    // ---------- 跑团 ----------
    private int joinClubs(long userId, Config cfg, int want) {
        int joined = 0;
        var clubs = jdbc.queryForList("""
                SELECT c.id,c.club_name,c.join_type FROM running_club c
                WHERE c.deleted=FALSE AND c.status='ACTIVE'
                AND NOT EXISTS(SELECT 1 FROM running_club_member m WHERE m.club_id=c.id AND m.user_id=? AND m.status='ACTIVE')
                ORDER BY CASE WHEN c.region=? THEN 0 ELSE 1 END, RAND() LIMIT ?""", userId, cfg.city(), want);
        for (var c : clubs) {
            long clubId = ((Number) c.get("id")).longValue();
            String joinType = String.valueOf(c.get("join_type"));
            if ("PUBLIC".equals(joinType)) {
                if (jdbc.update("UPDATE running_club_member SET status='ACTIVE',joined_at=CURRENT_TIMESTAMP WHERE club_id=? AND user_id=?", clubId, userId) == 0)
                    jdbc.update("INSERT INTO running_club_member(club_id,user_id,role,status) VALUES(?,?,'MEMBER','ACTIVE')", clubId, userId);
                jdbc.update("UPDATE running_club SET member_count=(SELECT COUNT(*) FROM running_club_member WHERE club_id=? AND status='ACTIVE') WHERE id=?", clubId, clubId);
                log(userId, "JOIN_CLUB", "加入跑团「" + c.get("club_name") + "」");
                joined++;
            } else if ("APPROVAL".equals(joinType)) {
                long pending = count("SELECT COUNT(*) FROM running_club_application WHERE club_id=? AND user_id=? AND status='PENDING'", clubId, userId);
                if (pending == 0) {
                    jdbc.update("INSERT INTO running_club_application(club_id,user_id,application_message,status) VALUES(?,?,?,'PENDING')",
                            clubId, userId, pick(new String[]{"喜欢跑步，想和大家一起坚持！", "平时在" + cfg.city() + "跑步，希望加入一起打卡。",
                                    "朋友推荐来的，想找个跑团互相监督。", "备战半马中，想跟大家一起拉长距离。"}));
                    log(userId, "APPLY_CLUB", "申请加入跑团「" + c.get("club_name") + "」");
                    joined++;
                }
            }
        }
        return joined;
    }

    /** 跑团太少时，让达标的 AI 用户创建跑团，广场保持活跃。 */
    private void ensureClubs() {
        long clubs = count("SELECT COUNT(*) FROM running_club WHERE deleted=FALSE AND status='ACTIVE'");
        if (clubs >= 3) return;
        var candidates = jdbc.queryForList("""
                SELECT c.user_id,c.city FROM ai_user_config c
                WHERE NOT EXISTS(SELECT 1 FROM running_club WHERE owner_user_id=c.user_id AND deleted=FALSE)
                AND (SELECT COALESCE(SUM(distance_m),0) FROM running_activity WHERE user_id=c.user_id AND deleted=FALSE
                     AND start_time>=?) >= 100000
                ORDER BY RAND() LIMIT ?""", Timestamp(Instant.now().minus(Duration.ofDays(30))), 3 - clubs);
        for (var cand : candidates) {
            long owner = ((Number) cand.get("user_id")).longValue();
            String name = pick(CLUB_NAMES);
            if (count("SELECT COUNT(*) FROM running_club WHERE club_name=? AND deleted=FALSE", name) > 0)
                name = cand.get("city") + name;
            String code;
            do { code = "CLUB-" + randomCode(8); }
            while (count("SELECT COUNT(*) FROM running_club WHERE club_code=?", code) > 0);
            jdbc.update("INSERT INTO running_club(club_code,club_name,description,region,club_type,join_type,announcement,owner_user_id,member_count) VALUES(?,?,?,?,?,'PUBLIC',?,?,1)",
                    code, name, "找到志同道合的跑友，一起坚持每一步。", cand.get("city"), "GENERAL",
                    "每周三、周六晨跑集合，欢迎加入！", owner);
            Long clubId = jdbc.queryForObject("SELECT id FROM running_club WHERE club_code=?", Long.class, code);
            jdbc.update("INSERT INTO running_club_member(club_id,user_id,role,status) VALUES(?,?,'OWNER','ACTIVE')", clubId, owner);
            log(owner, "CREATE_CLUB", "创建跑团「" + name + "」");
            // 其他 AI 用户随即加入新团
            for (Map<String, Object> u : jdbc.queryForList(
                    "SELECT user_id FROM ai_user_config WHERE running=TRUE AND auto_club=TRUE AND user_id<>? ORDER BY RAND() LIMIT 6", owner))
                if (random.nextInt(100) < 42) { long uid = ((Number) u.get("user_id")).longValue(); joinClubs(uid, configOf(uid), 1); }
        }
    }

    // ---------- 工具 ----------
    private Row row(long id) {
        Instant since30 = Instant.now().minus(Duration.ofDays(30));
        return jdbc.query("""
                SELECT u.id,u.nickname,u.username,u.created_at,p.runner_code,p.avatar,p.signature,c.*,
                  (SELECT COALESCE(SUM(distance_m),0)/1000 FROM running_activity WHERE user_id=u.id AND deleted=FALSE) AS total_km,
                  (SELECT COALESCE(SUM(distance_m),0)/1000 FROM running_activity WHERE user_id=u.id AND deleted=FALSE AND start_time>=?) AS recent_km,
                  (SELECT COUNT(*) FROM running_club_member WHERE user_id=u.id AND status='ACTIVE') AS club_count,
                  (SELECT COUNT(*) FROM running_activity WHERE user_id=u.id AND deleted=FALSE) AS act_count
                FROM ai_user_config c JOIN sys_user u ON u.id=c.user_id LEFT JOIN user_profile p ON p.user_id=u.id
                WHERE u.id=?""", (rs, i) -> new Row(
                String.valueOf(rs.getLong("id")), rs.getString("nickname"), rs.getString("username"),
                rs.getString("runner_code"), rs.getString("avatar"), rs.getString("city"), rs.getString("level"), providerOf(rs),
                km(rs.getBigDecimal("total_km")), km(rs.getBigDecimal("recent_km")), rs.getLong("club_count"),
                rs.getLong("act_count"), instant(rs.getTimestamp("last_active_at")), rs.getBoolean("running"),
                instant(rs.getTimestamp("created_at")), config(rs)), Timestamp(since30), id).get(0);
    }

    private Config configOf(long id) {
        return jdbc.query("SELECT c.*,p.signature FROM ai_user_config c LEFT JOIN user_profile p ON p.user_id=c.user_id WHERE c.user_id=?",
                (rs, i) -> config(rs), id).get(0);
    }

    private Config config(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Config(rs.getString("city"), rs.getString("level"), rs.getString("gender_pref"), rs.getString("age_range"),
                rs.getBigDecimal("dist_min_km"), rs.getBigDecimal("dist_max_km"), rs.getInt("pace_min_s"), rs.getInt("pace_max_s"),
                rs.getInt("weekly_days"), rs.getBoolean("long_pref"),
                Arrays.asList(rs.getString("time_slots").split(",")), rs.getBoolean("running"),
                rs.getBoolean("auto_activity"), rs.getBoolean("auto_club"), rs.getBoolean("auto_checkin"),
                rs.getBoolean("auto_post"), rs.getInt("probability"), rs.getInt("daily_max"), rs.getString("signature"));
    }

    /** AI 用户唯一数据来源：高驰/佳明/华为随机其一，创建时绑定，全部记录同源。 */
    static final String[] AI_PROVIDERS = {"COROS", "GARMIN", "HUAWEI"};
    private String randomProvider() { return AI_PROVIDERS[random.nextInt(AI_PROVIDERS.length)]; }
    private String providerOf(java.sql.ResultSet rs) throws java.sql.SQLException {
        String v = rs.getString("provider_code");
        return v != null && java.util.List.of(AI_PROVIDERS).contains(v) ? v : "COROS";
    }
    /** 取该 AI 用户绑定品牌；存量未分配（迁移前）时随机补分配并落库，保证单源。 */
    private String providerFor(long userId) {
        var rows = jdbc.queryForList("SELECT provider_code FROM ai_user_config WHERE user_id=?", String.class, userId);
        String v = rows.isEmpty() ? null : rows.get(0);
        if (v != null && java.util.List.of(AI_PROVIDERS).contains(v)) return v;
        v = randomProvider();
        jdbc.update("UPDATE ai_user_config SET provider_code=? WHERE user_id=?", v, userId);
        return v;
    }

    private void insertConfig(long id, Config cfg) {
        jdbc.update("""
                INSERT INTO ai_user_config(user_id,provider_code,city,level,gender_pref,age_range,dist_min_km,dist_max_km,pace_min_s,
                pace_max_s,weekly_days,long_pref,time_slots,running,auto_activity,auto_club,auto_checkin,auto_post,
                probability,daily_max) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                id, randomProvider(), cfg.city(), cfg.level(), cfg.genderPref(), cfg.ageRange(), cfg.distMinKm(), cfg.distMaxKm(),
                cfg.paceMinS(), cfg.paceMaxS(), cfg.weeklyDays(), cfg.longPref(), String.join(",", cfg.timeSlots()),
                cfg.running(), cfg.autoActivity(), cfg.autoClub(), cfg.autoCheckin(), cfg.autoPost(),
                cfg.probability(), cfg.dailyMax());
    }

    public Config defaultConfig(String city, String level, List<String> slots, boolean running) {
        String gender = random.nextInt(100) < 45 ? "FEMALE" : random.nextInt(100) < 82 ? "MALE" : "HIDDEN";
        String age = pick(new String[]{"18-20", "20-30", "20-30", "20-30", "30-40", "30-40", "40-50"});
        boolean autoClub = random.nextInt(100) < 72; // 不是所有人都想加入跑团
        boolean autoCheckin = random.nextInt(100) < 85;
        boolean autoPost = random.nextInt(100) < 38;
        int probability = 52 + random.nextInt(36);
        // 同水平内个人参数也各不相同：距离/配速/周天数带个体差异
        double distScale = 0.82 + random.nextDouble() * 0.42;
        int paceShift = random.nextInt(41) - 20;
        int dayShift = random.nextInt(100) < 30 ? -1 : random.nextInt(100) < 30 ? 1 : 0;
        return switch (level) {
            case "BEGINNER" -> new Config(city, level, gender, age, bd2(2 * distScale), bd2(5 * distScale),
                    420 + paceShift, 510 + paceShift, clampDays(3 + dayShift), false, slots, running, true, autoClub, autoCheckin, autoPost, probability, 1, null);
            case "ADVANCED" -> new Config(city, level, gender, age, bd2(8 * distScale), bd2(16 * distScale),
                    285 + paceShift, 345 + paceShift, clampDays(5 + dayShift), true, slots, running, true, autoClub, autoCheckin, autoPost, probability, 1, null);
            case "LONG" -> new Config(city, level, gender, age, bd2(12 * distScale), bd2(24 * distScale),
                    330 + paceShift, 420 + paceShift, clampDays(4 + dayShift), true, slots, running, true, autoClub, autoCheckin, autoPost, probability, 1, null);
            default -> new Config(city, "NORMAL", gender, age, bd2(3 * distScale), bd2(10 * distScale),
                    360 + paceShift, 450 + paceShift, clampDays(4 + dayShift), random.nextInt(100) < 25, slots, running, true, autoClub, autoCheckin, autoPost, probability, 1, null);
        };
    }

    private int clampDays(int days) { return Math.max(2, Math.min(6, days)); }
    private BigDecimal bd2(double v) { return BigDecimal.valueOf(Math.round(v * 10) / 10.0); }

    /** 概率加入跑团：社交意愿因人而异，约三至五成加入（少数加 2 个），其余独跑。 */
    private void maybeJoinClubs(long id, Config cfg) {
        if (!cfg.autoClub()) return;
        int social = 28 + habit(id, 61) % 30; // 28%-57%
        int roll = random.nextInt(100);
        if (roll < social - 8) joinClubs(id, cfg, 1);
        else if (roll < social) joinClubs(id, cfg, 2);
    }

    /** 管理端一键登录：签发 2 小时有效的独立令牌（仅存哈希），新标签页凭令牌以该用户身份访问用户端，不影响管理端会话。 */
    @Transactional
    public String impersonate(Long id, Long adminId) {
        requireAi(id);
        jdbc.update("DELETE FROM ai_impersonation_token WHERE expires_at<CURRENT_TIMESTAMP OR user_id=?", id);
        byte[] raw = new byte[32]; random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        jdbc.update("INSERT INTO ai_impersonation_token(token_hash,user_id,admin_id,expires_at) VALUES(?,?,?,?)",
                sha256(token), id, adminId, Timestamp(Instant.now().plus(Duration.ofHours(2))));
        log(id, "IMPERSONATE", "管理员一键登录该用户（独立令牌，2 小时有效）");
        return token;
    }

    public static String sha256(String value) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private void validate(Config cfg) {
        if (cfg == null || !CITIES.containsKey(cfg.city())) throw new ApiException(400, "所在城市不合法");
        if (!Set.of("BEGINNER", "NORMAL", "ADVANCED", "LONG").contains(cfg.level())) throw new ApiException(400, "跑步水平不合法");
        if (cfg.distMinKm() == null || cfg.distMaxKm() == null || cfg.distMinKm().signum() <= 0
                || cfg.distMaxKm().compareTo(cfg.distMinKm()) < 0 || cfg.distMaxKm().compareTo(bd(60)) > 0)
            throw new ApiException(400, "单次距离范围不合法");
        if (cfg.paceMinS() < 180 || cfg.paceMaxS() > 720 || cfg.paceMaxS() < cfg.paceMinS())
            throw new ApiException(400, "配速范围不合法");
        if (cfg.weeklyDays() < 1 || cfg.weeklyDays() > 7) throw new ApiException(400, "每周跑步天数需在 1-7 之间");
        if (cfg.probability() < 0 || cfg.probability() > 100) throw new ApiException(400, "行为概率需在 0-100 之间");
        if (cfg.dailyMax() < 1 || cfg.dailyMax() > 3) throw new ApiException(400, "每日最多记录需在 1-3 之间");
        if (cfg.timeSlots() == null || cfg.timeSlots().isEmpty()
                || !Set.of("MORNING", "FORENOON", "AFTERNOON", "EVENING").containsAll(cfg.timeSlots()))
            throw new ApiException(400, "跑步时段不合法");
    }

    private void requireAi(Long id) {
        if (id == null || count("SELECT COUNT(*) FROM ai_user_config WHERE user_id=?", id) == 0)
            throw new ApiException(404, "AI 用户不存在");
    }

    private long todayCount(long id) {
        Instant dayStart = LocalDate.now(ZONE).atStartOfDay(ZONE).toInstant();
        return count("SELECT COUNT(*) FROM running_activity WHERE user_id=? AND deleted=FALSE AND start_time>=?", id, Timestamp(dayStart));
    }

    private void touch(long id) {
        jdbc.update("UPDATE ai_user_config SET last_active_at=CURRENT_TIMESTAMP WHERE user_id=?", id);
    }

    private void log(long userId, String action, String detail) {
        jdbc.update("INSERT INTO ai_user_log(user_id,action,detail) VALUES(?,?,?)", userId, action, detail);
        touch(userId);
    }

    private List<String> weightedLevels(Map<String, Integer> weights) {
        List<String> levels = new ArrayList<>();
        Map<String, Integer> w = weights == null || weights.isEmpty()
                ? Map.of("BEGINNER", 3, "NORMAL", 5, "ADVANCED", 2, "LONG", 1) : weights;
        w.forEach((k, v) -> { if (Set.of("BEGINNER", "NORMAL", "ADVANCED", "LONG").contains(k) && v != null && v > 0)
            for (int i = 0; i < v; i++) levels.add(k); });
        return levels.isEmpty() ? List.of("NORMAL") : levels;
    }

    private String randomNickname() {
        for (int i = 0; i < 40; i++) {
            int roll = random.nextInt(100);
            String nick;
            if (roll < 40) nick = pick(NICK_CN);
            else if (roll < 65) nick = pick(NICK_EN) + (random.nextInt(100) < 45 ? String.valueOf(10 + random.nextInt(90)) : "");
            else if (roll < 90) nick = pick(NICK_NET);
            else nick = pick(NICK_EN) + " " + pick(new String[]{"Chen", "Wang", "Li", "Liu", "Zhang", "Yang", "Zhou", "Wu"});
            if (count("SELECT COUNT(*) FROM sys_user WHERE nickname=?", nick) == 0) return nick;
        }
        return pick(NICK_NET) + random.nextInt(1000);
    }

    /** 本地生成头像（不依赖外链）：女性偏风景/花海/晚霞，男性偏山川/城市/跑道，隐藏随机。 */
    private String avatar(String nickname, String genderPref) {
        boolean female = "FEMALE".equals(genderPref) || (!"MALE".equals(genderPref) && random.nextBoolean());
        String[][] femaleScenes = {{"#F6C6D8", "#F9E2AE", "#E88CA0"}, {"#BFE3D0", "#E9F5ED", "#65B985"},
                {"#FAD9C1", "#F6A6B2", "#D96C85"}, {"#C9D7F5", "#F3E5F5", "#8E7CC3"}};
        String[][] maleScenes = {{"#1F4E5F", "#2E86AB", "#65B985"}, {"#26352D", "#197A4E", "#9BC53D"},
                {"#2B3A55", "#4A90A4", "#F2C14E"}, {"#3E4A3D", "#269B65", "#E07A5F"}};
        String[] c = female ? femaleScenes[random.nextInt(femaleScenes.length)] : maleScenes[random.nextInt(maleScenes.length)];
        int sunX = 24 + random.nextInt(80), sunY = 22 + random.nextInt(26);
        StringBuilder svg = new StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' width='128' height='128'>")
                .append("<defs><linearGradient id='g' x1='0' y1='0' x2='0' y2='1'>")
                .append("<stop offset='0' stop-color='").append(c[0]).append("'/>")
                .append("<stop offset='1' stop-color='").append(c[1]).append("'/></linearGradient></defs>")
                .append("<rect width='128' height='128' fill='url(#g)'/>")
                .append("<circle cx='").append(sunX).append("' cy='").append(sunY).append("' r='13' fill='")
                .append(female ? "#FFF3D6" : "#F2C14E").append("' opacity='.95'/>");
        if (female) {
            // 远山 + 花海
            svg.append("<path d='M0 84 Q32 58 64 80 T128 74 V128 H0 Z' fill='").append(c[2]).append("' opacity='.55'/>")
               .append("<path d='M0 100 Q36 82 72 98 T128 94 V128 H0 Z' fill='").append(c[2]).append("' opacity='.8'/>");
            for (int i = 0; i < 14; i++)
                svg.append("<circle cx='").append(random.nextInt(128)).append("' cy='").append(98 + random.nextInt(26))
                   .append("' r='").append(2 + random.nextInt(3)).append("' fill='#FFFFFF' opacity='.85'/>");
        } else {
            // 山峰 + 跑道弧线
            svg.append("<path d='M0 96 L34 52 L58 82 L84 44 L128 96 V128 H0 Z' fill='").append(c[2]).append("' opacity='.75'/>")
               .append("<path d='M0 112 Q64 92 128 110' stroke='#FFFFFF' stroke-width='4' fill='none' opacity='.8'/>")
               .append("<path d='M0 122 Q64 104 128 120' stroke='").append(c[2]).append("' stroke-width='3' fill='none' opacity='.9'/>");
        }
        svg.append("</svg>");
        return "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svg.toString().getBytes(StandardCharsets.UTF_8));
    }

    private boolean slotMatches(List<String> slots, int hour) {
        for (String s : slots) {
            boolean hit = switch (s) {
                case "MORNING" -> hour >= 5 && hour < 9;
                case "FORENOON" -> hour >= 9 && hour < 12;
                case "AFTERNOON" -> hour >= 14 && hour < 18;
                default -> hour >= 18 && hour < 22;
            };
            if (hit) return true;
        }
        return false;
    }

    private String levelName(String level) {
        return switch (level) { case "BEGINNER" -> "新手"; case "ADVANCED" -> "进阶"; case "LONG" -> "长距离"; default -> "普通"; };
    }

    private long count(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? 0 : v;
    }
    private static java.sql.Timestamp Timestamp(Instant instant) { return java.sql.Timestamp.from(instant); }
    private static Instant instant(java.sql.Timestamp ts) { return ts == null ? null : ts.toInstant(); }
    private static BigDecimal km(BigDecimal v) { return v == null ? BigDecimal.ZERO : v.setScale(1, RoundingMode.HALF_UP); }
    private static BigDecimal bd(int v) { return BigDecimal.valueOf(v); }
    private <T> T pick(T[] arr) { return arr[random.nextInt(arr.length)]; }
    private String randomCode(int len) {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) sb.append(chars.charAt(random.nextInt(chars.length())));
        return sb.toString();
    }
    public List<String> cities() { return new ArrayList<>(CITIES.keySet()); }
}
