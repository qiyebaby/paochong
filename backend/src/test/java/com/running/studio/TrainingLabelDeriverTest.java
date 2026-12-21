package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.activity.TrainingLabelDeriver;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class TrainingLabelDeriverTest {
    @Test void derivesAcrossIntensities() {
        assertEquals("恢复", TrainingLabelDeriver.derive(115, 130, 1800, BigDecimal.valueOf(5000), 170).label());
        assertEquals("放松跑", TrainingLabelDeriver.derive(128, 140, 2400, BigDecimal.valueOf(7000), 170).label());
        assertEquals("基础", TrainingLabelDeriver.derive(138, 150, 3000, BigDecimal.valueOf(9000), 170).label());
        assertEquals("节奏跑", TrainingLabelDeriver.derive(148, 158, 2700, BigDecimal.valueOf(9000), 170).label());
        assertEquals("乳酸阈值", TrainingLabelDeriver.derive(156, 164, 2400, BigDecimal.valueOf(8000), 170).label());
        // 间歇：平均不高但峰值接近上限
        assertEquals("最大摄氧量训练", TrainingLabelDeriver.derive(150, 167, 2400, BigDecimal.valueOf(8000), 170).label());
        assertEquals("长距离跑", TrainingLabelDeriver.derive(140, 155, 7200, BigDecimal.valueOf(21000), 170).label());
        assertNull(TrainingLabelDeriver.derive(null, 160, 1800, BigDecimal.valueOf(5000), 170));
        assertTrue(TrainingLabelDeriver.derive(138, 150, 3000, BigDecimal.valueOf(9000), 170).code().startsWith("DERIVED_"));
    }
}
