package com.running.studio.club;

import com.running.studio.common.ApiException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 跑友关系（个人中心）：申请 / 接受 / 拒绝 / 删除，单向申请、双向好友。
 * 一行代表一对关系：requester 发起，status=PENDING/ACCEPTED/REJECTED；
 * 被拒绝后可重新申请（复用行改向），删除则整行清除。
 * 跑量展示遵循对方数据共享设置（share_activity 关闭时不展示），单次隐藏记录不计入。
 */
@Service
public class RunnerFriendService {
    public record Friend(String userId, String nickname, String avatar, String runnerCode,
                         String signature, String city, BigDecimal last30DistanceM, BigDecimal totalDistanceM,
                         long clubCount, String relation, String requestId, String since,
                         boolean homepageVisible) {}
    public record FriendPage(List<Friend> records, long total, int page, int pageSize) {}
    public record FriendResult(String status, String message) {}
    public record RecentActivity(String activityId, String name, String sportType, String startTime,
                                 BigDecimal distanceM, Integer durationS, Integer averageHeartRate,
                                 Integer averageCadence, String trainingLabel) {}
    public record Homepage(String userId, String nickname, String avatar, String runnerCode,
                           String signature, String city, boolean shared, boolean detailShared, String relation,
                           BigDecimal last30DistanceM, BigDecimal totalDistanceM, long runCount,
                           long clubCount, int historyDays, List<RecentActivity> recent,
                           long recentTotal, int page, int pageSize) {}

    private final JdbcTemplate jdbc;
    private final ClubService club;

    public RunnerFriendService(JdbcTemplate jdbc, ClubService club) { this.jdbc = jdbc; this.club = club; }

    private void requireUser(Long user) {
        var rows = jdbc.queryForList("SELECT role,enabled FROM sys_user WHERE id=?", user);
        if (rows.isEmpty() || !com.running.studio.common.DbValues.bool(rows.get(0).get("enabled")) || !"USER".equals(rows.get(0).get("role")))
            throw new ApiException(403, "当前账号不能使用跑友功能");
    }

    private void requireTarget(Long user, Long target) {
        if (target == null || target.equals(user)) throw new ApiException(400, "不能添加自己为跑友");
        var rows = jdbc.queryForList("SELECT role,enabled FROM sys_user WHERE id=?", target);
        if (rows.isEmpty() || !com.running.studio.common.DbValues.bool(rows.get(0).get("enabled")) || !"USER".equals(rows.get(0).get("role")))
            throw new ApiException(404, "跑友不存在");
    }

    /** 跑友卡片查询片段：? 依次为 当前用户、近30天起点，后接调用方条件。 */
    private String friendSelect() {
        return """
            SELECT u.id,u.nickname,p.avatar,p.runner_code,p.signature,
              (SELECT c.city FROM ai_user_config c WHERE c.user_id=u.id) AS city,
              (SELECT COALESCE(SUM(a.distance_m),0) FROM running_activity a
                 LEFT JOIN running_data_sharing s ON s.user_id=a.user_id
                 WHERE a.user_id=u.id AND a.deleted=FALSE
                   AND (a.user_id=? OR (COALESCE(s.share_activity,TRUE)=TRUE
                     AND NOT EXISTS(SELECT 1 FROM running_activity_visibility vis WHERE vis.activity_id=a.id AND vis.hidden=TRUE)
                     AND (COALESCE(s.share_history_days,30)=0 OR a.start_time>=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL -COALESCE(s.share_history_days,30) DAY))))
                   AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN') AND a.start_time>=?) AS last30,
              (SELECT COALESCE(SUM(a.distance_m),0) FROM running_activity a
                 LEFT JOIN running_data_sharing s ON s.user_id=a.user_id
                 WHERE a.user_id=u.id AND a.deleted=FALSE
                   AND (a.user_id=? OR (COALESCE(s.share_activity,TRUE)=TRUE
                     AND NOT EXISTS(SELECT 1 FROM running_activity_visibility vis WHERE vis.activity_id=a.id AND vis.hidden=TRUE)
                     AND (COALESCE(s.share_history_days,30)=0 OR a.start_time>=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL -COALESCE(s.share_history_days,30) DAY))))
                   AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN')) AS total,
              (SELECT COUNT(*) FROM running_club_member m WHERE m.user_id=u.id AND m.status='ACTIVE') AS clubs,
              f.id AS friend_id,f.requester_id,f.status AS friend_status,f.updated_at AS friend_since,
              COALESCE(sh.homepage_visible,TRUE) AS homepage_visible
            FROM sys_user u JOIN user_profile p ON p.user_id=u.id
            LEFT JOIN running_data_sharing sh ON sh.user_id=u.id
            LEFT JOIN running_runner_friend f
              ON (f.requester_id=? AND f.addressee_id=u.id) OR (f.requester_id=u.id AND f.addressee_id=?)
            WHERE u.role='USER' AND u.enabled=TRUE AND p.runner_code IS NOT NULL
            """;
    }

    private Friend map(Long user, java.sql.ResultSet row) throws java.sql.SQLException {
        long id = row.getLong("id");
        String status = row.getString("friend_status");
        String relation;
        if (id == user) relation = "SELF";
        else if ("ACCEPTED".equals(status)) relation = "FRIEND";
        else if ("PENDING".equals(status)) relation = row.getLong("requester_id") == user ? "PENDING_OUT" : "PENDING_IN";
        else relation = "NONE";
        Timestamp since = row.getTimestamp("friend_since");
        long friendId = row.getLong("friend_id");
        return new Friend(String.valueOf(id), row.getString("nickname"), row.getString("avatar"),
                row.getString("runner_code"), row.getString("signature"), row.getString("city"),
                row.getBigDecimal("last30"), row.getBigDecimal("total"), row.getLong("clubs"),
                relation, friendId == 0 ? null : String.valueOf(friendId),
                since == null ? null : since.toInstant().toString(), row.getBoolean("homepage_visible"));
    }

    private Object[] baseArgs(Long user) {
        return new Object[]{user, Timestamp.from(Instant.now().minus(Duration.ofDays(30))), user, user, user};
    }

    private Object[] concat(Object[] head, Object... tail) {
        Object[] all = new Object[head.length + tail.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(tail, 0, all, head.length, tail.length);
        return all;
    }

    /** 我的跑友列表（已接受），支持昵称/编码搜索与分页。 */
    public FriendPage list(Long user, String keyword, int page, int pageSize) {
        requireUser(user);
        int size = Math.min(Math.max(pageSize, 1), 50);
        int current = Math.max(page, 1);
        String term = keyword == null ? "" : keyword.trim();
        String filter = "";
        Object[] extra = new Object[0];
        if (!term.isEmpty()) {
            if (term.length() > 100 || term.chars().anyMatch(Character::isISOControl))
                throw new ApiException(400, "搜索关键词不合法");
            String like = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            filter = " AND (UPPER(p.runner_code)=? OR u.nickname LIKE ? ESCAPE '\\\\')";
            extra = new Object[]{term.toUpperCase(Locale.ROOT), like};
        }
        String condition = " AND f.status='ACCEPTED'" + filter;
        // 总数只数符合条件的跑友行，不要包完整卡片查询（含 avatar LONGTEXT 与跑量标量子查询）再数。
        Long total = jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys_user u JOIN user_profile p ON p.user_id=u.id
                LEFT JOIN running_runner_friend f
                  ON (f.requester_id=? AND f.addressee_id=u.id) OR (f.requester_id=u.id AND f.addressee_id=?)
                WHERE u.role='USER' AND u.enabled=TRUE AND p.runner_code IS NOT NULL
                """ + condition, Long.class, concat(new Object[]{user, user}, extra));
        var records = jdbc.query(friendSelect() + condition + " ORDER BY f.updated_at DESC,u.id LIMIT ? OFFSET ?",
                (row, index) -> map(user, row), concat(baseArgs(user), concat(extra, size, (current - 1) * size)));
        return new FriendPage(records, total == null ? 0 : total, current, size);
    }

    /** 添加跑友搜索：编码精确或昵称模糊，带关系状态（已是跑友/已发送/待处理）。 */
    public List<Friend> search(Long user, String keyword) {
        requireUser(user);
        String term = keyword == null ? "" : keyword.trim();
        if (term.isEmpty() || term.length() > 100 || term.chars().anyMatch(Character::isISOControl))
            throw new ApiException(400, "请输入跑友编码或昵称");
        String like = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        String upper = term.toUpperCase(Locale.ROOT);
        return jdbc.query(friendSelect()
                        + " AND (UPPER(p.runner_code)=? OR u.nickname LIKE ? ESCAPE '\\\\')"
                        + " ORDER BY CASE WHEN UPPER(p.runner_code)=? THEN 0 ELSE 1 END,u.id LIMIT 20",
                (row, index) -> map(user, row), concat(baseArgs(user), upper, like, upper));
    }

    /** 收到的待处理跑友申请。 */
    public List<Friend> incoming(Long user) {
        requireUser(user);
        return jdbc.query(friendSelect() + " AND f.status='PENDING' AND f.addressee_id=? ORDER BY f.created_at DESC",
                (row, index) -> map(user, row), concat(baseArgs(user), user));
    }

    public long incomingCount(Long user) {
        requireUser(user);
        Long value = jdbc.queryForObject(
                "SELECT COUNT(*) FROM running_runner_friend WHERE addressee_id=? AND status='PENDING'", Long.class, user);
        return value == null ? 0 : value;
    }

    @Transactional
    public FriendResult request(Long user, Long target) {
        requireUser(user);
        requireTarget(user, target);
        club.ensureRunnerCode(target);
        var rows = jdbc.queryForList(
                "SELECT id,requester_id,status FROM running_runner_friend WHERE (requester_id=? AND addressee_id=?) OR (requester_id=? AND addressee_id=?)",
                user, target, target, user);
        if (!rows.isEmpty()) {
            var row = rows.get(0);
            String status = String.valueOf(row.get("status"));
            long requester = ((Number) row.get("requester_id")).longValue();
            if ("ACCEPTED".equals(status)) throw new ApiException(409, "你们已经是跑友了");
            if ("PENDING".equals(status)) {
                if (requester == user) throw new ApiException(409, "申请已发送，等待对方确认");
                // 对方先申请了我：直接同意，省一次往返。
                jdbc.update("UPDATE running_runner_friend SET status='ACCEPTED',updated_at=CURRENT_TIMESTAMP WHERE id=?", row.get("id"));
                return new FriendResult("ACCEPTED", "对方也申请了你，已成为跑友");
            }
            // REJECTED：复用行重新申请（改向为本次发起方）。
            jdbc.update("UPDATE running_runner_friend SET requester_id=?,addressee_id=?,status='PENDING',created_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                    user, target, row.get("id"));
            return new FriendResult("PENDING", "跑友申请已发送");
        }
        try {
            jdbc.update("INSERT INTO running_runner_friend(requester_id,addressee_id,status) VALUES(?,?,'PENDING')", user, target);
        } catch (DuplicateKeyException race) {
            throw new ApiException(409, "申请已发送，等待对方确认");
        }
        return new FriendResult("PENDING", "跑友申请已发送");
    }

    @Transactional
    public FriendResult respond(Long user, Long requestId, boolean accept) {
        requireUser(user);
        int changed = jdbc.update(
                "UPDATE running_runner_friend SET status=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND addressee_id=? AND status='PENDING'",
                accept ? "ACCEPTED" : "REJECTED", requestId, user);
        if (changed == 0) throw new ApiException(404, "申请不存在或已处理");
        return new FriendResult(accept ? "ACCEPTED" : "REJECTED", accept ? "已成为跑友" : "已拒绝申请");
    }

    /** 撤回自己发出的待处理申请。 */
    @Transactional
    public FriendResult cancel(Long user, Long target) {
        requireUser(user);
        int changed = jdbc.update(
                "DELETE FROM running_runner_friend WHERE requester_id=? AND addressee_id=? AND status='PENDING'", user, target);
        if (changed == 0) throw new ApiException(404, "没有可撤回的申请");
        return new FriendResult("NONE", "申请已撤回");
    }

    /** 删除跑友关系（双向清除，之后可重新申请）。 */
    @Transactional
    public FriendResult remove(Long user, Long target) {
        requireUser(user);
        int changed = jdbc.update(
                "DELETE FROM running_runner_friend WHERE status='ACCEPTED' AND ((requester_id=? AND addressee_id=?) OR (requester_id=? AND addressee_id=?))",
                user, target, target, user);
        if (changed == 0) throw new ApiException(404, "你们还不是跑友");
        return new FriendResult("NONE", "已删除跑友");
    }

    /** 跑友主页：公开资料 + 共享范围内的跑量与运动记录（分页，历史范围过滤）。 */
    public Homepage homepage(Long user, Long target) { return homepage(user, target, 1, 10); }

    public Homepage homepage(Long user, Long target, int page, int pageSize) {
        requireUser(user);
        requireTargetExists(target);
        var cards = jdbc.query(friendSelect() + " AND u.id=?", (row, index) -> map(user, row),
                concat(baseArgs(user), target));
        if (cards.isEmpty()) throw new ApiException(404, "跑友不存在");
        Friend card = cards.get(0);
        boolean self = target.equals(user);
        // 跑友主页开关关闭时他人直达接口也拒绝（本人可看）。
        if (!self && !card.homepageVisible()) throw new ApiException(403, "对方已关闭跑友主页");
        var sharing = jdbc.queryForList(
                "SELECT share_activity,share_detail,share_heart_rate,share_running_dynamics,COALESCE(share_history_days,30) AS days FROM running_data_sharing WHERE user_id=?", target);
        boolean shareActivity = sharing.isEmpty() || com.running.studio.common.DbValues.bool(sharing.get(0).get("share_activity"));
        boolean shareDetail = !sharing.isEmpty() && com.running.studio.common.DbValues.bool(sharing.get(0).get("share_detail"));
        boolean shareHr = !sharing.isEmpty() && com.running.studio.common.DbValues.bool(sharing.get(0).get("share_heart_rate"));
        boolean shareDyn = !sharing.isEmpty() && com.running.studio.common.DbValues.bool(sharing.get(0).get("share_running_dynamics"));
        int historyDays = sharing.isEmpty() ? 30 : ((Number) sharing.get(0).get("days")).intValue();
        boolean visible = self || shareActivity;
        int size = Math.min(Math.max(pageSize, 1), 50);
        int current = Math.max(page, 1);
        long runCount = 0;
        List<RecentActivity> recent = List.of();
        if (visible) {
            Timestamp cutoff = historyDays > 0 && !self
                    ? Timestamp.from(Instant.now().minus(Duration.ofDays(historyDays))) : Timestamp.from(Instant.EPOCH);
            String where = """
                    FROM running_activity a WHERE a.user_id=? AND a.deleted=FALSE
                      AND a.sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN') AND a.start_time>=?
                      AND (? OR NOT EXISTS(SELECT 1 FROM running_activity_visibility vis WHERE vis.activity_id=a.id AND vis.hidden=TRUE))
                    """;
            Long count = jdbc.queryForObject("SELECT COUNT(*) " + where, Long.class, target, cutoff, self);
            runCount = count == null ? 0 : count;
            recent = jdbc.query("SELECT a.id,a.activity_name,a.sport_type,a.start_time,a.distance_m,a.duration_s,"
                    + "a.average_heart_rate,a.average_cadence,a.training_label " + where
                    + " ORDER BY a.start_time DESC,a.id DESC LIMIT ? OFFSET ?",
                    (row, index) -> new RecentActivity(String.valueOf(row.getLong("id")),
                    row.getString("activity_name"), row.getString("sport_type"),
                    row.getTimestamp("start_time") == null ? null : row.getTimestamp("start_time").toInstant().toString(),
                    row.getBigDecimal("distance_m"), com.running.studio.common.DbValues.integer(row.getObject("duration_s")),
                    self || shareHr ? com.running.studio.common.DbValues.integer(row.getObject("average_heart_rate")) : null,
                    self || shareDyn ? com.running.studio.common.DbValues.integer(row.getObject("average_cadence")) : null,
                    row.getString("training_label")),
                    target, cutoff, self, size, (current - 1) * size);
        }
        return new Homepage(card.userId(), card.nickname(), card.avatar(), card.runnerCode(), card.signature(),
                card.city(), visible, self || shareDetail, card.relation(),
                visible ? card.last30DistanceM() : null, visible ? card.totalDistanceM() : null,
                runCount, card.clubCount(), historyDays, recent, runCount, current, size);
    }

    private void requireTargetExists(Long target) {
        if (target == null) throw new ApiException(404, "跑友不存在");
        var rows = jdbc.queryForList("SELECT role,enabled FROM sys_user WHERE id=?", target);
        if (rows.isEmpty() || !com.running.studio.common.DbValues.bool(rows.get(0).get("enabled")) || !"USER".equals(rows.get(0).get("role")))
            throw new ApiException(404, "跑友不存在");
    }
}
