package com.running.studio.race;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 赛事分圈详情纯逻辑：每公里聚合（海拔/爬升/下降/坡度/配速建议），
 * 只含赛道数据；无海拔时相关列为 null（前端显「-」），不编造。
 */
class RaceSplitsLogicTest {

    /** 沿纬线向东每 100m 一个点（赤道附近 0.0009° 经度约 100m），海拔按函数给。 */
    private static List<List<Double>> track(int points, java.util.function.IntToDoubleFunction alt) {
        List<List<Double>> pts = new ArrayList<>();
        for (int i = 0; i < points; i++)
            pts.add(alt == null ? List.of(0.0, i * 0.0009)
                : List.of(0.0, i * 0.0009, alt.applyAsDouble(i)));
        return pts;
    }

    @Test void splitsPerKmWithElevation() {
        // 2.5km：海拔 10m 起，每 100m 升 1m（1% 坡）
        var splits = RaceRouteService.computeSplits(track(26, i -> 10 + i));
        assertEquals(3, splits.size());
        var first = splits.get(0);
        assertEquals(1, first.km());
        assertEquals(1.0, first.cumulativeKm(), 0.01);
        assertEquals(20.0, first.altitudeM(), 1.5);
        assertEquals(10.0, first.ascentM(), 2);
        assertEquals(0.0, first.descentM(), 0.1);
        assertEquals(1.0, first.gradePercent(), 0.2);
        assertTrue(first.paceAdviceSeconds() > 10, "1% 上坡配速建议应明显放慢: " + first.paceAdviceSeconds());
        // 末段 0.5km 单独一行，累计为实际距离
        assertEquals(2.5, splits.get(2).cumulativeKm(), 0.05);
    }

    @Test void downhillAdviceNegative() {
        var splits = RaceRouteService.computeSplits(track(21, i -> 50 - i));
        assertTrue(splits.get(0).gradePercent() < 0);
        assertTrue(splits.get(0).paceAdviceSeconds() < -10);
        assertEquals(10.0, splits.get(0).descentM(), 2);
    }

    @Test void noElevationColumnsNull() {
        var splits = RaceRouteService.computeSplits(track(21, null));
        assertEquals(2, splits.size());
        assertNull(splits.get(0).altitudeM());
        assertNull(splits.get(0).ascentM());
        assertNull(splits.get(0).gradePercent());
        assertNull(splits.get(0).paceAdviceSeconds());
        assertTrue(RaceRouteService.elevationProfile(track(21, null)).isEmpty());
    }

    @Test void profileAndAdviceScale() {
        var profile = RaceRouteService.elevationProfile(track(101, i -> 10 + i * 0.5));
        assertFalse(profile.isEmpty());
        assertEquals(0.0, profile.get(0).get(0), 0.01);
        assertTrue(profile.get(profile.size() - 1).get(0) > 9.5);
        // Minetti 基准 5'00"/km：平地 0，+1% 约 +16s，-1% 约 -16s，+0.2% 约 +3s
        assertEquals(0, RaceRouteService.paceAdviceSeconds(0));
        assertEquals(16, RaceRouteService.paceAdviceSeconds(0.01), 2);
        assertEquals(-16, RaceRouteService.paceAdviceSeconds(-0.01), 2);
        assertEquals(3, RaceRouteService.paceAdviceSeconds(0.002), 1);
    }

    @Test void cleanPointsKeepsAltitude() {
        var cleaned = RaceRouteService.cleanPoints(List.of(
            List.of(22.14, 113.54, 11.04), List.of(22.141, 113.541), List.of(22.142, 113.542, 8.0)));
        assertEquals(3, cleaned.get(0).size());
        assertEquals(11.0, cleaned.get(0).get(2), 0.01);
        assertEquals(2, cleaned.get(1).size());
    }

    @Test void parseOfficialKmlAndGpxTrack() {
        StringBuilder coords = new StringBuilder();
        for (int i = 0; i < 30; i++) coords.append(i * 0.0009).append(",0,").append(10 + i).append(' ');
        String kml = "<?xml version=\"1.0\"?><kml><Placemark><LineString><coordinates>"
            + coords + "</coordinates></LineString></Placemark></kml>";
        var pts = RaceRouteService.parseTrackBytes("https://example.com/route.kml",
            kml.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(30, pts.size());
        assertEquals(0.0, pts.get(0).get(0), 1e-9); // lat 在前
        assertTrue(RaceRouteService.trackDistanceM(pts) > 2800);
        StringBuilder trk = new StringBuilder("<?xml version=\"1.0\"?><gpx><trk><trkseg>");
        for (int i = 0; i < 30; i++)
            trk.append("<trkpt lat=\"0\" lon=\"").append(i * 0.0009).append("\"><ele>").append(10 + i).append("</ele></trkpt>");
        trk.append("</trkseg></trk></gpx>");
        var gpx = RaceRouteService.parseTrackBytes("https://example.com/route.gpx",
            trk.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(30, gpx.size());
        assertThrows(Exception.class, () -> RaceRouteService.parseTrackBytes(
            "https://example.com/route.html", "<html></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
}
