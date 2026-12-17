package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.integration.coros.CorosSportRecordParser;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CorosSportRecordParserTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static String row(int index,String id){return index+". Outdoor Run — 2026-01-01\n   Time Window: startTimestamp=1767225600 | endTimestamp=1767228030\n   Duration: 40:00 | Distance: 8.50 km\n   Average Pace: 4:42 /km | Avg HR: 155 bpm | Calories: 480 kcal\n   LabelId: "+id+" | SportType: 100\n";}
    static String response(String text)throws Exception{return JSON.writeValueAsString(Map.of("content",List.of(Map.of("type","text","text",JSON.writeValueAsString(text))),"isError",false));}
    static String valid()throws Exception{return response("Sport Records — 2026-01-01 to 2026-01-01 (1 records)\n"+row(1,"1234567890123456789"));}
    CorosSportRecordParser parser=new CorosSportRecordParser(JSON);
    @Test void decodesJsonEncodedTextAndUsesStableIdUtcAndUnits()throws Exception{var result=parser.parse(valid());assertEquals(1,result.records().size());assertTrue(result.issues().isEmpty());var record=result.records().get(0);assertEquals("1234567890123456789",record.externalActivityId());assertEquals(new BigDecimal("8500.00"),record.distanceM());assertEquals(2400,record.durationS());assertEquals(155,record.averageHeartRate());assertEquals(new BigDecimal("480"),record.calories());assertEquals("2026-01-01T00:00:00Z",record.startTime().toString());assertNull(record.averageCadence());}
    @Test void doesNotTreatDisplayNumberOrDateAsMissingIdOrTimestamp()throws Exception{var result=parser.parse(response("Sport Records — 2026-01-01 to 2026-01-01 (1 records)\n1. Outdoor Run — 2026-01-01\nDuration: 40:00 | Distance: 8.50 km\n"));assertTrue(result.records().isEmpty());assertEquals(1,result.issues().size());}
    @Test void countMismatchAndUnknownLayoutCannotSilentlyImport()throws Exception{assertTrue(parser.parse(response("Sport Records (2 records)\n"+row(1,"1"))).records().isEmpty());assertTrue(parser.parse("{\"content\":[{\"type\":\"text\",\"text\":\"Sport(9807)\"}]}" ).records().isEmpty());}
    @Test void explicitSportNamesAndNativeCodesAreKeptWithoutGuessingEnumValues()throws Exception{var result=parser.parse(response("Sport Records (2 records)\n"+row(1,"1")+row(2,"2").replace("Outdoor Run","Indoor Run").replace("SportType: 100","SportType: 101")));assertEquals(2,result.records().size());assertTrue(result.issues().isEmpty());assertEquals("INDOOR_RUN",result.records().get(1).sportType());assertEquals(101,result.records().get(1).nativeSportType());}
    @Test void missingOptionalMetricsRemainNullAndZeroRecordListIsEmpty()throws Exception{var result=parser.parse(response("Sport Records (1 records)\n"+row(1,"1").replace(" | Avg HR: 155 bpm | Calories: 480 kcal","")));assertNull(result.records().get(0).averageHeartRate());assertNull(result.records().get(0).calories());var empty=parser.parse(response("Sport Records (0 records)"));assertTrue(empty.records().isEmpty());assertTrue(empty.issues().isEmpty());}
}
