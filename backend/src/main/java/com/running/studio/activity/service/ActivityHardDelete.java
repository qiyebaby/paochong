package com.running.studio.activity.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 活动彻底删除：活动行与轨迹/详情关联一并硬删除，不保留软删除恢复。 */
@Component
public class ActivityHardDelete {
    private final JdbcTemplate jdbc;
    public ActivityHardDelete(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public int delete(Long user, Long id) {
        jdbc.update("DELETE FROM running_activity_route WHERE user_id=? AND activity_id=?", user, id);
        try { jdbc.update("DELETE FROM coros_activity_detail WHERE user_id=? AND activity_id=?", user, id); }
        catch (Exception ignored) {}
        return jdbc.update("DELETE FROM running_activity WHERE user_id=? AND id=?", user, id);
    }
}
