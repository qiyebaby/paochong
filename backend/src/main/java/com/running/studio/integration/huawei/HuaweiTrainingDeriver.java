package com.running.studio.integration.huawei;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 华为无训练类型/训练重点真实字段，按平均心率强度 + 峰值心率 + 时长/距离推导训练重点，
 * 口径与高驰/佳明标签一致；code 以 DERIVED_ 前缀标注来源为推导，无心率不推导（不编造）。
 *
 * <p>阈值按整场平均心率设计：间歇/最大摄氧量训练含热身与恢复段，平均心率很难达到
 * 最大心率的 95%，旧版只看平均且 VO2max 需 ≥95%，实际永远识别不到；现结合峰值心率判定。
 * 个人最大心率未填时不用固定 185（对最大心率约 170 的跑者会把强度整体压低一档），
 * 改用本人历史记录观测到的最高心率估算，其次按年龄估算。
 */
public final class HuaweiTrainingDeriver {
    public record Training(String code, String label, String english) {}

    private HuaweiTrainingDeriver() {}

    /** 推导强度基准（个人最大心率）：资料填写优先，其次历史观测最高心率，再按年龄，最后 185。 */
    public static int baseMaxHeartRate(JdbcTemplate jdbc, Long user) {
        Integer profileMax = null, age = null;
        try {
            var rows = jdbc.query("SELECT max_heart_rate, birth_year, birth_month FROM user_profile WHERE user_id=?",
                (rs, i) -> new Integer[]{com.running.studio.common.DbValues.integer(rs.getObject(1)), com.running.studio.common.DbValues.integer(rs.getObject(2)), com.running.studio.common.DbValues.integer(rs.getObject(3))}, user);
            if (!rows.isEmpty()) { profileMax = rows.get(0)[0];
                age = com.running.studio.profile.BirthAge.currentAge(rows.get(0)[1], rows.get(0)[2]); }
        } catch (Exception ignored) { }
        if (profileMax != null && profileMax >= 120) return profileMax;
        try {
            Integer observed = jdbc.queryForObject(
                "SELECT MAX(max_heart_rate) FROM running_activity WHERE user_id=? AND deleted=false",
                Integer.class, user);
            // 观测峰值太低说明还没跑过高强度，拿它当最大心率会把轻松跑误判成阈值/VO2max
            if (observed != null && observed >= 165) return observed + 3;
        } catch (Exception ignored) { }
        if (age != null && age >= 10 && age <= 90)
            return Math.max(155, Math.min(205, 220 - age));
        return 185;
    }

    public static Training derive(Integer avgHr, Integer maxHr, Integer durationS,
                                  Double distanceM, int baseMaxHr) {
        if (avgHr == null || avgHr <= 0 || baseMaxHr < 120) return null;
        double pct = (double) avgHr / baseMaxHr;
        double peak = maxHr != null && maxHr > 0 ? Math.min(1.02, (double) maxHr / baseMaxHr) : pct;
        long minutes = durationS == null ? 0 : durationS / 60;
        double km = distanceM == null ? 0 : distanceM / 1000.0;
        if ((minutes >= 90 || km >= 18) && pct < 0.90 && peak < 0.96)
            return new Training("DERIVED_LONG", "长距离跑", "LSD");
        if (pct >= 0.92 || (peak >= 0.97 && pct >= 0.87))
            return new Training("DERIVED_VO2MAX", "最大摄氧量训练", "VO₂max");
        if (pct >= 0.89 || (peak >= 0.95 && pct >= 0.86))
            return new Training("DERIVED_THRESHOLD", "乳酸阈值", "Threshold");
        if (pct >= 0.85) return new Training("DERIVED_TEMPO", "节奏跑", "Tempo");
        if (pct >= 0.80) return new Training("DERIVED_BASE", "基础", "Base");
        if (pct >= 0.72) return new Training("DERIVED_EASY", "放松跑", "Easy");
        return new Training("DERIVED_RECOVERY", "恢复", "Recovery");
    }
}
