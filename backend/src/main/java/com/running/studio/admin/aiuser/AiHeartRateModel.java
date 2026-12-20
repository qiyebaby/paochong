package com.running.studio.admin.aiuser;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * AI 模拟跑步的心率生理模型（工程模拟，非临床公式）。
 *
 * <p>先按训练类型生成完整配速时间序列，再以 10 秒采样生成连续心率曲线：
 * HR(t) 由基础强度（心率储备法）、配速响应（一阶滞后）、心率漂移、环境影响
 * 与连续自然波动共同决定；最后按累计距离的公里边界，从底层采样计算分圈
 * 平均/最大心率。同一组参数与随机种子可复现相同数据。</p>
 */
public final class AiHeartRateModel {
    private AiHeartRateModel() {}

    /** 五级跑者画像：等级影响效率、响应、漂移、疲劳与恢复，不直接决定绝对心率。 */
    public enum Level {
        NOVICE("新手", 0.030, 95, 130, 1.35, 24, 1.30),
        ELEMENTARY("初级", 0.015, 82, 112, 1.15, 17, 1.12),
        INTERMEDIATE("中级", 0.000, 68, 94, 1.00, 12, 1.00),
        ADVANCED("进阶", -0.014, 55, 78, 0.82, 8.5, 0.88),
        ELITE("高级", -0.024, 45, 64, 0.68, 6.5, 0.78);

        public final String label;
        final double intensityOffset;   // 同相对强度下的效率差异（心率储备比例）
        final double tauUpS;            // 心率上升时间常数
        final double tauDownS;          // 心率下降/恢复时间常数
        final double driftFactor;       // 长距离漂移倾向
        final double paceSigmaS;        // 配速自然波动幅度（秒/公里）
        final double fatigueFactor;     // 后程掉速倾向

        Level(String label, double intensityOffset, double tauUpS, double tauDownS,
              double driftFactor, double paceSigmaS, double fatigueFactor) {
            this.label = label; this.intensityOffset = intensityOffset;
            this.tauUpS = tauUpS; this.tauDownS = tauDownS;
            this.driftFactor = driftFactor; this.paceSigmaS = paceSigmaS;
            this.fatigueFactor = fatigueFactor;
        }
    }

    /** 六种训练类型：强度区间为心率储备比例（HRR），不是最大心率比例。 */
    public enum Training {
        RECOVERY("恢复跑", 0.56, 0.66),
        EASY("轻松跑", 0.63, 0.73),
        TEMPO("节奏跑", 0.78, 0.86),
        INTERVAL("间歇跑", 0.62, 0.90),
        LONG("长距离", 0.64, 0.74),
        RACE("比赛跑", 0.76, 0.90);

        public final String label;
        final double intensityMin, intensityMax;
        Training(String label, double min, double max) {
            this.label = label; this.intensityMin = min; this.intensityMax = max;
        }
    }

    /** 个人生理参数：优先真实最大/静息心率；缺失时由调用方估算后传入。 */
    public record Profile(Level level, int hrMax, int hrRest, int hrThreshold, int age) {
        public Profile {
            if (hrMax <= hrRest + 30) throw new IllegalArgumentException("最大心率必须明显高于静息心率");
            if (hrThreshold <= hrRest || hrThreshold >= hrMax)
                hrThreshold = (int) Math.round(hrRest + 0.86 * (hrMax - hrRest));
        }
        double hrAt(double intensity) { return hrRest + intensity * (hrMax - hrRest); }
    }

    /** 环境参数：温度℃、相对湿度%、补水充足程度 0-1。 */
    public record Environment(double temperatureC, double humidityPct, double hydration) {}

    public record Input(Profile profile, Training training, double distanceKm, double targetPaceS,
                        Environment environment, long seed) {}

    /** 10 秒采样：含各分量，便于解释心率变化原因。 */
    public record Sample(double timeS, double distanceM, double paceS, double heartRate,
                         double baseHr, double paceEffectHr, double driftHr, double envHr, double noiseHr) {}

    /** 分圈由底层采样按累计距离边界计算。 */
    public record Lap(int index, double distanceM, double seconds, double paceS,
                      double avgHeartRate, double maxHeartRate) {}

    public record Result(List<Sample> samples, List<Lap> laps, double durationS,
                         double avgHeartRate, double maxHeartRate, double driftHr,
                         List<String> validationIssues, String explanation) {}

    private static final double DT = 10.0; // 采样间隔秒（分钟级序列的更细采样）

    public static Result generate(Input in) {
        if (in.distanceKm() <= 0 || in.targetPaceS() < 150 || in.targetPaceS() > 900)
            throw new IllegalArgumentException("距离或目标配速不合法");
        Random rnd = new Random(in.seed());
        Profile p = in.profile(); Level lv = p.level(); Training tr = in.training();
        double duration = in.distanceKm() * in.targetPaceS();
        int steps = Math.max(12, (int) Math.round(duration / DT));
        double dt = duration / steps;

        // 本次训练的基础强度在类型区间内取个体值；等级只做小幅效率修正。
        double intensity = tr.intensityMin + rnd.nextDouble() * (tr.intensityMax - tr.intensityMin)
                + lv.intensityOffset;
        // 间歇/节奏/比赛的“基础强度”是主体阶段强度，热身与恢复段在阶段函数里降低。
        double driftRatePerHour = driftRate(in, rnd);
        double envHr = envEffect(in.environment());

        // ---- 1) 配速时间序列（相对目标配速的倍率，>1 更慢）----
        double[] paceFactor = new double[steps + 1];
        double paceNoise = 0;
        boolean kick = rnd.nextDouble() < (tr == Training.RACE ? 0.9 : tr == Training.EASY ? 0.35 : 0.2);
        boolean fade = !kick && rnd.nextDouble() < 0.3;
        double anomalyAt = 0.25 + rnd.nextDouble() * 0.55;   // 偶尔一处补水/等灯减速
        boolean anomaly = rnd.nextDouble() < 0.35 && tr != Training.INTERVAL && tr != Training.RACE;
        for (int i = 0; i <= steps; i++) {
            double frac = (double) i / steps;
            double t = i * dt;
            paceNoise = 0.82 * paceNoise + rnd.nextGaussian() * Math.sqrt(1 - 0.82 * 0.82);
            double f = phasePaceFactor(tr, frac, t, duration, lv);
            f += paceNoise * lv.paceSigmaS * 1.55 / in.targetPaceS();
            if (anomaly && Math.abs(frac - anomalyAt) < 45.0 / duration) f += 0.10; // 约 90 秒明显减速
            if (frac > 0.965 && kick) f -= tr == Training.RACE ? 0.055 : 0.03;
            if (frac > 0.94 && fade) f += 0.035 * lv.fatigueFactor;
            paceFactor[i] = Math.max(0.72, Math.min(1.45, f));
        }
        // 缩放速度使总距离与总时长/平均配速严格自洽（保留阶段形状与间歇对比）。
        double rawDist = 0;
        for (int i = 1; i <= steps; i++) rawDist += dt * 1000.0 / (in.targetPaceS() * paceFactor[i]);
        double speedScale = in.distanceKm() * 1000.0 / rawDist;

        // ---- 2) 心率连续序列：一阶滞后追随目标 ----
        List<Sample> samples = new ArrayList<>(steps + 1);
        double dist = 0;
        double startOffset = switch (tr) { case RACE -> 48; case TEMPO, INTERVAL -> 40; default -> 30; };
        double hr = p.hrRest() + startOffset + rnd.nextDouble() * 10; // 热身/起跑前状态，不直接跳到训练心率
        double noise = 0;
        double driftEnd = 0;
        for (int i = 0; i <= steps; i++) {
            double t = i * dt, frac = (double) i / steps;
            double pace = in.targetPaceS() * paceFactor[i] / speedScale;
            if (i > 0) dist += dt * 1000.0 / pace;
            double phaseIntensity = phaseIntensity(tr, frac, t, duration, intensity);
            // 配速响应：相对目标配速越快，目标强度越高；随后由一阶滞后平滑，不瞬时跳变。
            double paceIntensity = (in.targetPaceS() - pace) / in.targetPaceS() * 0.42;
            double drift = driftAt(t, driftRatePerHour);
            driftEnd = drift;
            double baseHr = p.hrAt(clamp(phaseIntensity, 0.18, 0.97));
            double paceHr = paceIntensity * (p.hrMax() - p.hrRest());
            double goal = baseHr + paceHr + drift + envHr * Math.min(1, t / 900.0);
            if (i > 0) {
                double tau = goal > hr ? lv.tauUpS : lv.tauDownS;
                hr += (goal - hr) * (1 - Math.exp(-dt / tau));
                noise = 0.78 * noise + rnd.nextGaussian() * 0.85;
            }
            double hrOut = softBound(hr + noise, p.hrRest() + 18, p.hrMax() - 1);
            samples.add(new Sample(t, Math.min(dist, in.distanceKm() * 1000), pace, hrOut,
                    baseHr, paceHr, drift, envHr * Math.min(1, t / 900.0), noise));
        }
        // 末点距离对齐声明距离（缩放后仅剩浮点误差）
        Sample last = samples.get(samples.size() - 1);
        samples.set(samples.size() - 1, new Sample(last.timeS(), in.distanceKm() * 1000, last.paceS(),
                last.heartRate(), last.baseHr(), last.paceEffectHr(), last.driftHr(), last.envHr(), last.noiseHr()));

        List<Lap> laps = laps(samples, in.distanceKm() * 1000);
        double w = 0, sum = 0, max = 0;
        for (int i = 1; i < samples.size(); i++) {
            double d = samples.get(i).timeS() - samples.get(i - 1).timeS();
            w += d; sum += samples.get(i).heartRate() * d;
            max = Math.max(max, samples.get(i).heartRate());
        }
        List<String> issues = validate(in, samples, laps);
        String explanation = explain(in, intensity, driftEnd, envHr, driftRatePerHour);
        return new Result(List.copyOf(samples), laps, duration, sum / w, max, driftEnd, issues, explanation);
    }

    /** 各训练类型的配速阶段形状（倍率）。 */
    private static double phasePaceFactor(Training tr, double frac, double t, double duration, Level lv) {
        return switch (tr) {
            case RECOVERY -> 1.03 - 0.03 * smooth(Math.min(1, t / 420)) + 0.015 * Math.max(0, frac - 0.7);
            case EASY -> 0.075 * Math.exp(-t / 300) + 0.985
                    + 0.028 * lv.fatigueFactor * Math.pow(Math.max(0, frac - 0.55) / 0.45, 2);
            case TEMPO -> {
                double warm = Math.min(900, duration * 0.16), cool = duration * 0.88;
                if (t < warm) yield 1.16 - 0.17 * smooth(t / warm);
                if (t > cool) yield 0.99 + 0.13 * smooth((t - cool) / (duration - cool));
                yield 0.985 + 0.02 * lv.fatigueFactor * Math.max(0, frac - 0.65);
            }
            case INTERVAL -> {
                double warm = Math.min(720, duration * 0.16), coolStart = duration - Math.min(600, duration * 0.14);
                if (t < warm) yield 1.18 - 0.16 * smooth(t / warm);
                if (t > coolStart) yield 1.10 + 0.08 * smooth((t - coolStart) / (duration - coolStart));
                double cycle = (t - warm) % 300; // 3 分钟快 + 2 分钟恢复，边界平滑过渡
                double work = cycle < 180 ? smooth(Math.min(1, cycle / 25)) * (1 - smooth(Math.max(0, cycle - 155) / 25))
                        : 0;
                yield 1.13 - 0.30 * work + 0.02 * frac * lv.fatigueFactor; // 快段约 0.83、恢复段约 1.13
            }
            case LONG -> 0.06 * Math.exp(-t / 420) + 0.98
                    + 0.055 * lv.fatigueFactor * Math.pow(Math.max(0, frac - 0.5) / 0.5, 1.7);
            case RACE -> 0.055 * Math.exp(-t / 360) + 0.982
                    + 0.035 * lv.fatigueFactor * Math.pow(Math.max(0, frac - 0.62) / 0.38, 2)
                    - 0.03 * smooth(Math.max(0, frac - 0.93) / 0.07);
        };
    }

    /** 各训练类型的基础强度阶段（HRR 比例），热身/恢复段明显更低。 */
    private static double phaseIntensity(Training tr, double frac, double t, double duration, double intensity) {
        return switch (tr) {
            case RECOVERY, EASY, LONG -> intensity * (0.78 + 0.22 * smooth(Math.min(1, t / 480)));
            case TEMPO -> {
                double warm = Math.min(900, duration * 0.16), cool = duration * 0.88;
                if (t < warm) yield intensity * (0.62 + 0.38 * smooth(t / warm));
                if (t > cool) yield intensity * (1 - 0.28 * smooth((t - cool) / (duration - cool)));
                yield intensity;
            }
            case INTERVAL -> {
                double warm = Math.min(720, duration * 0.16), coolStart = duration - Math.min(600, duration * 0.14);
                if (t < warm) yield 0.52 + 0.14 * smooth(t / warm);
                if (t > coolStart) yield 0.60 - 0.10 * smooth((t - coolStart) / (duration - coolStart));
                double cycle = (t - warm) % 300;
                double work = cycle < 180 ? smooth(Math.min(1, cycle / 25)) * (1 - smooth(Math.max(0, cycle - 155) / 25)) : 0;
                yield 0.60 + (intensity - 0.60) * work + 0.015 * frac; // 后续组恢复心率略升
            }
            case RACE -> intensity * (0.78 + 0.22 * smooth(Math.min(1, t / 540)))
                    + 0.045 * smooth(Math.max(0, frac - 0.9) / 0.1);
        };
    }

    /** 漂移速率 bpm/小时：时长、能力、强度、温湿度、补水共同决定，带个体随机性，可接近 0。 */
    private static double driftRate(Input in, Random rnd) {
        double hours = in.distanceKm() * in.targetPaceS() / 3600.0;
        if (hours < 0.45 && in.training() != Training.LONG) return rnd.nextDouble() * 0.8;
        double base = switch (in.training()) {
            case RECOVERY -> 1.2; case EASY -> 2.2; case TEMPO -> 3.2;
            case INTERVAL -> 2.6; case LONG -> 4.6; case RACE -> 5.2;
        };
        Environment e = in.environment();
        double envFactor = 1 + Math.max(0, e.temperatureC() - 22) * 0.045
                + Math.max(0, e.humidityPct() - 65) * 0.008
                + (1 - clamp(e.hydration(), 0, 1)) * 0.55;
        double individual = 0.35 + rnd.nextDouble() * 1.05; // 有些人几乎不漂移，有些明显
        return base * in.profile().level().driftFactor * envFactor * individual;
    }

    /** 漂移连续渐进：前 20 分钟基本不漂移，之后平滑累积并趋缓，不机械每公里加固定值。 */
    private static double driftAt(double t, double ratePerHour) {
        double active = Math.max(0, t - 1200);
        return ratePerHour * (active / 3600.0) / (1 + active / 14400.0) * 1.25;
    }

    private static double envEffect(Environment e) {
        return Math.max(0, e.temperatureC() - 24) * 0.55
                + Math.max(0, e.humidityPct() - 70) * 0.06
                + (1 - clamp(e.hydration(), 0, 1)) * 3.0;
    }

    /** 按累计距离公里边界切分采样（边界插值），时间加权计算平均心率。 */
    static List<Lap> laps(List<Sample> samples, double totalM) {
        List<Lap> laps = new ArrayList<>();
        double startM = 0;
        int index = 1;
        while (startM < totalM - 1) {
            double endM = Math.min(totalM, startM + 1000);
            double t0 = timeAtDistance(samples, startM), t1 = timeAtDistance(samples, endM);
            double w = 0, sum = 0, max = 0;
            for (int i = 1; i < samples.size(); i++) {
                Sample a = samples.get(i - 1), b = samples.get(i);
                double lo = Math.max(a.distanceM(), startM), hi = Math.min(b.distanceM(), endM);
                if (hi <= lo || b.distanceM() <= a.distanceM()) continue;
                double segT = (b.timeS() - a.timeS()) * (hi - lo) / (b.distanceM() - a.distanceM());
                double hrMid = (hrAtDistance(a, b, lo) + hrAtDistance(a, b, hi)) / 2;
                w += segT; sum += hrMid * segT;
                max = Math.max(max, Math.max(hrAtDistance(a, b, lo), hrAtDistance(a, b, hi)));
            }
            double seconds = Math.max(1, t1 - t0);
            laps.add(new Lap(index++, endM - startM, seconds, seconds / ((endM - startM) / 1000),
                    w > 0 ? sum / w : 0, max));
            startM = endM;
        }
        return laps;
    }

    private static double timeAtDistance(List<Sample> s, double d) {
        if (d <= 0) return s.get(0).timeS();
        for (int i = 1; i < s.size(); i++) {
            if (s.get(i).distanceM() >= d) {
                Sample a = s.get(i - 1), b = s.get(i);
                double f = b.distanceM() == a.distanceM() ? 0 : (d - a.distanceM()) / (b.distanceM() - a.distanceM());
                return a.timeS() + f * (b.timeS() - a.timeS());
            }
        }
        return s.get(s.size() - 1).timeS();
    }

    private static double hrAtDistance(Sample a, Sample b, double d) {
        double f = b.distanceM() == a.distanceM() ? 0 : (d - a.distanceM()) / (b.distanceM() - a.distanceM());
        return a.heartRate() + clamp(f, 0, 1) * (b.heartRate() - a.heartRate());
    }

    /** 合理性校验：只报告问题，不靠截断掩盖生成错误。 */
    static List<String> validate(Input in, List<Sample> s, List<Lap> laps) {
        List<String> issues = new ArrayList<>();
        Profile p = in.profile();
        for (int i = 1; i < s.size(); i++) {
            double jump = Math.abs(s.get(i).heartRate() - s.get(i - 1).heartRate());
            if (jump > 7) issues.add("心率突跳 " + Math.round(jump) + "bpm@" + Math.round(s.get(i).timeS()) + "s");
            if (s.get(i).heartRate() > p.hrMax() || s.get(i).heartRate() < p.hrRest() + 10)
                issues.add("心率超出个人生理边界@" + Math.round(s.get(i).timeS()) + "s");
        }
        double firstKmHr = laps.isEmpty() ? 0 : laps.get(0).avgHeartRate();
        double steady = laps.stream().skip(Math.min(2, laps.size())).mapToDouble(Lap::avgHeartRate).average().orElse(firstKmHr);
        if (in.training() != Training.INTERVAL && firstKmHr > steady + 4)
            issues.add("起跑阶段心率不合理偏高");
        if (in.training() == Training.INTERVAL) {
            double peak = s.stream().mapToDouble(Sample::heartRate).max().orElse(0);
            double valley = s.stream().skip(s.size() / 3).mapToDouble(Sample::heartRate).min().orElse(peak);
            if (peak - valley < 12) issues.add("间歇跑缺少心率波峰波谷与恢复过程");
        }
        double lapDist = laps.stream().mapToDouble(Lap::distanceM).sum();
        if (Math.abs(lapDist - in.distanceKm() * 1000) > 2) issues.add("分圈距离与总距离不一致");
        return issues;
    }

    private static String explain(Input in, double intensity, double drift, double env, double driftRate) {
        Profile p = in.profile();
        return p.level().label + "画像（最大心率" + p.hrMax() + "、静息" + p.hrRest()
                + "、乳酸阈约" + p.hrThreshold() + "）；" + in.training().label
                + "基础强度约" + Math.round(intensity * 100) + "%心率储备；"
                + "配速变化经" + Math.round(p.level().tauUpS) + "/" + Math.round(p.level().tauDownS)
                + "秒时间常数一阶滞后响应；预计心率漂移约" + String.format("%.1f", drift)
                + "bpm（速率约" + String.format("%.1f", driftRate) + "bpm/小时，受能力/温湿度/补水影响）；"
                + "环境附加约" + String.format("%.1f", env) + "bpm；叠加连续自然波动。";
    }

    private static double smooth(double x) { x = clamp(x, 0, 1); return x * x * (3 - 2 * x); }
    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
    /** 软边界：接近生理上限时渐进压缩，避免硬截断成直线。 */
    private static double softBound(double v, double lo, double hi) {
        if (v > hi - 6) return hi - 6 + 6 * Math.tanh((v - (hi - 6)) / 6);
        if (v < lo + 4) return lo + 4 - 4 * Math.tanh(((lo + 4) - v) / 4);
        return v;
    }
}
