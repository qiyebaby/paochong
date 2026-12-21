package com.running.studio.club;

import com.running.studio.common.ApiException;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 跑团信息可见范围：成员列表 / 跑团动态 / 排行榜 / 数据对比各自可设
 * MEMBER（全部成员，默认）或 MANAGER（仅团长/副团长）。后端强校验，
 * 普通成员在 MANAGER 范围下直调接口同样被拒。
 */
final class ClubVisibility {
    record Settings(String memberList, String feed, String leaderboard, String compare) {}

    private static final Map<String, String> COLUMNS = Map.of(
            "memberList", "member_list_visibility",
            "feed", "feed_visibility",
            "leaderboard", "leaderboard_visibility",
            "compare", "compare_visibility");
    private static final Map<String, String> LABELS = Map.of(
            "memberList", "成员列表",
            "feed", "跑团动态",
            "leaderboard", "跑团排行榜",
            "compare", "数据对比");

    private ClubVisibility() {}

    static Settings settings(JdbcTemplate jdbc, long clubId) {
        var rows = jdbc.queryForList(
                "SELECT COALESCE(member_list_visibility,'MEMBER') AS a,COALESCE(feed_visibility,'MEMBER') AS b,"
                        + "COALESCE(leaderboard_visibility,'MEMBER') AS c,COALESCE(compare_visibility,'MEMBER') AS d "
                        + "FROM running_club WHERE id=? AND status='ACTIVE' AND deleted=FALSE", clubId);
        if (rows.isEmpty()) throw new ApiException(404, "跑团不存在");
        var r = rows.get(0);
        return new Settings(String.valueOf(r.get("a")), String.valueOf(r.get("b")),
                String.valueOf(r.get("c")), String.valueOf(r.get("d")));
    }

    /** 校验查看者角色是否满足该项可见范围；role 为查看者在团内角色（非成员传 null）。 */
    static void require(JdbcTemplate jdbc, long clubId, String item, String role) {
        if (role == null) throw new ApiException(403, "只有跑团成员可以查看");
        if ("OWNER".equals(role) || "ADMIN".equals(role)) return;
        String column = COLUMNS.get(item);
        var rows = jdbc.queryForList(
                "SELECT COALESCE(" + column + ",'MEMBER') AS v FROM running_club WHERE id=?", clubId);
        if (!rows.isEmpty() && "MANAGER".equals(String.valueOf(rows.get(0).get("v"))))
            throw new ApiException(403, "团长已设置" + LABELS.get(item) + "仅团长和副团长可见");
    }

    static Settings update(JdbcTemplate jdbc, long clubId, Settings input) {
        for (String value : new String[]{input.memberList(), input.feed(), input.leaderboard(), input.compare()})
            if (!"MEMBER".equals(value) && !"MANAGER".equals(value))
                throw new ApiException(400, "可见范围只能选择全部成员或仅团长和副团长");
        jdbc.update("UPDATE running_club SET member_list_visibility=?,feed_visibility=?,"
                        + "leaderboard_visibility=?,compare_visibility=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                input.memberList(), input.feed(), input.leaderboard(), input.compare(), clubId);
        return settings(jdbc, clubId);
    }
}
