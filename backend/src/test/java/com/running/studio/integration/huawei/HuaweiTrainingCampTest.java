package com.running.studio.integration.huawei;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class HuaweiTrainingCampTest {
    @Test void parseHeadersText() {
        var cred = HuaweiTrainingCampClient.parseHeaders(
            "Accept: application/json\nAuthorization: Bearer abc.def\nx-client-id: client-1\nx-version: 1.0\nCookie: a=b");
        assertEquals("Bearer abc.def", cred.authorization());
        assertEquals("client-1", cred.clientId());
        assertNull(HuaweiTrainingCampClient.parseHeaders("hello").authorization());
    }

    @Test void parseRecordAndDetailWithGps() throws Exception {
        var json = new ObjectMapper();
        long start = 1797506100000L;
        var records = HuaweiTrainingCampClient.parseRecords(json.readTree("""
            [{"activityId":"a1","activityType":56,"startTime":%d,"endTime":%d,"activeTime":1800000,
              "activitySummary":{"dataSummary":{
                "com.huawei.continuous.distance.total":{"value":[{"fieldName":"distance","floatValue":5000.0}]},
                "com.huawei.continuous.heart_rate.statistics":{"value":[
                  {"fieldName":"averageHeartRate","floatValue":150.0},{"fieldName":"maxHeartRate","floatValue":172.0}]},
                "com.huawei.continuous.altitude.statistics":{"value":[{"fieldName":"ascent_total","floatValue":42.0}]},
                "com.huawei.continuous.steps.total":{"value":[{"fieldName":"steps","integerValue":5200}]}},
              "performanceSummary":{"vo2Max":48.5},"paceSummary":{"avgPace":360.0}}}]"""
            .formatted(start, start + 1_800_000)));
        assertEquals(1, records.size());
        var r = records.get(0);
        assertEquals(5000.0, r.distanceM()); assertEquals(150, r.avgHr()); assertEquals(1800, r.activeSeconds());
        var detail = HuaweiTrainingCampClient.parseDetail(json.readTree("""
            [{"id":"a1","details":[
              {"samplePoints":[{"startTime":%d,"dataTypeName":"com.huawei.instantaneous.location.sample",
                "value":[{"fieldName":"latitude","floatValue":30.0},{"fieldName":"longitude","floatValue":120.0},
                         {"fieldName":"altitude","floatValue":12.0}]}]},
              {"samplePoints":[{"startTime":%d,"dataTypeName":"com.huawei.instantaneous.exercise_heart_rate",
                "value":[{"fieldName":"bpm","floatValue":151.0}]}]}]}]"""
            .formatted(start * 1_000_000, start * 1_000_000)));
        assertEquals(1, detail.get("com.huawei.instantaneous.location.sample").size());
        assertEquals(120.0, detail.get("com.huawei.instantaneous.location.sample").get(0).values().get("longitude"));
        assertEquals(start, detail.get("com.huawei.instantaneous.exercise_heart_rate").get(0).timeMs());
    }
}
