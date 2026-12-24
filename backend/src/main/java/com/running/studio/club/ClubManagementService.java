package com.running.studio.club;

import com.running.studio.common.ApiException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 跑团中心 Batch 003：创建资格、创建/修改跑团、跑团广场、我的跑团、详情基础统计。
 * 创建门槛读 sys_setting（club.create.*），缺失时用规范默认值，后台改配置即生效；
 * 统计只算未删除跑步类记录且成员未关闭基础共享，自然周/月按 Asia/Shanghai。
 */
@Service
public class ClubManagementService {
    public record ClubInput(
            @NotBlank(message = "请输入跑团名称") @Size(max = 100, message = "跑团名称不能超过100字") String name,
            @Size(max = 200000, message = "跑团 Logo 过大") String logo,
            @Size(max = 500, message = "跑团简介不能超过500字") String description,
            @Size(max = 100, message = "所在地区不能超过100字") String region,
            @Pattern(regexp = "GENERAL|COMPETITIVE|BEGINNER|TRAIL|CITY", message = "跑团类型不支持") String clubType,
            @Pattern(regexp = "PUBLIC|APPROVAL|INVITE", message = "加入方式不支持") String joinType,
            @Size(max = 1000, message = "跑团公告不能超过1000字") String announcement) {}
    public record Eligibility(boolean eligible, BigDecimal recentDistanceM, BigDecimal requiredDistanceM,
                              int windowDays, long ownedClubCount, int maxOwnedClubs, String reason,
                              boolean hasCreatePermission, boolean autoGrantEnabled,
                              BigDecimal monthlySyncedDistanceM, BigDecimal autoGrantRequiredDistanceM) {}
    public record ClubCard(String id, String clubCode, String name, String logo, String description, String region,
                           String clubType, String joinType, String announcement, String ownerNickname, String ownerAvatar,
                           long memberCount, BigDecimal weekDistanceM, BigDecimal monthDistanceM, BigDecimal last30DistanceM,
                           BigDecimal totalDistanceM, BigDecimal monthAverageDistanceM, long monthActiveMembers, long last30ActiveMembers,
                           long unreadCount, BigDecimal weekGoalDistanceM,
                           String myRole, String joinStatus, Instant joinedAt, Instant createdAt, boolean pinned, int heatValue) {}
    public record ClubPage(List<ClubCard> records, long total, int page, int pageSize) {}
    public record MyClubs(List<ClubCard> created, List<ClubCard> joined) {}
    public record PlazaStats(long clubCount, long memberCount) {}

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Set<String> SORTS = Set.of("ALL", "HOT", "NEW", "ACTIVE", "MONTH_DISTANCE", "RECOMMEND", "MEMBERS");
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    public ClubManagementService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private record UserFlags(boolean ai, boolean permissionsCustom) {}

    private UserFlags requireUser(Long user) {
        var rows = jdbc.queryForList(
                "SELECT role,enabled,COALESCE(is_ai,FALSE) AS is_ai,COALESCE(permissions_custom,FALSE) AS permissions_custom FROM sys_user WHERE id=?", user);
        if (rows.isEmpty() || !com.running.studio.common.DbValues.bool(rows.get(0).get("enabled")) || !"USER".equals(rows.get(0).get("role")))
            throw new ApiException(403, "当前账号不能使用跑团中心");
        return new UserFlags(com.running.studio.common.DbValues.bool(rows.get(0).get("is_ai")),
                com.running.studio.common.DbValues.bool(rows.get(0).get("permissions_custom")));
    }

    /** 创建跑团独立权限 club:create：按用户独立权限或角色默认权限判定，默认不授予普通用户。 */
    private boolean hasCreatePermission(Long user, boolean permissionsCustom) {
        long granted = permissionsCustom
                ? count("SELECT COUNT(*) FROM sys_user_permission WHERE user_id=? AND permission_code='club:create'", user)
                : count("SELECT COUNT(*) FROM sys_role_permission WHERE role_code='USER' AND permission_code='club:create'");
        return granted > 0;
    }

    private String setting(String key) {
        var values = jdbc.query("SELECT setting_value FROM sys_setting WHERE setting_key=?",
                (row, index) -> row.getString(1), key);
        return values.isEmpty() ? null : values.get(0);
    }

    private BigDecimal decimalSetting(String key, String fallback) {
        try {
            String value = setting(key);
            BigDecimal parsed = new BigDecimal(value == null ? fallback : value.trim());
            return parsed.signum() < 0 ? new BigDecimal(fallback) : parsed;
        } catch (Exception ignored) { return new BigDecimal(fallback); }
    }

    private int intSetting(String key, int fallback, int min, int max) {
        try {
            String value = setting(key);
            int parsed = Integer.parseInt(value == null ? "" : value.trim());
            return parsed < min || parsed > max ? fallback : parsed;
        } catch (Exception ignored) { return fallback; }
    }

    /** 手表同步来源；手动导入（FIT/TCX/GPX，MANUAL/FIT_FILE/LOCAL_IMPORT）不计入创建资格。 */
    private static final String WATCH_PROVIDERS = "('COROS','GARMIN','HUAWEI','XIAOMI')";

    private BigDecimal syncedDistance(Long user, Timestamp from) {
        BigDecimal value = jdbc.queryForObject("""
                SELECT COALESCE(SUM(distance_m),0) FROM running_activity
                WHERE user_id=? AND deleted=FALSE AND sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')
                  AND provider_code IN %s AND start_time>=?
                """.formatted(WATCH_PROVIDERS), BigDecimal.class, user, from);
        return value == null ? BigDecimal.ZERO : value;
    }

    /**
     * 创建资格：须有独立权限 club:create（管理员按角色/用户分配，默认不授予），
     * 或开启月跑量自动授予（club.create.auto-grant.*，默认关）且本月手表同步跑量达标；
     * 近 N 天跑量门槛只算手表同步、排除手动导入；AI 用户不受权限与跑量限制。
     */
    public Eligibility eligibility(Long user) {
        UserFlags flags = requireUser(user);
        int days = intSetting("club.create.window-days", 30, 1, 365);
        BigDecimal requiredKm = decimalSetting("club.create.min-distance-km", "100");
        int maxOwned = intSetting("club.create.max-owned", 1, 0, 100);
        boolean autoGrantEnabled = "true".equalsIgnoreCase(String.valueOf(setting("club.create.auto-grant.enabled")).trim());
        BigDecimal autoGrantKm = decimalSetting("club.create.auto-grant.min-monthly-km", "100");
        BigDecimal recent = syncedDistance(user, Timestamp.from(Instant.now().minus(Duration.ofDays(days))));
        BigDecimal monthly = syncedDistance(user, monthStart());
        BigDecimal requiredM = requiredKm.multiply(BigDecimal.valueOf(1000));
        BigDecimal autoGrantM = autoGrantKm.multiply(BigDecimal.valueOf(1000));
        boolean permission = flags.ai() || hasCreatePermission(user, flags.permissionsCustom())
                || (autoGrantEnabled && monthly.compareTo(autoGrantM) >= 0);
        long owned = count("SELECT COUNT(*) FROM running_club WHERE owner_user_id=? AND status='ACTIVE' AND deleted=FALSE", user);
        String reason = null;
        if (owned >= maxOwned) reason = "每个用户最多创建 " + maxOwned + " 个跑团，你已创建 " + owned + " 个";
        else if (!permission)
            reason = "暂无创建跑团权限，请联系管理员开通"
                    + (autoGrantEnabled
                            ? "；或本月手表同步跑量达到 " + autoGrantKm.stripTrailingZeros().toPlainString() + " km 后自动获得（当前 "
                                    + monthly.divide(BigDecimal.valueOf(1000), 1, RoundingMode.HALF_UP).toPlainString() + " km）"
                            : "");
        else if (!flags.ai() && recent.compareTo(requiredM) < 0)
            reason = "近 " + days + " 天手表同步跑量需达到 " + requiredKm.stripTrailingZeros().toPlainString()
                    + " km（手动导入不计入），当前 " + recent.divide(BigDecimal.valueOf(1000), 1, RoundingMode.HALF_UP).toPlainString() + " km";
        return new Eligibility(reason == null, recent, requiredM, days, owned, maxOwned, reason,
                permission, autoGrantEnabled, monthly, autoGrantM);
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private String clean(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private ClubInput normalized(ClubInput input) {
        String logo = clean(input.logo());
        if (logo != null && !logo.startsWith("data:image/") && !logo.startsWith("https://") && !logo.startsWith("http://"))
            throw new ApiException(400, "跑团 Logo 只支持图片上传或 http/https 链接");
        return new ClubInput(input.name().trim(), logo, clean(input.description()), clean(input.region()),
                input.clubType() == null ? "GENERAL" : input.clubType(),
                input.joinType() == null ? "APPROVAL" : input.joinType(), clean(input.announcement()));
    }

    private String newClubCode() {
        byte[] bytes = new byte[4];
        random.nextBytes(bytes);
        return "CLUB-" + HexFormat.of().withUpperCase().formatHex(bytes);
    }

    /** 创建跑团：资格校验、唯一编码、团长成员行、操作日志同一事务。 */
    @Transactional
    public ClubCard create(Long user, ClubInput raw) {
        Eligibility eligibility = eligibility(user);
        if (!eligibility.eligible()) throw new ApiException(403, eligibility.reason());
        ClubInput input = normalized(raw);
        for (int attempt = 0; attempt < 20; attempt++) {
            try {
                var keys = new GeneratedKeyHolder();
                String code = newClubCode();
                jdbc.update(connection -> {
                    var statement = connection.prepareStatement("""
                            INSERT INTO running_club(club_code,club_name,club_logo,description,region,club_type,join_type,announcement,owner_user_id,member_count)
                            VALUES(?,?,?,?,?,?,?,?,?,1)
                            """, new String[] {"id"});
                    statement.setString(1, code);
                    statement.setString(2, input.name());
                    statement.setString(3, input.logo());
                    statement.setString(4, input.description());
                    statement.setString(5, input.region());
                    statement.setString(6, input.clubType());
                    statement.setString(7, input.joinType());
                    statement.setString(8, input.announcement());
                    statement.setLong(9, user);
                    return statement;
                }, keys);
                long clubId = keys.getKey().longValue();
                jdbc.update("INSERT INTO running_club_member(club_id,user_id,role,status) VALUES(?,?,'OWNER','ACTIVE')", clubId, user);
                jdbc.update("INSERT INTO running_club_operation_log(club_id,operator_user_id,operation_type,operation_detail) VALUES(?,?,'CLUB_CREATED',?)",
                        clubId, user, "创建跑团：" + input.name());
                return detail(user, clubId);
            } catch (DuplicateKeyException collision) {
                // 跑团编码撞唯一索引，换一个重试。
            }
        }
        throw new ApiException(503, "跑团编码生成失败，请稍后重试");
    }

    /** 修改跑团资料：团长或副团长（后端校验成员角色）。 */
    @Transactional
    public ClubCard update(Long user, long clubId, ClubInput raw) {
        requireUser(user);
        var clubsFound = jdbc.queryForList(
                "SELECT id FROM running_club WHERE id=? AND status='ACTIVE' AND deleted=FALSE", clubId);
        if (clubsFound.isEmpty()) throw new ApiException(404, "跑团不存在");
        var roles = jdbc.queryForList(
                "SELECT role FROM running_club_member WHERE club_id=? AND user_id=? AND status='ACTIVE'", clubId, user);
        if (roles.isEmpty() || !java.util.Set.of("OWNER", "ADMIN").contains(String.valueOf(roles.get(0).get("role"))))
            throw new ApiException(403, "只有团长或副团长可以修改跑团资料");
        ClubInput input = normalized(raw);
        jdbc.update("""
                UPDATE running_club SET club_name=?,club_logo=?,description=?,region=?,club_type=?,join_type=?,announcement=?,updated_at=CURRENT_TIMESTAMP
                WHERE id=?
                """, input.name(), input.logo(), input.description(), input.region(), input.clubType(),
                input.joinType(), input.announcement(), clubId);
        jdbc.update("INSERT INTO running_club_operation_log(club_id,operator_user_id,operation_type,operation_detail) VALUES(?,?,'CLUB_UPDATED',?)",
                clubId, user, "修改跑团资料：" + input.name());
        return detail(user, clubId);
    }

    private Timestamp weekStart() {
        LocalDate monday = LocalDate.now(ZONE).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return Timestamp.from(monday.atStartOfDay(ZONE).toInstant());
    }

    private Timestamp monthStart() {
        return Timestamp.from(LocalDate.now(ZONE).withDayOfMonth(1).atStartOfDay(ZONE).toInstant());
    }

    /**
     * 卡片查询：成员数实时数 ACTIVE 成员；跑量汇总成员未关闭基础共享的跑步记录。
     * 聚合先在子查询里按 club_id 算完再 JOIN：club_logo/avatar 是 LONGTEXT（base64 可达上百 KB），
     * 绝不能进 GROUP BY/排序键，否则 MySQL 排序行过大报 1038 Out of sort memory（H2 时代不爆）。
     * 参数顺序固定：user(application), user(invite), user(role), week, month, last30, month, last30。
     * 未读数在 mine/detail 独立回填。
     */
    private String cardSelect() { return cardSelect(""); }

    /**
     * statsClubFilter 限定聚合范围（如详情只算该团、我的跑团只算我的团），
     * 否则派生表先聚合全平台所有跑团再被外层筛选。过滤参数紧跟 stats 五个时间参数之后。
     * 广场按统计指标排序时需要全部候选团的统计，保持不限定。
     */
    private String cardSelect(String statsClubFilter) {
        return """
                SELECT c.id,c.club_code,c.club_name,c.club_logo,c.description,c.region,c.club_type,c.join_type,c.announcement,COALESCE(c.pinned,FALSE) AS pinned,COALESCE(c.heat_value,0) AS heat_value,c.pinned_at,
                  owner.nickname AS owner_nickname,owner_profile.avatar AS owner_avatar,c.created_at,
                  COALESCE(stats.member_count,0) AS member_count,
                  COALESCE(stats.week_distance,0) AS week_distance,
                  COALESCE(stats.month_distance,0) AS month_distance,
                  COALESCE(stats.last30_distance,0) AS last30_distance,
                  COALESCE(stats.total_distance,0) AS total_distance,
                  COALESCE(stats.month_active,0) AS month_active,
                  COALESCE(stats.last30_active,0) AS last30_active,
                  0 AS unread_count,
                  mine.role AS my_role,mine.joined_at,
                  CASE WHEN mine.user_id IS NOT NULL THEN 'JOINED'
                       WHEN EXISTS(SELECT 1 FROM running_club_application ap WHERE ap.club_id=c.id AND ap.user_id=? AND ap.status='PENDING') THEN 'PENDING'
                       WHEN EXISTS(SELECT 1 FROM running_club_invitation iv WHERE iv.club_id=c.id AND iv.invitee_user_id=? AND iv.status='PENDING') THEN 'INVITED'
                       ELSE 'NONE' END AS join_status
                FROM running_club c
                JOIN sys_user owner ON owner.id=c.owner_user_id
                LEFT JOIN user_profile owner_profile ON owner_profile.user_id=owner.id
                LEFT JOIN running_club_member mine ON mine.club_id=c.id AND mine.user_id=? AND mine.status='ACTIVE'
                LEFT JOIN (
                  SELECT member.club_id,
                    COUNT(DISTINCT member.user_id) AS member_count,
                    COALESCE(SUM(CASE WHEN a.start_time>=? THEN a.distance_m ELSE 0 END),0) AS week_distance,
                    COALESCE(SUM(CASE WHEN a.start_time>=? THEN a.distance_m ELSE 0 END),0) AS month_distance,
                    COALESCE(SUM(CASE WHEN a.start_time>=? THEN a.distance_m ELSE 0 END),0) AS last30_distance,
                    COALESCE(SUM(a.distance_m),0) AS total_distance,
                    COUNT(DISTINCT CASE WHEN a.start_time>=? THEN a.user_id END) AS month_active,
                    COUNT(DISTINCT CASE WHEN a.start_time>=? THEN a.user_id END) AS last30_active
                  FROM running_club_member member
                  LEFT JOIN running_data_sharing sharing ON sharing.user_id=member.user_id
                  LEFT JOIN running_activity a ON a.user_id=member.user_id AND a.deleted=FALSE
                    AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')
                    AND COALESCE(sharing.share_activity,TRUE)=TRUE
                    AND NOT EXISTS(SELECT 1 FROM running_activity_visibility vis WHERE vis.activity_id=a.id AND vis.hidden=TRUE)
                    AND (COALESCE(sharing.share_history_days,30)=0 OR a.start_time>=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL -COALESCE(sharing.share_history_days,30) DAY))
                  WHERE member.status='ACTIVE' %s
                  GROUP BY member.club_id
                ) stats ON stats.club_id=c.id
                """.formatted(statsClubFilter);
    }

    private ClubCard mapCard(ResultSet row) throws SQLException {
        return mapCard(row, decimalSetting("club.weekly-goal-per-member-km", "5"));
    }

    private ClubCard mapCard(ResultSet row, BigDecimal weeklyGoalKm) throws SQLException {
        long members = row.getLong("member_count");
        BigDecimal month = row.getBigDecimal("month_distance");
        BigDecimal average = members == 0 ? BigDecimal.ZERO
                : month.divide(BigDecimal.valueOf(members), 3, RoundingMode.HALF_UP);
        Timestamp joined = row.getTimestamp("joined_at");
        Timestamp created = row.getTimestamp("created_at");
        return new ClubCard(String.valueOf(row.getLong("id")), row.getString("club_code"), row.getString("club_name"),
                row.getString("club_logo"), row.getString("description"), row.getString("region"),
                row.getString("club_type"), row.getString("join_type"), row.getString("announcement"),
                row.getString("owner_nickname"), row.getString("owner_avatar"), members, row.getBigDecimal("week_distance"), month,
                row.getBigDecimal("last30_distance"),
                row.getBigDecimal("total_distance"), average, row.getLong("month_active"), row.getLong("last30_active"),
                row.getLong("unread_count"),
                weeklyGoalKm.multiply(BigDecimal.valueOf(1000L * Math.max(1, members))),
                row.getString("my_role"), row.getString("join_status"),
                joined == null ? null : joined.toInstant(), created == null ? null : created.toInstant(),
                row.getBoolean("pinned"), row.getInt("heat_value"));
    }

    private List<Object> cardArgs(Long user) {
        List<Object> args = new ArrayList<>();
        Timestamp last30 = Timestamp.from(Instant.now().minus(Duration.ofDays(30)));
        args.add(user); args.add(user); args.add(user);
        args.add(weekStart()); args.add(monthStart());
        args.add(last30); args.add(monthStart()); args.add(last30);
        return args;
    }

    /** 跑团广场：搜索名称/简介/地区/编码，筛选全部/热门/最新/活跃/地区/规模，分页。 */
    public ClubPage browse(Long user, String keyword, String sort, String region, String size, int page, int pageSize) {
        return browse(user, keyword, sort, region, size, null, null, page, pageSize);
    }

    public ClubPage browse(Long user, String keyword, String sort, String region, String size,
                           String clubType, String joinType, int page, int pageSize) {
        requireUser(user);
        String order = switch (sort == null ? "ALL" : sort.toUpperCase(Locale.ROOT)) {
            case "HOT" -> "member_count DESC,month_distance DESC,c.id DESC";
            case "NEW" -> "c.created_at DESC,c.id DESC";
            case "ACTIVE" -> "month_active DESC,month_distance DESC,c.id DESC";
            case "MONTH_DISTANCE" -> "month_distance DESC,member_count DESC,c.id DESC";
            case "RECOMMEND" -> "pinned DESC,pinned_at DESC,heat_value DESC,month_active DESC,last30_distance DESC,member_count DESC,c.id DESC";
            case "MEMBERS" -> "member_count DESC,last30_distance DESC,c.id DESC";
            case "ALL" -> "c.id DESC";
            default -> throw new ApiException(400, "筛选方式不支持");
        };
        int safePage = Math.min(100000, Math.max(1, page));
        int safeSize = Math.min(50, Math.max(1, pageSize));
        StringBuilder where = new StringBuilder(" WHERE c.status='ACTIVE' AND c.deleted=FALSE ");
        List<Object> filterArgs = new ArrayList<>();
        String term = keyword == null ? "" : keyword.trim();
        if (!term.isEmpty()) {
            if (term.length() > 100 || term.chars().anyMatch(Character::isISOControl))
                throw new ApiException(400, "搜索关键词不合法");
            String like = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            where.append(" AND (c.club_name LIKE ? ESCAPE '\\\\' OR c.description LIKE ? ESCAPE '\\\\' OR c.region LIKE ? ESCAPE '\\\\' OR c.club_code=?) ");
            filterArgs.add(like); filterArgs.add(like); filterArgs.add(like); filterArgs.add(term.toUpperCase(Locale.ROOT));
        }
        String regionTerm = region == null ? "" : region.trim();
        if (!regionTerm.isEmpty()) { where.append(" AND c.region=? "); filterArgs.add(regionTerm); }
        String typeTerm = clubType == null ? "" : clubType.trim().toUpperCase(Locale.ROOT);
        if (!typeTerm.isEmpty()) {
            if (!Set.of("GENERAL", "COMPETITIVE", "BEGINNER", "TRAIL", "CITY").contains(typeTerm))
                throw new ApiException(400, "跑团类型筛选不支持");
            where.append(" AND c.club_type=? "); filterArgs.add(typeTerm);
        }
        String joinTerm = joinType == null ? "" : joinType.trim().toUpperCase(Locale.ROOT);
        if (!joinTerm.isEmpty()) {
            if (!Set.of("PUBLIC", "APPROVAL", "INVITE").contains(joinTerm))
                throw new ApiException(400, "加入方式筛选不支持");
            where.append(" AND c.join_type=? "); filterArgs.add(joinTerm);
        }
        String sizeFilter = size == null ? "" : size.trim().toUpperCase(Locale.ROOT);
        // 规模筛选按 ACTIVE 成员数，用相关子查询写进 WHERE，count 与列表共用同一条件；
        // 不能再用 HAVING 包完整聚合子查询数总数（大字段进排序行报 1038）。
        String memberCount = "(SELECT COUNT(*) FROM running_club_member mc WHERE mc.club_id=c.id AND mc.status='ACTIVE')";
        String sizeCondition = switch (sizeFilter) {
            case "" -> "";
            case "SMALL" -> " AND " + memberCount + " BETWEEN 1 AND 10 ";
            case "MEDIUM" -> " AND " + memberCount + " BETWEEN 11 AND 50 ";
            case "LARGE" -> " AND " + memberCount + ">50 ";
            case "UNDER10" -> " AND " + memberCount + "<10 ";
            case "FROM10TO50" -> " AND " + memberCount + " BETWEEN 10 AND 50 ";
            case "FROM50TO100" -> " AND " + memberCount + " BETWEEN 51 AND 100 ";
            case "OVER100" -> " AND " + memberCount + ">100 ";
            default -> throw new ApiException(400, "成员规模筛选不支持");
        };
        // 总数只数符合筛选的跑团，不跑卡片聚合、不 JOIN 活动。
        long total = count("SELECT COUNT(*) FROM running_club c JOIN sys_user owner ON owner.id=c.owner_user_id"
                + where + sizeCondition, filterArgs.toArray());
        List<Object> pageArgs = cardArgs(user);
        pageArgs.addAll(filterArgs);
        pageArgs.add(safeSize);
        pageArgs.add((long) (safePage - 1) * safeSize);
        BigDecimal weeklyGoalKm = decimalSetting("club.weekly-goal-per-member-km", "5");
        List<ClubCard> records = jdbc.query(cardSelect() + where + sizeCondition
                        + " ORDER BY " + order + " LIMIT ? OFFSET ?",
                (row, index) -> mapCard(row, weeklyGoalKm), pageArgs.toArray());
        return new ClubPage(records, total, safePage, safeSize);
    }

    /** 未读动态数：上次阅读（或加入）之后其他成员授权共享的记录数，独立查询避免聚合相关子查询。 */
    private List<ClubCard> withUnread(Long user, List<ClubCard> cards) {
        return cards.stream().map(card -> {
            if (card.myRole() == null) return card;
            long unread = count("""
                    SELECT COUNT(*) FROM running_activity ua
                    JOIN running_club_member um ON um.club_id=? AND um.user_id=ua.user_id AND um.status='ACTIVE'
                    LEFT JOIN running_data_sharing ush ON ush.user_id=ua.user_id
                    LEFT JOIN running_club_read_state rs ON rs.club_id=? AND rs.user_id=?
                    JOIN running_club_member mine ON mine.club_id=? AND mine.user_id=? AND mine.status='ACTIVE'
                    WHERE ua.user_id<>? AND ua.deleted=FALSE
                      AND ua.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')
                      AND COALESCE(ush.share_activity,TRUE)=TRUE
                      AND NOT EXISTS(SELECT 1 FROM running_activity_visibility uvis WHERE uvis.activity_id=ua.id AND uvis.hidden=TRUE)
                      AND (COALESCE(ush.share_history_days,30)=0 OR ua.start_time>=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL -COALESCE(ush.share_history_days,30) DAY))
                      AND ua.start_time>COALESCE(rs.last_read_at,mine.joined_at)
                    """, Long.parseLong(card.id()), Long.parseLong(card.id()), user,
                    Long.parseLong(card.id()), user, user);
            return new ClubCard(card.id(), card.clubCode(), card.name(), card.logo(), card.description(), card.region(),
                    card.clubType(), card.joinType(), card.announcement(), card.ownerNickname(), card.ownerAvatar(),
                    card.memberCount(), card.weekDistanceM(), card.monthDistanceM(), card.last30DistanceM(),
                    card.totalDistanceM(), card.monthAverageDistanceM(), card.monthActiveMembers(),
                    card.last30ActiveMembers(), unread, card.weekGoalDistanceM(), card.myRole(), card.joinStatus(),
                    card.joinedAt(), card.createdAt(), card.pinned(), card.heatValue());
        }).toList();
    }

    /** 我的跑团：我创建的与我加入的（不含自己创建的）分开返回。 */
    public MyClubs mine(Long user) {
        requireUser(user);
        String sql = cardSelect(" AND member.club_id IN (SELECT club_id FROM running_club_member"
                        + " WHERE user_id=? AND status='ACTIVE')")
                + " WHERE c.status='ACTIVE' AND c.deleted=FALSE AND mine.user_id IS NOT NULL "
                + " ORDER BY mine.joined_at DESC,c.id DESC";
        List<Object> args = cardArgs(user);
        args.add(user);
        BigDecimal weeklyGoalKm = decimalSetting("club.weekly-goal-per-member-km", "5");
        List<ClubCard> all = withUnread(user, jdbc.query(sql, (row, index) -> mapCard(row, weeklyGoalKm), args.toArray()));
        return new MyClubs(
                all.stream().filter(club -> "OWNER".equals(club.myRole())).toList(),
                all.stream().filter(club -> !"OWNER".equals(club.myRole())).toList());
    }

    /** 跑团详情基础信息与统计；广场可见的跑团均可查看，成员数据在后续批次按共享权限开放。 */
    public ClubCard detail(Long user, long clubId) {
        requireUser(user);
        String sql = cardSelect(" AND member.club_id=?")
                + " WHERE c.id=? AND c.status='ACTIVE' AND c.deleted=FALSE ";
        List<Object> args = cardArgs(user);
        args.add(clubId);
        args.add(clubId);
        var rows = jdbc.query(sql, (row, index) -> mapCard(row), args.toArray());
        if (rows.isEmpty()) throw new ApiException(404, "跑团不存在");
        return withUnread(user, rows).get(0);
    }

    /** 标记跑团动态已读：未读数按上次阅读时间之后其他成员共享记录计算。 */
    @Transactional
    public void markRead(Long user, long clubId) {
        requireUser(user);
        var member = jdbc.queryForList(
                "SELECT user_id FROM running_club_member WHERE club_id=? AND user_id=? AND status='ACTIVE'", clubId, user);
        if (member.isEmpty()) throw new ApiException(403, "只有跑团成员可以标记动态已读");
        jdbc.update("INSERT INTO running_club_read_state(club_id,user_id,last_read_at) VALUES(?,?,CURRENT_TIMESTAMP) ON DUPLICATE KEY UPDATE last_read_at=CURRENT_TIMESTAMP",
                clubId, user);
    }

    /** 广场顶部平台统计：有效跑团数与加入跑团的成员人数（去重）。 */
    public PlazaStats plazaStats(Long user) {
        requireUser(user);
        long clubs = count("SELECT COUNT(*) FROM running_club WHERE status='ACTIVE' AND deleted=FALSE");
        long members = count("""
                SELECT COUNT(DISTINCT m.user_id) FROM running_club_member m
                JOIN running_club c ON c.id=m.club_id
                WHERE m.status='ACTIVE' AND c.status='ACTIVE' AND c.deleted=FALSE
                """);
        return new PlazaStats(clubs, members);
    }

    /** 广场地区筛选项：已有跑团的地区去重。 */
    public List<String> regions(Long user) {
        requireUser(user);
        return jdbc.queryForList("""
                SELECT DISTINCT region FROM running_club
                WHERE status='ACTIVE' AND deleted=FALSE AND region IS NOT NULL AND region<>''
                ORDER BY region LIMIT 100
                """, String.class);
    }
}
