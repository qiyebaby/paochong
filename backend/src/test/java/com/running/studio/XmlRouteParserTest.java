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
}
