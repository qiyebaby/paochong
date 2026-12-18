package com.running.studio.integration.huawei;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;

class HuaweiDetailTest {
    @Test void reconstructCadenceAndLaps() throws Exception {
        var json = new ObjectMapper();
        long start = 1797506100000L;
        List<com.fasterxml.jackson.databind.JsonNode> records = new ArrayList<>();
        for (int i = 0; i < 44; i++) {
            records.add(json.readTree("{\"startTime\":" + (start + i * 60000L)
                + ",\"endTime\":" + (start + (i + 1) * 60000L)
                + ",\"sportType\":4,\"sportBasicInfos\":[{\"distance\":140,\"steps\":174,\"calorie\":8500,\"duration\":1}]}"));
        }
        var sessions = HuaweiClient.reconstruct(records);
        assertEquals(1, sessions.size());
        var s = sessions.get(0);
        assertEquals(6160, s.distanceM());
        assertEquals(174, s.cadence());
        var hr = new ArrayList<HuaweiClient.HrPoint>();
        for (int i = 0; i < 44; i++) hr.add(new HuaweiClient.HrPoint(start + i * 60000L, 150 + i % 20));
        s = HuaweiClient.withHeartRates(s, hr);
        assertNotNull(s.avgHr()); assertEquals(169, s.maxHr());
        var samples = HuaweiDetailService.buildSamples(s);
        assertEquals(44, samples.size());
        assertNotNull(samples.get(10).heartRate());
        var laps = HuaweiDetailService.buildLaps(s, samples);
        assertEquals(6, laps.size());
        assertTrue(laps.get(0).distanceM() >= 1000);
        assertNotNull(laps.get(0).avgHeartRate());
    }
    @Test void collectHeartRatesTolerant() throws Exception {
        var json = new ObjectMapper();
        var node = json.readTree("{\"data\":{\"7\":[{\"startTime\":1797506100000,\"samplePoints\":[{\"time\":1797506160000,\"heartRate\":162}]}]}}");
        var out = new TreeMap<Long, Integer>();
        HuaweiClient.collectHeartRates(node.path("data"), out, 0);
        assertEquals(162, out.get(1797506160000L));
    }
}
