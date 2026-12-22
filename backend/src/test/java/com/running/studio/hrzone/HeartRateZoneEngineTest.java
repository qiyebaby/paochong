package com.running.studio.hrzone;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.hrzone.HeartRateZoneEngine.*;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class HeartRateZoneEngineTest {
    private Result calc(Params p) { return HeartRateZoneEngine.calculateZones(p, HeartRateZoneEngine.DEFAULT_RULES); }
    private List<Integer> uppers(Result r, int count) {
        return r.sets().stream().filter(s -> s.zoneCount() == count).findFirst().orElseThrow()
                .zones().stream().map(Zone::maxHeartRate).toList();
    }

    @Test void modelPriority() {
        assertEquals(Model.LTHR, calc(new Params(36, 192, 42, 175)).model());
        assertEquals(Model.LTHR, calc(new Params(null, null, null, 175)).model());
        assertEquals(Model.HRR, calc(new Params(36, 192, 42, null)).model());
        assertEquals(Model.HRMAX, calc(new Params(36, 192, null, null)).model());
        var age = calc(new Params(40, null, null, null));
        assertEquals(Model.HRMAX, age.model());
        assertEquals(180, age.maxHeartRate());
        assertEquals("AGE_ESTIMATE", age.source());
        assertEquals("LOW", age.confidence());
        var none = calc(new Params(null, null, null, null));
        assertFalse(none.available());
        assertEquals(Model.NONE, none.model());
    }

    @Test void regressionMax192Rest42Hrr() {
        var r = calc(new Params(36, 192, 42, null));
        assertEquals(Model.HRR, r.model());
        // HRR=150，5 区上界 42+150*(.6/.7/.8/.9)=132/147/162/177
        assertEquals(java.util.Arrays.asList(132, 147, 162, 177, null), uppers(r, 5));
        for (var set : r.sets()) {
            Integer prev = null;
            for (var zone : set.zones()) {
                if (prev != null) assertEquals(prev + 1, zone.minHeartRate());
                if (zone.maxHeartRate() != null && prev != null) assertTrue(zone.maxHeartRate() > prev);
                prev = zone.maxHeartRate();
            }
        }
    }

    @Test void hrmaxBoundariesMatchExistingAt192() {
        var r = calc(new Params(null, 192, null, null));
        assertEquals(java.util.Arrays.asList(152, 171, 179, 184, 192, null), uppers(r, 6));
        assertEquals(java.util.Arrays.asList(140, 159, 171, 177, 184, 192, null), uppers(r, 7));
        // 最大心率变化时动态调整，不写死 bpm
        var r180 = calc(new Params(null, 180, null, null));
        assertEquals(142, uppers(r180, 6).get(0));
    }

    @Test void dynamicRecalculation() {
        assertNotEquals(uppers(calc(new Params(null, 192, 42, null)), 5),
                uppers(calc(new Params(null, 185, 42, null)), 5));
        assertNotEquals(uppers(calc(new Params(null, 192, 42, null)), 5),
                uppers(calc(new Params(null, 192, 55, null)), 5));
        assertNotEquals(uppers(calc(new Params(null, 192, 42, 175)), 5),
                uppers(calc(new Params(null, 192, 42, 168)), 5));
    }

    private Sample at(long sec, Integer hr) { return new Sample(Instant.ofEpochSecond(sec), hr); }

    @Test void distributionByTimeDeltaUnevenAndGaps() {
        var base = calc(new Params(null, 192, null, null));
        // 0-10s 心率140（7区Z1），10-40s 心率200（>max，计最高区），40-200 长间隔只计30s，
        // 末点按前一间隔封顶30s；null/0/异常/重复时间戳不参与
        var samples = List.of(at(0, 140), at(10, 200), at(40, 200), at(200, 140),
                at(200, 140), at(205, null), at(206, 0), at(207, 999));
        var r = HeartRateZoneEngine.withDistribution(base, samples, List.of());
        var z7 = r.sets().stream().filter(s -> s.zoneCount() == 7).findFirst().orElseThrow().zones();
        assertEquals(10 + 30, z7.get(0).seconds(), 0.001); // Z1: 首段10 + 末点30
        assertEquals(30 + 30, z7.get(6).seconds(), 0.001); // Z7: 10-40 计30，40-200 封顶30
        assertEquals(100.0, z7.stream().mapToDouble(Zone::percent).sum(), 0.001);
        assertTrue(r.excludedSeconds() >= 130);
        assertEquals(r.validSeconds(), z7.stream().mapToDouble(Zone::seconds).sum(), 0.001);
    }

    @Test void distributionExcludesPause() {
        var base = calc(new Params(null, 192, null, null));
        var samples = List.of(at(0, 140), at(10, 140), at(20, 140));
        var pauses = List.of(new Pause(Instant.ofEpochSecond(0), Instant.ofEpochSecond(10)));
        var r = HeartRateZoneEngine.withDistribution(base, samples, pauses);
        var z7 = r.sets().stream().filter(s -> s.zoneCount() == 7).findFirst().orElseThrow().zones();
        // 首段10s全暂停扣除，次段10s + 末点10s = 20
        assertEquals(20, z7.get(0).seconds(), 0.001);
    }

    @Test void invalidParamsIgnored() {
        // 静息>=最大、阈值>最大视为无效，降级到 HRMAX
        assertEquals(Model.HRMAX, calc(new Params(null, 180, 190, 200)).model());
    }
}
