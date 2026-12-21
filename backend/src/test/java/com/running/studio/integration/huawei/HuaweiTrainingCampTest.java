package com.running.studio.integration.huawei;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.route.Coordinates;
import org.junit.jupiter.api.Test;

class HuaweiTrainingCampTest {
    @Test void parseHeadersText() {
        var cred = HuaweiTrainingCampClient.parseHeaders(
            "Accept: application/json\nAuthorization: Bearer abc.def\nx-client-id: client-1\nx-version: 1.0\nCookie: a=b");
        assertEquals("Bearer abc.def", cred.authorization());
        assertEquals("client-1", cred.clientId());
        assertNull(HuaweiTrainingCampClient.parseHeaders("hello").authorization());
    }

    @Test void errorBodyRejectedDespiteHttp200() throws Exception {
        var json = new ObjectMapper();
        assertThrows(HuaweiTrainingCampClient.AuthExpired.class,
            () -> HuaweiTrainingCampClient.validateBody(json.readTree("{\"code\":401,\"message\":\"token expired\"}")));
        assertThrows(HuaweiTrainingCampClient.TcError.class,
            () -> HuaweiTrainingCampClient.validateBody(json.readTree("{\"resultCode\":\"500\",\"message\":\"boom\"}")));
        HuaweiTrainingCampClient.validateBody(json.readTree("{\"code\":0,\"list\":[]}"));
        HuaweiTrainingCampClient.validateBody(json.readTree("[]"));
    }

    @Test void huaweiGcj02ConvertedBackToWgs84() {
        // 汕头海滨路一带 GCJ-02 坐标：反转 WGS84 后再正转应回到原点，且偏移量级为几百米
        double lat = 23.354, lng = 116.681;
        double[] wgs = Coordinates.gcj02ToWgs84(lat, lng);
        double[] back = Coordinates.wgs84ToGcj02(wgs[0], wgs[1]);
        assertEquals(lat, back[0], 1e-6); assertEquals(lng, back[1], 1e-6);
        double offsetM = Math.hypot((lat - wgs[0]) * 111_000, (lng - wgs[1]) * 102_000);
        assertTrue(offsetM > 100 && offsetM < 1000, "offset=" + offsetM);
        // 境外坐标不转换
        double[] hk = Coordinates.gcj02ToWgs84(22.3, 200.0);
        assertEquals(22.3, hk[0]); assertEquals(200.0, hk[1]);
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
