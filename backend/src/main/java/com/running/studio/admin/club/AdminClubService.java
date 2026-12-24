package com.running.studio.admin.club;

import com.running.studio.common.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理端跑团管理：全站跑团列表/详情/成员查看，置顶与热度运营设置。
 * 置顶/热度影响跑团广场推荐排序（置顶优先，其次热度，再活跃度）；变更写跑团操作日志。
 * 解散走 ClubMemberService.dissolveAsAdmin 复用级联清理。
 */
@Service
public class AdminClubService {
    public record Row(String id, String clubCode, String name, String logo, String description, String region,
                      String clubType, String joinType, String announcement,
                      String ownerId, String ownerNickname, String ownerUsername,
                      long memberCount, String status, boolean pinned, int heatValue,
                      Instant createdAt, Instant updatedAt) {}
    public record Page(List<Row> records, long total, int page, int pageSize) {}
    public record MemberRow(String userId, String username, String nickname, String avatar, String runnerCode,
                            String role, String status, boolean ai, Instant joinedAt) {}
    public record Detail(Row club, List<MemberRow> members) {}

    private static final Set<String> SORTS = Set.of("RECOMMEND", "CREATED", "MEMBERS", "HEAT");
    private final JdbcTemplate jdbc;

    public AdminClubService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private String rowSelect() {
        return """
                SELECT c.id,c.club_code,c.club_name,c.club_logo,c.description,c.region,c.club_type,c.join_type,
                  c.announcement,c.owner_user_id,owner.nickname AS owner_nickname,owner.username AS owner_username,
                  (SELECT COUNT(*) FROM running_club_member m WHERE m.club_id=c.id AND m.status='ACTIVE') AS member_count,
                  c.status,COALESCE(c.pinned,FALSE) AS pinned,COALESCE(c.heat_value,0) AS heat_value,
                  c.created_at,c.updated_at
                FROM running_club c
                JOIN sys_user owner ON owner.id=c.owner_user_id
                """;
    }

    private Row mapRow(java.sql.ResultSet row) throws java.sql.SQLException {
        Timestamp created = row.getTimestamp("created_at");
        Timestamp updated = row.getTimestamp("updated_at");
        return new Row(String.valueOf(row.getLong("id")), row.getString("club_code"), row.getString("club_name"),
                row.getString("club_logo"), row.getString("description"), row.getString("region"),
                row.getString("club_type"), row.getString("join_type"), row.getString("announcement"),
                String.valueOf(row.getLong("owner_user_id")), row.getString("owner_nickname"),
                row.getString("owner_username"), row.getLong("member_count"), row.getString("status"),
                row.getBoolean("pinned"), row.getInt("heat_value"),
                created == null ? null : created.toInstant(), updated == null ? null : updated.toInstant());
    }

    /** 全站跑团列表：搜索名称/编码/地区/团长昵称或账号，可按状态、置顶筛选，分页。 */
    public Page list(String keyword, String status, Boolean pinned, String sort, int page, int pageSize) {
        String order = switch (sort == null || sort.isBlank() ? "RECOMMEND" : sort.trim().toUpperCase(Locale.ROOT)) {
            case "RECOMMEND" -> "pinned DESC,c.pinned_at DESC,heat_value DESC,member_count DESC,c.id DESC";
            case "CREATED" -> "c.created_at DESC,c.id DESC";
            case "MEMBERS" -> "member_count DESC,c.id DESC";
            case "HEAT" -> "heat_value DESC,pinned DESC,c.id DESC";
            default -> throw new ApiException(400, "排序方式不支持");
        };
        if (!SORTS.contains(sort == null || sort.isBlank() ? "RECOMMEND" : sort.trim().toUpperCase(Locale.ROOT)))
            throw new ApiException(400, "排序方式不支持");
        int safePage = Math.min(100000, Math.max(1, page));
        int safeSize = Math.min(50, Math.max(1, pageSize));
        StringBuilder where = new StringBuilder(" WHERE c.deleted=FALSE ");
        List<Object> args = new ArrayList<>();
        String term = keyword == null ? "" : keyword.trim();
        if (!term.isEmpty()) {
            if (term.length() > 100 || term.chars().anyMatch(Character::isISOControl))
                throw new ApiException(400, "搜索关键词不合法");
            String like = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            where.append(" AND (c.club_name LIKE ? ESCAPE '\\\\' OR c.region LIKE ? ESCAPE '\\\\'"
                    + " OR owner.nickname LIKE ? ESCAPE '\\\\' OR owner.username LIKE ? ESCAPE '\\\\'"
                    + " OR UPPER(c.club_code)=?) ");
            args.add(like); args.add(like); args.add(like); args.add(like);
            args.add(term.toUpperCase(Locale.ROOT));
        }
        String statusTerm = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!statusTerm.isEmpty()) {
            if (!Set.of("ACTIVE", "DISSOLVED").contains(statusTerm))
                throw new ApiException(400, "跑团状态筛选不支持");
            where.append(" AND c.status=? ");
            args.add(statusTerm);
        }
        if (pinned != null) {
            where.append(" AND COALESCE(c.pinned,FALSE)=? ");
            args.add(pinned);
        }
        // 总数只数符合筛选的跑团，不要包完整行查询（含 club_logo LONGTEXT 与成员数子查询）再数。
        long total = count("SELECT COUNT(*) FROM running_club c JOIN sys_user owner ON owner.id=c.owner_user_id"
                + where, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(safeSize);
        pageArgs.add((long) (safePage - 1) * safeSize);
        List<Row> records = jdbc.query(rowSelect() + where + " ORDER BY " + order + " LIMIT ? OFFSET ?",
                (row, index) -> mapRow(row), pageArgs.toArray());
        return new Page(records, total, safePage, safeSize);
    }

    public Row detail(long clubId) {
        var rows = jdbc.query(rowSelect() + " WHERE c.id=? AND c.deleted=FALSE",
                (row, index) -> mapRow(row), clubId);
        if (rows.isEmpty()) throw new ApiException(404, "跑团不存在");
        return rows.get(0);
    }

    /** 成员列表（含已退出/被移除的历史成员，状态字段区分），团长、副团长在前。 */
    public List<MemberRow> members(long clubId) {
        detail(clubId);
        return jdbc.query("""
                SELECT m.user_id,u.username,u.nickname,p.avatar,p.runner_code,m.role,m.status,
                  COALESCE(u.is_ai,FALSE) AS is_ai,m.joined_at
                FROM running_club_member m
                JOIN sys_user u ON u.id=m.user_id
                LEFT JOIN user_profile p ON p.user_id=u.id
                WHERE m.club_id=?
                ORDER BY CASE m.status WHEN 'ACTIVE' THEN 0 ELSE 1 END,
                  CASE m.role WHEN 'OWNER' THEN 0 WHEN 'ADMIN' THEN 1 ELSE 2 END,
                  m.joined_at,m.user_id
                """, (row, index) -> new MemberRow(String.valueOf(row.getLong("user_id")),
                row.getString("username"), row.getString("nickname"), row.getString("avatar"),
                row.getString("runner_code"), row.getString("role"), row.getString("status"),
                row.getBoolean("is_ai"),
                row.getTimestamp("joined_at") == null ? null : row.getTimestamp("joined_at").toInstant()), clubId);
    }

    public Detail detailWithMembers(long clubId) {
        return new Detail(detail(clubId), members(clubId));
    }

    private void log(long clubId, Long adminId, String type, String detail) {
        jdbc.update("INSERT INTO running_club_operation_log(club_id,operator_user_id,operation_type,operation_detail) VALUES(?,?,?,?)",
                clubId, adminId, type, detail);
    }

    /** 置顶/取消置顶：置顶记录时间，多个置顶按置顶时间倒序。 */
    @Transactional
    public Row setPinned(Long adminId, long clubId, boolean pinned) {
        Row club = detail(clubId);
        jdbc.update("UPDATE running_club SET pinned=?,pinned_at=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                pinned, pinned ? Timestamp.from(Instant.now()) : null, clubId);
        log(clubId, adminId, pinned ? "ADMIN_CLUB_PINNED" : "ADMIN_CLUB_UNPINNED",
                (pinned ? "管理员置顶跑团：" : "管理员取消置顶跑团：") + club.name());
        return detail(clubId);
    }

    /** 热度值 0–100000，广场推荐排序在置顶之后按热度倒序。 */
    @Transactional
    public Row setHeat(Long adminId, long clubId, int heatValue) {
        if (heatValue < 0 || heatValue > 100000)
            throw new ApiException(400, "热度值需在 0–100000 之间");
        Row club = detail(clubId);
        jdbc.update("UPDATE running_club SET heat_value=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                heatValue, clubId);
        log(clubId, adminId, "ADMIN_CLUB_HEAT",
                "管理员设置跑团热度：" + club.name() + "（" + club.heatValue() + " → " + heatValue + "）");
        return detail(clubId);
    }
}
