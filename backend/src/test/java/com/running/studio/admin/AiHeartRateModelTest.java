package com.running.studio.admin;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.admin.aiuser.AiHeartRateModel;
import static com.running.studio.admin.aiuser.AiHeartRateModel.*;
import org.junit.jupiter.api.Test;

/** 心率生理模型：8 场景、种子复现、等级/训练类型差异、间歇恢复、长距离漂移、分圈一致性。 */
class AiHeartRateModelTest {
    static Result scenario(Level level, Training training, double km, double pace, int hrMax, int hrRest, long seed) {
        return generate(new Input(new Profile(level, hrMax, hrRest, 0, 30), training, km, pace,
                new Environment(24, 65, 0.75), seed));
    }

    @Test void eightScenariosArePlausible() {
        Result[] rs = {
            scenario(Level.NOVICE, Training.EASY, 3, 480, 192, 68, 20261220L),
            scenario(Level.ELEMENTARY, Training.EASY, 5, 420, 190, 62, 20261221L),
            scenario(Level.ELEMENTARY, Training.EASY, 10, 420, 190, 62, 20261222L),
            scenario(Level.INTERMEDIATE, Training.TEMPO, 10, 360, 188, 56, 20261223L),
            scenario(Level.INTERMEDIATE, Training.LONG, 15, 390, 188, 56, 20261224L),
            scenario(Level.ADVANCED, Training.LONG, 21, 330, 186, 50, 20261225L),
            scenario(Level.ADVANCED, Training.INTERVAL, 10, 330, 186, 50, 20261226L),
            scenario(Level.ELITE, Training.RACE, 21, 270, 184, 44, 20261227L),
        };
        double[] kms = {3, 5, 10, 10, 15, 21, 10, 21};
        for (int i = 0; i < rs.length; i++) {
            assertTrue(rs[i].validationIssues().isEmpty(), "场景" + (i + 1) + " " + rs[i].validationIssues());
            assertEquals(kms[i], rs[i].laps().size(), "场景" + (i + 1) + " 分圈数");
            // 起跑第一公里心率明显低于稳定段，不直接 150+
            double steady = rs[i].laps().stream().skip(2).mapToDouble(Lap::avgHeartRate).average().orElse(0);
            assertTrue(rs[i].laps().get(0).avgHeartRate() < steady - 5,
                    "场景" + (i + 1) + " 首公里心率过高 " + rs[i].laps().get(0).avgHeartRate() + " vs " + steady);
            // 分圈平均心率与底层采样时间加权一致（同一数据源）
            double lapAvg = rs[i].laps().stream().mapToDouble(l -> l.avgHeartRate() * l.seconds()).sum()
                    / rs[i].laps().stream().mapToDouble(Lap::seconds).sum();
            assertEquals(rs[i].avgHeartRate(), lapAvg, 1.5, "场景" + (i + 1) + " 分圈/采样不一致");
            assertFalse(rs[i].explanation().isBlank());
        }
        // 训练类型差异：节奏/比赛明显高于轻松/长距离；间歇峰值高但均值不高
        assertTrue(rs[3].avgHeartRate() > rs[2].avgHeartRate() + 8);
        assertTrue(rs[7].avgHeartRate() > rs[5].avgHeartRate() + 12);
        assertTrue(rs[6].maxHeartRate() > rs[6].avgHeartRate() + 18);
        // 长距离漂移大于短距离轻松跑，且不机械固定
        assertTrue(rs[5].driftHr() > rs[1].driftHr() + 2);
        assertTrue(rs[7].driftHr() > rs[5].driftHr());
    }

    @Test void seedReproducibleAndLevelMatters() {
        Result a = scenario(Level.ELEMENTARY, Training.EASY, 10, 420, 190, 62, 42L);
        Result b = scenario(Level.ELEMENTARY, Training.EASY, 10, 420, 190, 62, 42L);
        assertEquals(a.samples(), b.samples());
        assertEquals(a.laps(), b.laps());
        // 同生理参数同训练：新手心率更高、响应更慢（第 3 分钟爬升更少）、配速波动更大
        Result novice = scenario(Level.NOVICE, Training.EASY, 10, 420, 190, 62, 7L);
        Result elite = scenario(Level.ELITE, Training.EASY, 10, 420, 190, 62, 7L);
        assertTrue(novice.avgHeartRate() > elite.avgHeartRate() + 2);
        double noviceStd = paceStd(novice), eliteStd = paceStd(elite);
        assertTrue(noviceStd > eliteStd, "新手配速波动应大于高级 " + noviceStd + " vs " + eliteStd);
    }

    @Test void intervalHasPeaksAndRecovery() {
        Result r = scenario(Level.ADVANCED, Training.INTERVAL, 10, 330, 186, 50, 99L);
        double peak = r.samples().stream().mapToDouble(Sample::heartRate).max().orElse(0);
        double valley = r.samples().stream().skip(r.samples().size() / 3)
                .mapToDouble(Sample::heartRate).min().orElse(peak);
        assertTrue(peak - valley >= 18, "间歇波峰波谷不足 " + peak + "/" + valley);
        // 配速响应滞后：最快采样点心率不是全程最高（心率在快段后段才达峰）
        Sample fastest = r.samples().stream().min(java.util.Comparator.comparingDouble(Sample::paceS)).orElseThrow();
        assertTrue(fastest.heartRate() < peak - 2 || fastest.timeS() > r.durationS() * 0.5);
    }

    static double paceStd(Result r) {
        double mean = r.laps().stream().mapToDouble(Lap::paceS).average().orElse(0);
        return Math.sqrt(r.laps().stream().mapToDouble(l -> Math.pow(l.paceS() - mean, 2)).average().orElse(0));
    }
}
