package com.running.studio.activity;

import java.math.BigDecimal;

/**
 * 训练重点共享推导器：来源无显式训练类型时（华为训练营无此字段、佳明部分记录
 * trainingEffectLabel 为空），按平均+峰值心率强度（相对个人最大心率基准）与
 * 时长/距离推导，口径与高驰/佳明显式标签一致。code 以 DERIVED_ 前缀标注推导
 * 来源；无平均心率不推导（不编造）。
 */
public final class TrainingLabelDeriver {
    private TrainingLabelDeriver() {}

    public record Label(String code, String label, String english) {}

    /** 历史观测峰值只是真实最大心率下限：加 3% 余量且不低于保守基准 185，避免强度高估、标签随同步漂移。 */
    public static Integer benchmarkFromHistoricalPeak(Integer peak) {
        return peak == null || peak < 120 ? null : Math.max(185, (int) Math.round(peak * 1.03));
    }

    /**
     * @param benchmarkMaxHr 个人最大心率基准（资料值/历史观测峰值/年龄估算），null 或不合理时用 185 保守基准
     */
    public static Label derive(Integer avgHr, Integer maxHr, Integer durationS, BigDecimal distanceM,
                               Integer benchmarkMaxHr) {
        if (avgHr == null || avgHr <= 0) return null;
        double base = benchmarkMaxHr != null && benchmarkMaxHr >= 120 && benchmarkMaxHr <= 230
            ? benchmarkMaxHr : 185.0;
        // 峰值不可能低于平均；基准至少不低于本场峰值，避免把强度算过头
        if (maxHr != null && maxHr > base) base = maxHr;
        double pct = avgHr / base;
        double peakPct = maxHr != null && maxHr > 0 ? Math.min(1.02, maxHr / base) : pct;
        long minutes = durationS == null ? 0 : durationS / 60;
        double km = distanceM == null ? 0 : distanceM.doubleValue() / 1000.0;
        // 与华为推导同一阈值口径：间歇含热身/恢复段，结合峰值判定最大摄氧量/乳酸阈值
        if ((minutes >= 90 || km >= 18) && pct < 0.90 && peakPct < 0.96)
            return new Label("DERIVED_LONG", "长距离跑", "LSD");
        if (pct >= 0.92 || (peakPct >= 0.97 && pct >= 0.87))
            return new Label("DERIVED_VO2MAX", "最大摄氧量训练", "VO₂max");
        if (pct >= 0.89 || (peakPct >= 0.95 && pct >= 0.86))
            return new Label("DERIVED_THRESHOLD", "乳酸阈值", "Threshold");
        if (pct >= 0.85) return new Label("DERIVED_TEMPO", "节奏跑", "Tempo");
        if (pct >= 0.80) return new Label("DERIVED_BASE", "基础", "Base");
        if (pct >= 0.72) return new Label("DERIVED_EASY", "放松跑", "Easy");
        return new Label("DERIVED_RECOVERY", "恢复", "Recovery");
    }
}
