package com.running.studio.club;

import com.running.studio.common.ApiException;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 跑团中心 Batch 004：成员关系与权限管理。
 * 申请/邀请/审核/退出/移除/副团长全部后端校验角色：
 * OWNER 可管全部，ADMIN 可审核、邀请、移除普通成员，MEMBER 仅查看与退出。
 * 所有变更写操作日志并同步 member_count；站内通知由待处理邀请/申请/审核结果派生。
 */
@Service
public class ClubMemberService {
    public record ApplyInput(@Size(max = 500, message = "申请说明不能超过500字") String message) {}
    public record InviteInput(@Pattern(regexp = "(?i)PC-[0-9A-F]{8}", message = "请输入正确的跑友编码，如 PC-8F29A6D1") String runnerCode) {}
    public record RoleInput(@Pattern(regexp = "ADMIN|MEMBER", message = "成员角色不支持") String role) {}
    public record DissolveInput(@Size(max = 100, message = "跑团名称不合法") String confirmName) {}
    public record JoinResult(String status, String message) {}
    public record Member(String userId, String nickname, String avatar, String runnerCode, String role,
                         BigDecimal last30DistanceM, BigDecimal monthDistanceM, BigDecimal totalDistanceM,
                         Instant joinedAt, boolean self, boolean homepageVisible) {}
    public record Visibility(String memberList, String feed, String leaderboard, String compare) {}
    public record Application(String id, String userId, String nickname, String avatar, String runnerCode,
                              BigDecimal last30DistanceM, BigDecimal totalDistanceM, String message,
                              String status, Instant createdAt) {}
    public record Invitation(String id, String clubId, String clubName, String clubLogo, String inviterNickname,
                             String status, Instant expiresAt, Instant createdAt) {}
    public record OperationLog(String id, String operatorNickname, String operationType, String targetNickname,
                               String detail, Instant createdAt) {}
    public record Notification(String type, String title, String detail, String clubId, String refId, Instant createdAt, boolean unread, String link) {}
    public record NotificationCenter(long pendingCount, long unreadCount, List<Invitation> invitations, List<Notification> items) {}

    private final JdbcTemplate jdbc;
    public ClubMemberService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private void requireUser(Long user) {
        var rows = jdbc.queryForList("SELECT role,enabled FROM sys_user WHERE id=?", user);
        if (rows.isEmpty() || !com.running.studio.common.DbValues.bool(rows.get(0).get("enabled")) || !"USER".equals(rows.get(0).get("role")))
            throw new ApiException(403, "当前账号不能使用跑团中心");
    }

    private record ClubRow(long id, String name, String joinType, long ownerId) {}
    private ClubRow club(long clubId) {
        var rows = jdbc.query("SELECT id,club_name,join_type,owner_user_id FROM running_club WHERE id=? AND status='ACTIVE' AND deleted=FALSE",
                (r, i) -> new ClubRow(r.getLong(1), r.getString(2), r.getString(3), r.getLong(4)), clubId);
        if (rows.isEmpty()) throw new ApiException(404, "跑团不存在");
        return rows.get(0);
    }

    private String myRole(Long user, long clubId) {
        var rows = jdbc.queryForList("SELECT role FROM running_club_member WHERE club_id=? AND user_id=? AND status='ACTIVE'", clubId, user);
        return rows.isEmpty() ? null : String.valueOf(rows.get(0).get("role"));
    }

    private String requireMember(Long user, long clubId) {
        String role = myRole(user, clubId);
        if (role == null) throw new ApiException(403, "只有跑团成员可以查看");
        return role;
    }

    private String requireManager(Long user, long clubId) {
        String role = myRole(user, clubId);
        if (!"OWNER".equals(role) && !"ADMIN".equals(role))
            throw new ApiException(403, "只有团长或副团长可以管理成员");
        return role;
    }

    private void log(long clubId, Long operator, String type, Long target, String detail) {
        jdbc.update("INSERT INTO running_club_operation_log(club_id,operator_user_id,operation_type,target_user_id,operation_detail) VALUES(?,?,?,?,?)",
                clubId, operator, type, target, detail);
    }

    private void syncMemberCount(long clubId) {
        jdbc.update("UPDATE running_club SET member_count=(SELECT COUNT(*) FROM running_club_member WHERE club_id=? AND status='ACTIVE'),updated_at=CURRENT_TIMESTAMP WHERE id=?",
                clubId, clubId);
    }

    private void activateMember(long clubId, long userId) {
        int changed = jdbc.update("UPDATE running_club_member SET status='ACTIVE',role='MEMBER',joined_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP WHERE club_id=? AND user_id=?",
                clubId, userId);
        if (changed == 0)
            jdbc.update("INSERT INTO running_club_member(club_id,user_id,role,status) VALUES(?,?,'MEMBER','ACTIVE')", clubId, userId);
        syncMemberCount(clubId);
    }

    private void expireInvitations() {
        jdbc.update("UPDATE running_club_invitation SET status='EXPIRED',updated_at=CURRENT_TIMESTAMP WHERE status='PENDING' AND expires_at IS NOT NULL AND expires_at<CURRENT_TIMESTAMP");
    }

    private long count(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? 0 : v;
    }

    /** 申请加入：公开团直接入团，审核团生成待审核申请，邀请团拒绝申请。 */
    @Transactional
    public JoinResult apply(Long user, long clubId, ApplyInput input) {
        requireUser(user);
        ClubRow club = club(clubId);
        if (myRole(user, clubId) != null) throw new ApiException(409, "你已经是该跑团成员");
        expireInvitations();
        if (count("SELECT COUNT(*) FROM running_club_invitation WHERE club_id=? AND invitee_user_id=? AND status='PENDING'", clubId, user) > 0)
            throw new ApiException(409, "你已收到该跑团邀请，请在跑团通知中接受邀请");
        if ("INVITE".equals(club.joinType())) throw new ApiException(403, "该跑团仅通过邀请加入");
        if ("PUBLIC".equals(club.joinType())) {
            jdbc.update("UPDATE running_club_application SET status='CANCELLED',updated_at=CURRENT_TIMESTAMP WHERE club_id=? AND user_id=? AND status='PENDING'", clubId, user);
            activateMember(clubId, user);
            log(clubId, user, "MEMBER_JOINED", user, "公开加入跑团：" + club.name());
            return new JoinResult("JOINED", "已加入跑团");
        }
        if (count("SELECT COUNT(*) FROM running_club_application WHERE club_id=? AND user_id=? AND status='PENDING'", clubId, user) > 0)
            throw new ApiException(409, "申请已提交，正在等待审核，请勿重复申请");
        String message = input == null || input.message() == null ? null : input.message().trim();
        jdbc.update("INSERT INTO running_club_application(club_id,user_id,application_message) VALUES(?,?,?)",
                clubId, user, message == null || message.isEmpty() ? null : message);
        log(clubId, user, "APPLICATION_SUBMITTED", user, "提交入团申请");
        return new JoinResult("PENDING", "申请已提交，等待团长或副团长审核");
    }

    @Transactional
    public JoinResult cancelApplication(Long user, long clubId) {
        requireUser(user); club(clubId);
        int changed = jdbc.update("UPDATE running_club_application SET status='CANCELLED',updated_at=CURRENT_TIMESTAMP WHERE club_id=? AND user_id=? AND status='PENDING'", clubId, user);
        if (changed == 0) throw new ApiException(404, "没有待审核的申请");
        log(clubId, user, "APPLICATION_CANCELLED", user, "撤回入团申请");
        return new JoinResult("NONE", "申请已撤回");
    }

    /** 成员列表：仅成员可见，含近30天/本月/累计跑量（关闭基础共享的成员跑量不计）。 */
    public List<Member> members(Long user, long clubId, String keyword) {
        requireUser(user); club(clubId);
        ClubVisibility.require(jdbc, clubId, "memberList", requireMember(user, clubId));
        String term = keyword == null ? "" : keyword.trim();
        if (term.length() > 100) throw new ApiException(400, "搜索关键词不合法");
        String like = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        Timestamp last30 = Timestamp.from(Instant.now().minus(Duration.ofDays(30)));
        Timestamp month = Timestamp.from(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))
                .withDayOfMonth(1).atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant());
        // 跑量聚合先按 user_id 在子查询算完再 JOIN：avatar 是 LONGTEXT，不能进 GROUP BY/排序键（MySQL 1038）。
        return jdbc.query("""
                SELECT m.user_id,u.nickname,p.avatar,p.runner_code,m.role,m.joined_at,COALESCE(s.homepage_visible,TRUE) AS homepage_visible,
                  COALESCE(stats.last30,0) AS last30,
                  COALESCE(stats.month_d,0) AS month_d,
                  COALESCE(stats.total_d,0) AS total_d
                FROM running_club_member m
                JOIN sys_user u ON u.id=m.user_id
                LEFT JOIN user_profile p ON p.user_id=m.user_id
                LEFT JOIN running_data_sharing s ON s.user_id=m.user_id
                LEFT JOIN (
                  SELECT a.user_id,
                    COALESCE(SUM(CASE WHEN a.start_time>=? THEN a.distance_m ELSE 0 END),0) AS last30,
                    COALESCE(SUM(CASE WHEN a.start_time>=? THEN a.distance_m ELSE 0 END),0) AS month_d,
                    COALESCE(SUM(a.distance_m),0) AS total_d
                  FROM running_activity a
                  LEFT JOIN running_data_sharing s2 ON s2.user_id=a.user_id
                  WHERE a.deleted=FALSE
                    AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')
                    AND a.user_id IN (SELECT user_id FROM running_club_member WHERE club_id=? AND status='ACTIVE')
                    AND (a.user_id=? OR (COALESCE(s2.share_activity,TRUE)=TRUE
                      AND NOT EXISTS(SELECT 1 FROM running_activity_visibility vis WHERE vis.activity_id=a.id AND vis.hidden=TRUE)
                      AND (COALESCE(s2.share_history_days,30)=0 OR a.start_time>=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL -COALESCE(s2.share_history_days,30) DAY))))
                  GROUP BY a.user_id
                ) stats ON stats.user_id=m.user_id
                WHERE m.club_id=? AND m.status='ACTIVE'
                  AND (?='' OR u.nickname LIKE ? ESCAPE '\\\\' OR p.runner_code=?)
                ORDER BY CASE m.role WHEN 'OWNER' THEN 0 WHEN 'ADMIN' THEN 1 ELSE 2 END,total_d DESC,m.joined_at
                """, (r, i) -> new Member(String.valueOf(r.getLong("user_id")), r.getString("nickname"), r.getString("avatar"),
                        r.getString("runner_code"), r.getString("role"), r.getBigDecimal("last30"),
                        r.getBigDecimal("month_d"), r.getBigDecimal("total_d"),
                        r.getTimestamp("joined_at").toInstant(), r.getLong("user_id") == user,
                        r.getBoolean("homepage_visible")),
                last30, month, clubId, user, clubId, term, like, term);
    }

    public List<Application> applications(Long user, long clubId) {
        requireUser(user); club(clubId); requireManager(user, clubId);
        Timestamp last30 = Timestamp.from(Instant.now().minus(Duration.ofDays(30)));
        return jdbc.query("""
                SELECT ap.id,ap.user_id,u.nickname,p.avatar,p.runner_code,ap.application_message,ap.status,ap.created_at,
                  (SELECT COALESCE(SUM(a.distance_m),0) FROM running_activity a
                     LEFT JOIN running_data_sharing s ON s.user_id=a.user_id
                     WHERE a.user_id=ap.user_id AND a.deleted=FALSE AND COALESCE(s.share_activity,TRUE)=TRUE
                     AND NOT EXISTS(SELECT 1 FROM running_activity_visibility vis WHERE vis.activity_id=a.id AND vis.hidden=TRUE)
                     AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN') AND a.start_time>=?) AS last30,
                  (SELECT COALESCE(SUM(a.distance_m),0) FROM running_activity a
                     LEFT JOIN running_data_sharing s ON s.user_id=a.user_id
                     WHERE a.user_id=ap.user_id AND a.deleted=FALSE AND COALESCE(s.share_activity,TRUE)=TRUE
                     AND NOT EXISTS(SELECT 1 FROM running_activity_visibility vis WHERE vis.activity_id=a.id AND vis.hidden=TRUE)
                     AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')) AS total_d
                FROM running_club_application ap
                JOIN sys_user u ON u.id=ap.user_id
                LEFT JOIN user_profile p ON p.user_id=ap.user_id
                WHERE ap.club_id=? AND ap.status='PENDING'
                ORDER BY ap.created_at
                """, (r, i) -> new Application(String.valueOf(r.getLong("id")), String.valueOf(r.getLong("user_id")),
                        r.getString("nickname"), r.getString("avatar"), r.getString("runner_code"),
                        r.getBigDecimal("last30"), r.getBigDecimal("total_d"), r.getString("application_message"),
                        r.getString("status"), r.getTimestamp("created_at").toInstant()),
                last30, clubId);
    }

    @Transactional
    public JoinResult review(Long user, long clubId, long applicationId, boolean approve) {
        requireUser(user); ClubRow club = club(clubId); requireManager(user, clubId);
        var rows = jdbc.queryForList("SELECT user_id FROM running_club_application WHERE id=? AND club_id=? AND status='PENDING'", applicationId, clubId);
        if (rows.isEmpty()) throw new ApiException(404, "申请不存在或已处理");
        long applicant = ((Number) rows.get(0).get("user_id")).longValue();
        jdbc.update("UPDATE running_club_application SET status=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'",
                approve ? "APPROVED" : "REJECTED", user, applicationId);
        if (approve) {
            if (myRole(applicant, clubId) == null) activateMember(clubId, applicant);
            jdbc.update("UPDATE running_club_invitation SET status='CANCELLED',updated_at=CURRENT_TIMESTAMP WHERE club_id=? AND invitee_user_id=? AND status='PENDING'", clubId, applicant);
        }
        log(clubId, user, approve ? "APPLICATION_APPROVED" : "APPLICATION_REJECTED", applicant,
                (approve ? "同意入团申请：" : "拒绝入团申请：") + club.name());
        return new JoinResult(approve ? "APPROVED" : "REJECTED", approve ? "已同意，申请人已加入跑团" : "已拒绝该申请");
    }

    /** 通过跑友编码邀请；团长/副团长可邀请，邀请 7 天有效。 */
    @Transactional
    public JoinResult invite(Long user, long clubId, InviteInput input) {
        requireUser(user); ClubRow club = club(clubId); requireManager(user, clubId);
        String code = input.runnerCode().trim().toUpperCase(Locale.ROOT);
        var rows = jdbc.queryForList("""
                SELECT u.id,u.nickname FROM sys_user u JOIN user_profile p ON p.user_id=u.id
                WHERE p.runner_code=? AND u.role='USER' AND u.enabled=TRUE
                """, code);
        if (rows.isEmpty()) throw new ApiException(404, "未找到该跑友编码对应的用户");
        long invitee = ((Number) rows.get(0).get("id")).longValue();
        String nickname = String.valueOf(rows.get(0).get("nickname"));
        if (invitee == user) throw new ApiException(400, "不能邀请自己");
        if (myRole(invitee, clubId) != null) throw new ApiException(409, nickname + " 已经是跑团成员");
        expireInvitations();
        if (count("SELECT COUNT(*) FROM running_club_invitation WHERE club_id=? AND invitee_user_id=? AND status='PENDING'", clubId, invitee) > 0)
            throw new ApiException(409, "已邀请过 " + nickname + "，等待对方处理");
        jdbc.update("INSERT INTO running_club_invitation(club_id,inviter_user_id,invitee_user_id,expires_at) VALUES(?,?,?,?)",
                clubId, user, invitee, Timestamp.from(Instant.now().plus(Duration.ofDays(7))));
        log(clubId, user, "INVITATION_SENT", invitee, "邀请 " + nickname + "（" + code + "）加入 " + club.name());
        return new JoinResult("INVITED", "已邀请 " + nickname + "，对方可在跑团通知中接受");
    }

    public List<Invitation> myInvitations(Long user) {
        requireUser(user); expireInvitations();
        return jdbc.query("""
                SELECT iv.id,iv.club_id,c.club_name,c.club_logo,u.nickname AS inviter,iv.status,iv.expires_at,iv.created_at
                FROM running_club_invitation iv
                JOIN running_club c ON c.id=iv.club_id AND c.status='ACTIVE' AND c.deleted=FALSE
                JOIN sys_user u ON u.id=iv.inviter_user_id
                WHERE iv.invitee_user_id=? AND iv.status='PENDING'
                ORDER BY iv.created_at DESC
                """, (r, i) -> new Invitation(String.valueOf(r.getLong("id")), String.valueOf(r.getLong("club_id")),
                        r.getString("club_name"), r.getString("club_logo"), r.getString("inviter"), r.getString("status"),
                        r.getTimestamp("expires_at") == null ? null : r.getTimestamp("expires_at").toInstant(),
                        r.getTimestamp("created_at").toInstant()), user);
    }

    @Transactional
    public JoinResult respondInvitation(Long user, long invitationId, boolean accept) {
        requireUser(user); expireInvitations();
        var rows = jdbc.queryForList("SELECT club_id FROM running_club_invitation WHERE id=? AND invitee_user_id=? AND status='PENDING'", invitationId, user);
        if (rows.isEmpty()) throw new ApiException(404, "邀请不存在、已处理或已过期");
        long clubId = ((Number) rows.get(0).get("club_id")).longValue();
        ClubRow club = club(clubId);
        jdbc.update("UPDATE running_club_invitation SET status=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'",
                accept ? "ACCEPTED" : "REJECTED", invitationId);
        if (accept) {
            if (myRole(user, clubId) == null) activateMember(clubId, user);
            jdbc.update("UPDATE running_club_application SET status='CANCELLED',updated_at=CURRENT_TIMESTAMP WHERE club_id=? AND user_id=? AND status='PENDING'", clubId, user);
        }
        log(clubId, user, accept ? "INVITATION_ACCEPTED" : "INVITATION_REJECTED", user,
                (accept ? "接受邀请加入：" : "拒绝邀请：") + club.name());
        return new JoinResult(accept ? "JOINED" : "REJECTED", accept ? "已加入 " + club.name() : "已拒绝邀请");
    }

    @Transactional
    public JoinResult leave(Long user, long clubId) {
        requireUser(user); ClubRow club = club(clubId);
        String role = requireMember(user, clubId);
        if ("OWNER".equals(role)) throw new ApiException(409, "团长不能直接退出，请先转让团长或解散跑团");
        jdbc.update("UPDATE running_club_member SET status='LEFT',updated_at=CURRENT_TIMESTAMP WHERE club_id=? AND user_id=? AND status='ACTIVE'", clubId, user);
        syncMemberCount(clubId);
        log(clubId, user, "MEMBER_LEFT", user, "退出跑团：" + club.name());
        return new JoinResult("LEFT", "已退出跑团");
    }

    /** 移除成员：团长可移除副团长/成员，副团长只能移除普通成员，团长不可被移除。 */
    @Transactional
    public JoinResult remove(Long user, long clubId, long targetUserId) {
        requireUser(user); club(clubId);
        String role = requireManager(user, clubId);
        if (targetUserId == user) throw new ApiException(400, "不能移除自己，请使用退出跑团");
        String targetRole = myRole(targetUserId, clubId);
        if (targetRole == null) throw new ApiException(404, "该用户不是跑团成员");
        if ("OWNER".equals(targetRole)) throw new ApiException(403, "团长不能被移除");
        if ("ADMIN".equals(role) && !"MEMBER".equals(targetRole))
            throw new ApiException(403, "副团长只能移除普通成员");
        jdbc.update("UPDATE running_club_member SET status='REMOVED',updated_at=CURRENT_TIMESTAMP WHERE club_id=? AND user_id=? AND status='ACTIVE'", clubId, targetUserId);
        syncMemberCount(clubId);
        log(clubId, user, "MEMBER_REMOVED", targetUserId, "移除成员");
        return new JoinResult("REMOVED", "已移除该成员");
    }

    /** 设置/取消副团长：仅团长。 */
    @Transactional
    public JoinResult changeRole(Long user, long clubId, long targetUserId, RoleInput input) {
        requireUser(user); club(clubId);
        if (!"OWNER".equals(myRole(user, clubId))) throw new ApiException(403, "只有团长可以设置副团长");
        if (targetUserId == user) throw new ApiException(400, "不能修改自己的角色");
        String targetRole = myRole(targetUserId, clubId);
        if (targetRole == null) throw new ApiException(404, "该用户不是跑团成员");
        if ("OWNER".equals(targetRole)) throw new ApiException(403, "不能修改团长角色");
        jdbc.update("UPDATE running_club_member SET role=?,updated_at=CURRENT_TIMESTAMP WHERE club_id=? AND user_id=? AND status='ACTIVE'",
                input.role(), clubId, targetUserId);
        log(clubId, user, "ROLE_CHANGED", targetUserId, "ADMIN".equals(input.role()) ? "设为副团长" : "取消副团长，改为普通成员");
        return new JoinResult(input.role(), "ADMIN".equals(input.role()) ? "已设为副团长" : "已改为普通成员");
    }

    /**
     * 解散跑团：仅团长，须输入跑团名称确认。
     * 级联删除成员/申请/邀请/操作日志/已读状态与跑团本身；站内通知由这些表派生，随之消失。
     * 跑团动态是成员运动记录的派生视图，不删任何成员的运动记录。
     */
    @Transactional
    public JoinResult dissolve(Long user, long clubId, DissolveInput input) {
        requireUser(user); ClubRow club = club(clubId);
        if (club.ownerId() != user || !"OWNER".equals(myRole(user, clubId)))
            throw new ApiException(403, "只有团长可以解散跑团");
        requireConfirmName(input, club);
        dissolveCascade(clubId);
        return new JoinResult("DISSOLVED", "跑团「" + club.name() + "」已解散");
    }

    private void requireConfirmName(DissolveInput input, ClubRow club) {
        String confirm = input == null || input.confirmName() == null ? "" : input.confirmName().trim();
        if (!confirm.equals(club.name()))
            throw new ApiException(400, "请输入完整的跑团名称确认解散");
    }

    /** 级联清理：成员/申请/邀请/操作日志/已读状态与跑团本身；不删成员运动记录。 */
    private void dissolveCascade(long clubId) {
        jdbc.update("DELETE FROM running_club_read_state WHERE club_id=?", clubId);
        jdbc.update("DELETE FROM running_club_operation_log WHERE club_id=?", clubId);
        jdbc.update("DELETE FROM running_club_invitation WHERE club_id=?", clubId);
        jdbc.update("DELETE FROM running_club_application WHERE club_id=?", clubId);
        jdbc.update("DELETE FROM running_club_member WHERE club_id=?", clubId);
        jdbc.update("DELETE FROM running_club WHERE id=?", clubId);
    }

    /**
     * 管理端解散跑团：管理员身份（后端校验 sys_user 角色）+ 输入名称二次确认，
     * 复用团长解散的级联清理；跑团删除后操作日志以 club_id 为空留痕（详情含名称/编码/成员数）。
     */
    @Transactional
    public JoinResult dissolveAsAdmin(Long adminId, long clubId, DissolveInput input) {
        var admins = jdbc.queryForList("SELECT role,enabled FROM sys_user WHERE id=?", adminId);
        if (admins.isEmpty() || !com.running.studio.common.DbValues.bool(admins.get(0).get("enabled"))
                || !"ADMIN".equals(admins.get(0).get("role")))
            throw new ApiException(403, "只有管理员可以解散跑团");
        ClubRow club = club(clubId);
        requireConfirmName(input, club);
        var codes = jdbc.queryForList("SELECT club_code FROM running_club WHERE id=?", clubId);
        String code = codes.isEmpty() ? "" : String.valueOf(codes.get(0).get("club_code"));
        long memberCount = count("SELECT COUNT(*) FROM running_club_member WHERE club_id=? AND status='ACTIVE'", clubId);
        dissolveCascade(clubId);
        jdbc.update("INSERT INTO running_club_operation_log(club_id,operator_user_id,operation_type,operation_detail) VALUES(NULL,?,'ADMIN_CLUB_DISSOLVED',?)",
                adminId, "管理员解散跑团：「" + club.name() + "」（" + code + "，成员 " + memberCount + " 人）");
        return new JoinResult("DISSOLVED", "跑团「" + club.name() + "」已解散");
    }

    public List<OperationLog> logs(Long user, long clubId) {
        requireUser(user); club(clubId); requireManager(user, clubId);
        return jdbc.query("""
                SELECT l.id,op.nickname AS operator,l.operation_type,tg.nickname AS target,l.operation_detail,l.created_at
                FROM running_club_operation_log l
                JOIN sys_user op ON op.id=l.operator_user_id
                LEFT JOIN sys_user tg ON tg.id=l.target_user_id
                WHERE l.club_id=? ORDER BY l.created_at DESC,l.id DESC LIMIT 100
                """, (r, i) -> new OperationLog(String.valueOf(r.getLong("id")), r.getString("operator"),
                        r.getString("operation_type"), r.getString("target"), r.getString("operation_detail"),
                        r.getTimestamp("created_at").toInstant()), clubId);
    }

    /** 站内通知：跑团邀请/待审核申请/申请结果/被移出 + 跑友申请/申请结果（结果类近30天）；未读按已读时间计算。 */
    public NotificationCenter notifications(Long user) {
        requireUser(user);
        List<Invitation> invitations = myInvitations(user);
        List<Notification> items = new java.util.ArrayList<>();
        for (Invitation invitation : invitations)
            items.add(new Notification("INVITATION", invitation.inviterNickname() + " 邀请你加入「" + invitation.clubName() + "」",
                    "邀请 7 天内有效，可在下方接受或拒绝", invitation.clubId(), invitation.id(), invitation.createdAt(), false, "/profile?tab=notifications"));
        items.addAll(jdbc.query("""
                SELECT ap.id,ap.club_id,c.club_name,u.nickname,ap.created_at
                FROM running_club_application ap
                JOIN running_club c ON c.id=ap.club_id AND c.status='ACTIVE' AND c.deleted=FALSE
                JOIN sys_user u ON u.id=ap.user_id
                JOIN running_club_member mine ON mine.club_id=ap.club_id AND mine.user_id=? AND mine.status='ACTIVE'
                  AND mine.role IN ('OWNER','ADMIN')
                WHERE ap.status='PENDING' ORDER BY ap.created_at DESC
                """, (r, i) -> new Notification("APPLICATION", r.getString("nickname") + " 申请加入「" + r.getString("club_name") + "」",
                        "点击进入跑团设置审核", String.valueOf(r.getLong("club_id")),
                        String.valueOf(r.getLong("id")), r.getTimestamp("created_at").toInstant(), false, "/club/" + r.getLong("club_id") + "?tab=settings"), user));
        items.addAll(jdbc.query("""
                SELECT ap.id,ap.club_id,c.club_name,ap.status,ap.reviewed_at
                FROM running_club_application ap
                JOIN running_club c ON c.id=ap.club_id
                WHERE ap.user_id=? AND ap.status IN ('APPROVED','REJECTED') AND ap.reviewed_at>=?
                ORDER BY ap.reviewed_at DESC LIMIT 20
                """, (r, i) -> new Notification("APPLICATION_RESULT",
                        "你加入「" + r.getString("club_name") + "」的申请" + ("APPROVED".equals(r.getString("status")) ? "已通过" : "未通过"),
                        "APPROVED".equals(r.getString("status")) ? "点击进入跑团详情" : "可以稍后再申请或联系团长",
                        String.valueOf(r.getLong("club_id")), String.valueOf(r.getLong("id")),
                        r.getTimestamp("reviewed_at").toInstant(), false, "/club/" + r.getLong("club_id")),
                user, Timestamp.from(Instant.now().minus(Duration.ofDays(30)))));
        items.addAll(jdbc.query("""
                SELECT l.id,l.club_id,c.club_name,l.created_at
                FROM running_club_operation_log l
                JOIN running_club c ON c.id=l.club_id
                WHERE l.target_user_id=? AND l.operation_type='MEMBER_REMOVED' AND l.created_at>=?
                ORDER BY l.created_at DESC LIMIT 20
                """, (r, i) -> new Notification("MEMBER_REMOVED",
                        "你已被移出跑团「" + r.getString("club_name") + "」",
                        "如需重新加入，可在跑团广场申请或联系团长",
                        String.valueOf(r.getLong("club_id")), String.valueOf(r.getLong("id")),
                        r.getTimestamp("created_at").toInstant(), false, "/club/plaza"),
                user, Timestamp.from(Instant.now().minus(Duration.ofDays(30)))));
        items.addAll(jdbc.query("""
                SELECT f.id,u.nickname,f.created_at
                FROM running_runner_friend f
                JOIN sys_user u ON u.id=f.requester_id
                WHERE f.addressee_id=? AND f.status='PENDING' ORDER BY f.created_at DESC
                """, (r, i) -> new Notification("FRIEND_REQUEST", r.getString("nickname") + " 申请加你为跑友",
                        "点击去添加跑友处理", null, String.valueOf(r.getLong("id")),
                        r.getTimestamp("created_at").toInstant(), false, "/profile?tab=add"), user));
        items.addAll(jdbc.query("""
                SELECT f.id,u.nickname,f.status,f.updated_at
                FROM running_runner_friend f
                JOIN sys_user u ON u.id=f.addressee_id
                WHERE f.requester_id=? AND f.status IN ('ACCEPTED','REJECTED') AND f.updated_at>=?
                ORDER BY f.updated_at DESC LIMIT 20
                """, (r, i) -> new Notification("FRIEND_RESULT",
                        r.getString("nickname") + ("ACCEPTED".equals(r.getString("status")) ? " 已同意你的跑友申请" : " 已拒绝你的跑友申请"),
                        "ACCEPTED".equals(r.getString("status")) ? "点击查看我的跑友" : "可以稍后再申请",
                        null, String.valueOf(r.getLong("id")),
                        r.getTimestamp("updated_at").toInstant(), false,
                        "ACCEPTED".equals(r.getString("status")) ? "/profile?tab=friends" : "/profile?tab=add"),
                user, Timestamp.from(Instant.now().minus(Duration.ofDays(30)))));
        Instant lastRead = lastNotificationReadAt(user);
        items.replaceAll(n -> new Notification(n.type(), n.title(), n.detail(), n.clubId(), n.refId(), n.createdAt(),
                lastRead == null || n.createdAt().isAfter(lastRead), n.link()));
        items.sort((a, b) -> b.createdAt().compareTo(a.createdAt()));
        long pending = items.stream()
                .filter(n -> "INVITATION".equals(n.type()) || "APPLICATION".equals(n.type()) || "FRIEND_REQUEST".equals(n.type()))
                .count();
        long unread = items.stream().filter(Notification::unread).count();
        return new NotificationCenter(pending, unread, invitations, items);
    }

    private Instant lastNotificationReadAt(Long user) {
        var rows = jdbc.query("SELECT last_read_at FROM running_notification_read_state WHERE user_id=?",
                (r, i) -> r.getTimestamp(1).toInstant(), user);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 打开通知列表即标已读：只更新已读时间，待处理事项仍保留在列表里。 */
    public JoinResult markNotificationsRead(Long user) {
        requireUser(user);
        jdbc.update("""
                INSERT INTO running_notification_read_state(user_id,last_read_at) VALUES(?,CURRENT_TIMESTAMP(3))
                ON DUPLICATE KEY UPDATE last_read_at=CURRENT_TIMESTAMP(3)
                """, user);
        return new JoinResult("READ", "通知已读");
    }

    /** 跑团信息可见范围：成员可读（前端据此隐藏受限 TAB），团长/副团长可改。 */
    public Visibility visibility(Long user, long clubId) {
        requireUser(user); club(clubId); requireMember(user, clubId);
        var s = ClubVisibility.settings(jdbc, clubId);
        return new Visibility(s.memberList(), s.feed(), s.leaderboard(), s.compare());
    }

    @Transactional
    public Visibility updateVisibility(Long user, long clubId, Visibility input) {
        requireUser(user); club(clubId); requireManager(user, clubId);
        if (input == null) throw new ApiException(400, "请选择可见范围");
        var s = ClubVisibility.update(jdbc, clubId,
                new ClubVisibility.Settings(input.memberList(), input.feed(), input.leaderboard(), input.compare()));
        log(clubId, user, "VISIBILITY_UPDATED", null,
                "成员列表:" + s.memberList() + " 动态:" + s.feed() + " 排行榜:" + s.leaderboard() + " 对比:" + s.compare());
        return new Visibility(s.memberList(), s.feed(), s.leaderboard(), s.compare());
    }
}
