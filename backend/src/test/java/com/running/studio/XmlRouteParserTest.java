package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.activity.route.XmlRouteParser;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class XmlRouteParserTest {
    private final XmlRouteParser parser = new XmlRouteParser();

    @Test void parsesTcxLapsHeartRateCadencePowerAndCalories() {
        String tcx = """
            <?xml version="1.0"?>
            <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"
                xmlns:ns3="http://www.garmin.com/xmlschemas/ActivityExtension/v2">
            <Activities><Activity Sport="Running"><Id>2026-12-10T23:30:00Z</Id>
            <Lap StartTime="2026-12-10T23:30:00Z"><TotalTimeSeconds>600</TotalTimeSeconds>
            <DistanceMeters>1800</DistanceMeters><Calories>120</Calories>
            <AverageHeartRateBpm><Value>150</Value></AverageHeartRateBpm>
            <MaximumHeartRateBpm><Value>165</Value></MaximumHeartRateBpm><Cadence>88</Cadence>
            <Track>
            <Trackpoint><Time>2026-12-10T23:30:00Z</Time><Position><LatitudeDegrees>31.2304</LatitudeDegrees>
            <LongitudeDegrees>121.4737</LongitudeDegrees></Position><AltitudeMeters>10</AltitudeMeters>
            <DistanceMeters>0</DistanceMeters><HeartRateBpm><Value>140</Value></HeartRateBpm><Cadence>86</Cadence>
            <Extensions><ns3:TPX><ns3:Speed>3.0</ns3:Speed><ns3:Watts>250</ns3:Watts></ns3:TPX></Extensions></Trackpoint>
            <Trackpoint><Time>2026-12-10T23:40:00Z</Time><Position><LatitudeDegrees>31.2401</LatitudeDegrees>
            <LongitudeDegrees>121.4889</LongitudeDegrees></Position><AltitudeMeters>18</AltitudeMeters>
            <DistanceMeters>1800</DistanceMeters><HeartRateBpm><Value>165</Value></HeartRateBpm><Cadence>90</Cadence></Trackpoint>
            </Track></Lap></Activity></Activities></TrainingCenterDatabase>
            """;
        var route = parser.parseTcx(tcx.getBytes(StandardCharsets.UTF_8));
        assertEquals(2, route.pointCount());
        assertEquals(1800.0, route.summary().get("distanceM"));
        assertEquals(600.0, route.summary().get("durationS"));
        assertEquals(120.0, route.summary().get("calories"));
        assertEquals(150.0, route.summary().get("averageHeartRate"));
        assertEquals(165.0, route.summary().get("maxHeartRate"));
        assertEquals(176.0, route.summary().get("averageCadence"));
        assertEquals(1, route.laps().size());
        assertEquals(1800.0, route.laps().get(0).distanceM());
        assertEquals(250, route.samples().get(0).powerW());
    }

    @Test void splitsMultiActivityTcxIntoSeparateRoutes() {
        String activity = "<Activity Sport=\"Running\"><Lap StartTime=\"%s\">"
            + "<TotalTimeSeconds>600</TotalTimeSeconds><DistanceMeters>2000</DistanceMeters><Track>"
            + "<Trackpoint><Time>%s</Time><Position><LatitudeDegrees>31.23</LatitudeDegrees>"
            + "<LongitudeDegrees>121.47</LongitudeDegrees></Position><DistanceMeters>0</DistanceMeters></Trackpoint>"
            + "<Trackpoint><Time>%s</Time><Position><LatitudeDegrees>31.24</LatitudeDegrees>"
            + "<LongitudeDegrees>121.48</LongitudeDegrees></Position><DistanceMeters>2000</DistanceMeters></Trackpoint>"
            + "</Track></Lap></Activity>";
        String tcx = "<TrainingCenterDatabase><Activities>"
            + activity.formatted("2026-12-10T00:00:00Z", "2026-12-10T00:00:00Z", "2026-12-10T00:10:00Z")
            + activity.formatted("2026-12-11T00:00:00Z", "2026-12-11T00:00:00Z", "2026-12-11T00:10:00Z")
            + "</Activities></TrainingCenterDatabase>";
        var routes = parser.parseTcxActivities(tcx.getBytes(StandardCharsets.UTF_8));
        assertEquals(2, routes.size());
        assertEquals(2000.0, routes.get(0).summary().get("distanceM"));
        assertEquals(2000.0, routes.get(1).summary().get("distanceM"));
        assertNotEquals(routes.get(0).startedAt(), routes.get(1).startedAt());
    }

    @Test void parsesGpxWithExtensionHeartRateAndKilometreLaps() {
        StringBuilder points = new StringBuilder();
        for (int i = 0; i <= 20; i++) {
            points.append("<trkpt lat=\"").append(31.2304 + i * 0.0009)
                .append("\" lon=\"121.4737\"><ele>").append(10 + i)
                .append("</ele><time>2026-12-11T10:").append(String.format("%02d", i))
                .append(":00Z</time><extensions><gpxtpx:TrackPointExtension><gpxtpx:hr>")
                .append(140 + i).append("</gpxtpx:hr></gpxtpx:TrackPointExtension></extensions></trkpt>");
        }
        String gpx = "<?xml version=\"1.0\"?><gpx version=\"1.1\" xmlns=\"http://www.topografix.com/GPX/1/1\" "
            + "xmlns:gpxtpx=\"http://www.garmin.com/xmlschemas/TrackPointExtension/v1\">"
            + "<trk><type>running</type><trkseg>" + points + "</trkseg></trk></gpx>";
        var route = parser.parseGpx(gpx.getBytes(StandardCharsets.UTF_8));
        assertEquals(21, route.pointCount());
        assertTrue(route.summary().get("distanceM") > 1900 && route.summary().get("distanceM") < 2100);
        assertEquals(1200.0, route.summary().get("durationS"));
        assertEquals(160.0, route.summary().get("maxHeartRate"));
        assertTrue(route.summary().get("totalAscent") >= 19);
        assertFalse(route.laps().isEmpty());
    }

    @Test void gpxWithoutHeartRateStillParses() {
        String gpx = """
            <gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>
            <trkpt lat="31.2304" lon="121.4737"><time>2026-12-11T10:00:00Z</time></trkpt>
            <trkpt lat="31.2394" lon="121.4737"><time>2026-12-11T10:05:00Z</time></trkpt>
            </trkseg></trk></gpx>
            """;
        var route = parser.parseGpx(gpx.getBytes(StandardCharsets.UTF_8));
        assertEquals(2, route.pointCount());
        assertNull(route.summary().get("averageHeartRate"));
    }

    @Test void rejectsDoctypeEntities() {
        String gpx = """
            <?xml version="1.0"?><!DOCTYPE gpx [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <gpx><trk><trkseg><trkpt lat="31.2" lon="121.4"><time>2026-12-11T10:00:00Z</time></trkpt>
            </trkseg></trk></gpx>
            """;
        assertThrows(IllegalArgumentException.class,
            () -> parser.parseGpx(gpx.getBytes(StandardCharsets.UTF_8)));
    }

    @Test void parsesMiFitnessGpxWithoutEleOrHeartRateUsingExtensionTotals() {
        // Mi Fitness GPX 1.0 shape: name/desc at root, totals in trk/extensions,
        // trkpt with only lat/lon/time. GPS points below span ~2km by haversine
        // while totalDistance declares 1500m; the declared total must win and
        // the cumulative curve must be scaled to it.
        StringBuilder points = new StringBuilder();
        for (int i = 0; i <= 20; i++) {
            points.append("<trkpt lat=\"").append(22.6544 + i * 0.0009)
                .append("\" lon=\"114.1285\"><time>2026-08-06T20:")
                .append(String.format("%02d", 20 + i)).append(":33.000Z</time></trkpt>");
        }
        String gpx = "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>"
            + "<gpx version=\"1.0\" xmlns=\"http://www.topografix.com/GPX/1/1\">"
            + "<name>20260806户外跑步</name><desc>Export from Mi Fitness</desc>"
            + "<trk><extensions><totalDistance>1500</totalDistance>"
            + "<cumulativeClimb>12.5</cumulativeClimb><cumulativeDecrease>11.0</cumulativeDecrease>"
            + "</extensions><trkseg>" + points + "</trkseg></trk></gpx>";
        var route = parser.parseGpx(gpx.getBytes(StandardCharsets.UTF_8));
        assertEquals(21, route.pointCount());
        assertEquals(1500.0, route.summary().get("distanceM"));
        assertEquals(12.5, route.summary().get("totalAscent"));
        assertEquals(11.0, route.summary().get("totalDescentM"));
        assertEquals(1.0, route.summary().get("sport"));
        assertNull(route.summary().get("averageHeartRate"));
        double lastSample = route.samples().get(route.samples().size() - 1).distanceM();
        assertEquals(1500.0, lastSample, 0.01);
        assertFalse(route.laps().isEmpty());
    }

    @Test void parsesMiFitnessTcxSummaryOnlyHeartRateAndSteps() {
        // Mi Fitness TCX shape: Sport="", creator="Mi Fitness", one whole-activity
        // Lap with flat HeartRateBpm/Steps/AverageSpeed, Activity-level Calories,
        // trackpoints with only Time+Position (no HR/cadence/altitude/distance).
        StringBuilder points = new StringBuilder();
        for (int i = 0; i <= 40; i++) {
            points.append("<Trackpoint><Time>2026-07-27T19:").append(String.format("%02d:%02d", 49 + i / 60, i % 60))
                .append(".000Z</Time><Position><LatitudeDegrees>").append(22.6544 - i * 0.00227)
                .append("</LatitudeDegrees><LongitudeDegrees>114.1286</LongitudeDegrees></Position></Trackpoint>");
        }
        String tcx = "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>"
            + "<TrainingCenterDatabase creator=\"Mi Fitness\" version=\"1.0\" "
            + "xmlns=\"http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2\">"
            + "<Activities><Activity Sport=\"\"><Id>2026-07-27T19:49:33.000Z</Id><Calories>718</Calories>"
            + "<Lap><TotalTimeSeconds>4293</TotalTimeSeconds><DistanceMeters>10026</DistanceMeters>"
            + "<Calories>597</Calories><HeartRateBpm>154</HeartRateBpm>"
            + "<AverageSpeed>8.407547</AverageSpeed><Steps>11600</Steps><Track>"
            + points + "</Track></Lap></Activity></Activities></TrainingCenterDatabase>";
        var route = parser.parseTcx(tcx.getBytes(StandardCharsets.UTF_8));
        assertEquals(10026.0, route.summary().get("distanceM"));
        assertEquals(4293.0, route.summary().get("durationS"));
        assertEquals(597.0, route.summary().get("calories")); // lap active calories, not Activity total
        assertEquals(154.0, route.summary().get("averageHeartRate"));
        assertEquals(162.0, route.summary().get("averageCadence")); // 11600 steps / 71.55 min
        assertEquals(10026.0 / 11600, route.summary().get("averageStrideLengthM"), 0.001);
        assertEquals(575.0, route.summary().get("manufacturer"));
        assertNull(route.summary().get("totalAscent")); // no altitude in file: missing, not 0
        assertNull(route.summary().get("maxHeartRate"));
        // Single whole-activity lap must become per-kilometre splits.
        assertTrue(route.laps().size() >= 2, "expected kilometre laps, got " + route.laps().size());
        double lastSample = route.samples().get(route.samples().size() - 1).distanceM();
        assertEquals(10026.0, lastSample, 1.0); // cumulative scaled to declared distance
    }

    @Test void miFitnessGpxZeroClimbWithoutAltitudeIsMissingNotZero() {
        String gpx = "<gpx version=\"1.0\" xmlns=\"http://www.topografix.com/GPX/1/1\">"
            + "<name>20260806</name><desc>Export from Mi Fitness</desc><trk><extensions>"
            + "<totalDistance>10010</totalDistance><cumulativeClimb>0.0</cumulativeClimb>"
            + "<cumulativeDecrease>0.0</cumulativeDecrease></extensions><trkseg>"
            + "<trkpt lat=\"22.6544\" lon=\"114.1285\"><time>2026-08-06T20:20:33.000Z</time></trkpt>"
            + "<trkpt lat=\"22.6454\" lon=\"114.1285\"><time>2026-08-06T20:25:33.000Z</time></trkpt>"
            + "</trkseg></trk></gpx>";
        var route = parser.parseGpx(gpx.getBytes(StandardCharsets.UTF_8));
        assertNull(route.summary().get("totalAscent"));
        assertNull(route.summary().get("totalDescentM"));
    }
}
