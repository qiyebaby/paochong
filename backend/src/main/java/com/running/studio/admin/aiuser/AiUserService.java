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
                      String level, BigDecimal totalKm, BigDecimal recent30Km, long clubCount, long activityCount,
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
            default -> " ORDER BY c.last_active_at DESC NULLS LAST, u.created_at DESC";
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
                rs.getString("runner_code"), rs.getString("avatar"), rs.getString("city"), rs.getString("level"),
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

    @Transactional
    public int batch(int count, String cityMode, String city, Map<String, Integer> levelWeights,
                     String slotMode, boolean autoEnable, int historyCount) {
        if (count < 1 || count > 200) throw new ApiException(400, "生成数量需在 1-200 之间");
        List<String> levels = weightedLevels(levelWeights);
        List<String> cities = new ArrayList<>(CITIES.keySet());
        int created = 0;
        for (int i = 0; i < count; i++) {
            String level = levels.get(random.nextInt(levels.size()));
            String userCity = "FIXED".equals(cityMode) && CITIES.containsKey(city) ? city : cities.get(random.nextInt(cities.size()));
            List<String> slots = switch (slotMode == null ? "RANDOM" : slotMode) {
                case "MORNING" -> List.of("MORNING"); case "EVENING" -> List.of("EVENING");
                case "DAYTIME" -> List.of("FORENOON", "AFTERNOON");
                default -> List.of(List.of("MORNING", "FORENOON", "AFTERNOON", "EVENING").get(random.nextInt(4)));
            };
            Config cfg = defaultConfig(userCity, level, slots, autoEnable);
            long id = createOne(null, cfg);
            if (historyCount > 0 && cfg.autoActivity()) backfillCount(id, cfg, historyCount);
            maybeJoinClubs(id, cfg);
            created++;
        }
        ensureClubs();
        return created;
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
        jdbc.update("INSERT INTO user_profile(user_id,avatar,age,signature,max_heart_rate,resting_heart_rate) VALUES(?,?,?,?,?,?)",
                id, avatar(nick, cfg.genderPref()), age, cfg.signature() == null || cfg.signature().isBlank() ? pick(SIGNATURES) : cfg.signature(),
                220 - age, 55 + random.nextInt(15));
        club.ensureRunnerCode(id);
        if (count("SELECT COUNT(*) FROM running_data_sharing WHERE user_id=?", id) == 0)
            jdbc.update("INSERT INTO running_data_sharing(user_id,share_activity,share_detail,share_heart_rate,share_running_dynamics,share_gps,share_history) VALUES(?,TRUE,TRUE,TRUE,TRUE,FALSE,TRUE)", id);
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
            if (cfg.autoClub() && random.nextInt(100) < 25) joins += joinClubs(id, 1);
            if (ran && cfg.autoCheckin()) { log(id, "CHECKIN", "完成今日打卡"); checkins++; }
            if (ran && cfg.autoPost() && random.nextInt(100) < 50) { log(id, "POST", "发布跑步动态"); posts++; }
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
                if (!slotMatches(cfg.timeSlots(), hour)) continue;
                // 每周天数折算到当日概率，再分散到时段内的小时
                double daily = cfg.weeklyDays() / 7.0 * cfg.probability() / 100.0;
                if (random.nextDouble() > daily / 3.0) continue;
                if (cfg.autoActivity() && todayCount(id) < cfg.dailyMax()) {
                    generateActivity(id, cfg, LocalDate.now(ZONE));
                    if (cfg.autoCheckin()) log(id, "CHECKIN", "完成今日打卡");
                    if (cfg.autoPost() && random.nextBoolean()) log(id, "POST", "发布跑步动态");
                }
                if (cfg.autoClub() && random.nextInt(100) < 10) joinClubs(id, 1);
                touch(id);
            }
        } catch (Exception ignored) { /* 定时模拟失败不影响主服务，下轮重试 */ }
    }

    // ---------- 运动生成 ----------
    /** 按每周天数把指定条数历史记录分布到过去日期（最近一条在 1-2 天前）。 */
    private void backfillCount(long id, Config cfg, int count) {
        if (count < 0 || count > 200) throw new ApiException(400, "历史记录条数需在 0-200 之间");
        LocalDate today = LocalDate.now(ZONE);
        double step = 7.0 / Math.max(1, cfg.weeklyDays());
        for (int i = 0; i < count; i++) {
            int daysAgo = 1 + (int) Math.round(i * step + (random.nextDouble() - 0.5));
            generateActivity(id, cfg, today.minusDays(Math.max(1, daysAgo)));
        }
        touch(id);
    }

    private void generateActivity(long userId, Config cfg, LocalDate date) {
        double distKm = cfg.distMinKm().doubleValue()
                + random.nextDouble() * Math.max(0.5, cfg.distMaxKm().doubleValue() - cfg.distMinKm().doubleValue());
        if (cfg.longPref() && random.nextInt(100) < 18) distKm *= 1.6 + random.nextDouble() * 0.7;
        distKm = Math.round(distKm * 100) / 100.0;
        int pace = cfg.paceMinS() + random.nextInt(Math.max(1, cfg.paceMaxS() - cfg.paceMinS()));
        int duration = (int) Math.round(distKm * pace);
        int hour = slotHour(cfg.timeSlots());
        LocalDateTime localStart = date.atTime(hour, random.nextInt(60), random.nextInt(60));
        Instant start = localStart.atZone(ZONE).toInstant();
        int avgHr = Math.min(185, Math.max(118, 205 - pace / 4 + random.nextInt(9) - 4));
        int maxHr = avgHr + 8 + random.nextInt(14);
        int cadence = 168 + random.nextInt(16);
        double ascent = Math.round(distKm * (2 + random.nextDouble() * 9) * 10) / 10.0;
        double calories = Math.round(distKm * (58 + random.nextInt(14)));
        double vo2 = Math.round((38 + (450 - pace) / 18.0 + random.nextDouble() * 2) * 10) / 10.0;
        long actId = IdWorker.getId();
        String name = (hour < 9 ? "晨跑" : hour >= 18 ? "夜跑" : "户外跑") + " · " + cfg.city();
        jdbc.update("""
                INSERT INTO running_activity(id,user_id,provider_code,external_activity_id,sport_type,activity_name,
                start_time,distance_m,duration_s,moving_duration_s,average_heart_rate,max_heart_rate,average_cadence,
                total_ascent,calories,vo2max,training_load_value,route_status,version,deleted,created_at,updated_at)
                VALUES(?,?,'FIT_FILE',?,'OUTDOOR_RUN',?,?,?,?,?,?,?,?,?,?,?,?,'AVAILABLE',0,FALSE,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)""",
                actId, userId, "ai-" + UUID.randomUUID(), name, Timestamp(start), distKm * 1000, duration, duration,
                avgHr, maxHr, cadence, ascent, calories, vo2, Math.round(distKm * (avgHr - 90) / 4.0));
        persistRoute(userId, actId, cfg.city(), start, distKm, duration, pace, avgHr, cadence);
        log(userId, "ACTIVITY", date + " " + name + " " + distKm + " km");
    }

    /** 生成城市附近环形轨迹 + 30 秒采样 + 公里分圈，写 GPX 原文件与轨迹/采样缓存。 */
    private void persistRoute(long userId, long actId, String city, Instant start, double distKm,
                              int duration, int pace, int avgHr, int cadence) {
        double[] center = CITIES.getOrDefault(city, CITIES.get("杭州"));
        double lat0 = center[0] + (random.nextDouble() - 0.5) * 0.06;
        double lng0 = center[1] + (random.nextDouble() - 0.5) * 0.06;
        double radiusM = Math.max(350, distKm * 1000 / (2 * Math.PI));
        double phase = random.nextDouble() * Math.PI * 2;
        int points = Math.max(40, (int) (distKm * 10));
        // 先生成单位偏移，再按 haversine 实测长度缩放，使轨迹总长与声明距离一致（误差 <1%）
        List<double[]> offsets = new ArrayList<>();
        for (int i = 0; i <= points; i++) {
            double t = phase + i * 2 * Math.PI / points;
            double wobble = 1 + 0.18 * Math.sin(t * 3 + phase) + (random.nextDouble() - 0.5) * 0.04;
            offsets.add(new double[]{radiusM * wobble * Math.sin(t), radiusM * wobble * Math.cos(t)});
        }
        List<FitRouteParser.Point> segment = toPoints(lat0, lng0, offsets, 1.0);
        double measured = polylineM(segment);
        if (measured > 0) segment = toPoints(lat0, lng0, offsets, distKm * 1000 / measured);
        List<FitRouteParser.Sample> samples = new ArrayList<>();
        int steps = Math.max(10, duration / 30);
        for (int i = 0; i <= steps; i++) {
            double frac = (double) i / steps;
            FitRouteParser.Point p = segment.get(Math.min(points, (int) Math.round(frac * points)));
            int hr = (int) Math.round(avgHr - 14 * Math.exp(-frac * 6) + (random.nextDouble() - 0.5) * 5);
            samples.add(new FitRouteParser.Sample(start.plusSeconds((long) (frac * duration)), frac * distKm * 1000,
                    pace * (1 + (random.nextDouble() - 0.5) * 0.08), hr, cadence + random.nextInt(5) - 2,
                    20 + 14 * Math.sin(frac * Math.PI * 4), p.latitude(), p.longitude(),
                    (int) Math.round(240 - pace / 3.0 + random.nextInt(21) - 10), 240.0 + random.nextInt(31)));
        }
        // 心率采样均值对齐记录平均心率，避免详情曲线与概要不一致
        double hrMean = samples.stream().mapToInt(FitRouteParser.Sample::heartRate).average().orElse(avgHr);
        int hrShift = (int) Math.round(avgHr - hrMean);
        if (hrShift != 0) samples = samples.stream().map(sm -> new FitRouteParser.Sample(sm.timestamp(), sm.distanceM(),
                sm.paceSeconds(), sm.heartRate() + hrShift, sm.cadence(), sm.altitudeM(), sm.latitude(),
                sm.longitude(), sm.powerW(), sm.stanceTimeMs())).toList();
        List<FitRouteParser.Lap> laps = new ArrayList<>();
        int wholeKm = (int) Math.floor(distKm);
        for (int k = 0; k < wholeKm; k++) {
            int lapPace = pace + random.nextInt(21) - 10;
            laps.add(new FitRouteParser.Lap(k + 1, start.plusSeconds((long) k * pace),
                    start.plusSeconds((long) k * pace + lapPace), 1000.0, (double) lapPace, 0,
                    avgHr + random.nextInt(7) - 3, avgHr + 10, cadence, 210.0, 6.0, 5.0));
        }
        Map<String, Double> summary = new LinkedHashMap<>();
        summary.put("distanceM", distKm * 1000); summary.put("durationS", (double) duration);
        summary.put("movingDurationS", (double) duration); summary.put("averageHeartRate", (double) avgHr);
        summary.put("averageCadence", (double) cadence);
        var route = new FitRouteParser.Route(List.of(segment), segment.size(), start,
                start.plusSeconds(duration), samples, laps, summary);
        routes.persistImported(userId, actId, gpx(samples).getBytes(StandardCharsets.UTF_8), "gpx", route);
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
    private int joinClubs(long userId, int want) {
        int joined = 0;
        var clubs = jdbc.queryForList("""
                SELECT c.id,c.club_name,c.join_type FROM running_club c
                WHERE c.deleted=FALSE AND c.status='ACTIVE'
                AND NOT EXISTS(SELECT 1 FROM running_club_member m WHERE m.club_id=c.id AND m.user_id=? AND m.status='ACTIVE')
                ORDER BY RANDOM() LIMIT ?""", userId, want);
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
                            clubId, userId, "喜欢跑步，想和大家一起坚持！");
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
                ORDER BY RANDOM() LIMIT ?""", Timestamp(Instant.now().minus(Duration.ofDays(30))), 3 - clubs);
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
                    "SELECT user_id FROM ai_user_config WHERE running=TRUE AND auto_club=TRUE AND user_id<>? ORDER BY RANDOM() LIMIT 6", owner))
                if (random.nextInt(100) < 50) joinClubs(((Number) u.get("user_id")).longValue(), 1);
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
                rs.getString("runner_code"), rs.getString("avatar"), rs.getString("city"), rs.getString("level"),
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

    private void insertConfig(long id, Config cfg) {
        jdbc.update("""
                INSERT INTO ai_user_config(user_id,city,level,gender_pref,age_range,dist_min_km,dist_max_km,pace_min_s,
                pace_max_s,weekly_days,long_pref,time_slots,running,auto_activity,auto_club,auto_checkin,auto_post,
                probability,daily_max) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                id, cfg.city(), cfg.level(), cfg.genderPref(), cfg.ageRange(), cfg.distMinKm(), cfg.distMaxKm(),
                cfg.paceMinS(), cfg.paceMaxS(), cfg.weeklyDays(), cfg.longPref(), String.join(",", cfg.timeSlots()),
                cfg.running(), cfg.autoActivity(), cfg.autoClub(), cfg.autoCheckin(), cfg.autoPost(),
                cfg.probability(), cfg.dailyMax());
    }

    public Config defaultConfig(String city, String level, List<String> slots, boolean running) {
        String gender = random.nextInt(100) < 45 ? "FEMALE" : random.nextInt(100) < 82 ? "MALE" : "HIDDEN";
        String age = pick(new String[]{"18-20", "20-30", "20-30", "20-30", "30-40", "30-40", "40-50"});
        boolean autoClub = random.nextInt(100) < 75; // 不是所有人都想加入跑团
        return switch (level) {
            case "BEGINNER" -> new Config(city, level, gender, age, bd(2), bd(5), 420, 510, 3, false, slots, running, true, autoClub, true, false, 65, 1, null);
            case "ADVANCED" -> new Config(city, level, gender, age, bd(8), bd(16), 285, 345, 5, true, slots, running, true, autoClub, true, true, 80, 1, null);
            case "LONG" -> new Config(city, level, gender, age, bd(12), bd(24), 330, 420, 4, true, slots, running, true, autoClub, true, false, 75, 1, null);
            default -> new Config(city, "NORMAL", gender, age, bd(3), bd(10), 360, 450, 4, false, slots, running, true, autoClub, true, false, 70, 1, null);
        };
    }

    /** 概率加入跑团：约 45% 的 AI 用户会加入（其中少数加 2 个），其余保持独跑。 */
    private void maybeJoinClubs(long id, Config cfg) {
        if (!cfg.autoClub()) return;
        int roll = random.nextInt(100);
        if (roll < 35) joinClubs(id, 1);
        else if (roll < 45) joinClubs(id, 2);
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

    private int slotHour(List<String> slots) {
        String slot = slots.get(random.nextInt(slots.size()));
        return switch (slot) {
            case "MORNING" -> 5 + random.nextInt(3);
            case "FORENOON" -> 9 + random.nextInt(3);
            case "AFTERNOON" -> 15 + random.nextInt(3);
            default -> 18 + random.nextInt(4);
        };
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
