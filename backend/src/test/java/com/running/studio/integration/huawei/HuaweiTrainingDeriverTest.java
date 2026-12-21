package com.running.studio.integration.huawei;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

/** 华为训练类型推导样本：个人最大心率 170 的跑者各强度整场平均/峰值心率。 */
class HuaweiTrainingDeriverTest {
    private String label(Integer avg, Integer max, int minutes, double km) {
        var t = HuaweiTrainingDeriver.derive(avg, max, minutes * 60, km * 1000, 170);
        return t == null ? null : t.label();
    }

    @Test void derivesAcrossIntensities() {
        assertEquals("恢复", label(120, 132, 35, 5));          // 低心率恢复跑
        assertEquals("放松跑", label(130, 142, 45, 7));
        assertEquals("基础", label(140, 152, 50, 9));
        assertEquals("节奏跑", label(147, 158, 40, 8));
        assertEquals("乳酸阈值", label(154, 163, 35, 7));
        // 间歇：含热身/恢复段平均只有 152（89%），峰值 168（99%）应识别为最大摄氧量
        assertEquals("最大摄氧量训练", label(152, 168, 45, 9));
        assertEquals("最大摄氧量训练", label(158, 170, 30, 6));
        // 长距离：21km 平均 151 峰值 160 仍是 LSD，不被强度档抢走
        assertEquals("长距离跑", label(151, 160, 118, 21.36));
        assertNull(label(null, null, 40, 8));                  // 无心率不编造
    }
}
