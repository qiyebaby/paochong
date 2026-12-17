package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.integration.coros.CorosTrainingMapper;
import org.junit.jupiter.api.Test;

class CorosTrainingMapperTest {
    final ObjectMapper json=new ObjectMapper();final CorosTrainingMapper mapper=new CorosTrainingMapper(json);
    @Test void explicitTypesAndFocusAreNormalized()throws Exception{for(String[] sample:new String[][]{{"Base","BASE"},{"Recovery","RECOVERY"},{"Tempo","TEMPO"},{"VO2 Max","VO2MAX"}})assertEquals(sample[1],mapper.training(json.readTree("{\"trainingFocus\":\""+sample[0]+"\"}")).code());}
    @Test void readsMcpTextAndStructuredLabelsWithoutGuessing()throws Exception{assertEquals("VO2MAX",mapper.training(json.readTree("{\"content\":[{\"type\":\"text\",\"text\":\"Training Focus: VO2 Max\\nDistance: 5 km\"}]}")).code());assertEquals("RECOVERY",mapper.training(json.readTree("{\"metrics\":[{\"label\":\"Training Focus\",\"value\":\"Recovery\"}]}")).code());assertEquals("TEMPO",mapper.training(json.readTree("{\"trainingType\":{\"label\":\"Tempo\"}}")).code());}
    @Test void paceNameLapClassificationAndMeasuredVo2maxDoNotClassifyWholeRun()throws Exception{assertNull(mapper.training(json.readTree("{\"activityName\":\"Tempo\",\"pace\":250,\"vo2max\":52,\"laps\":[{\"trainingFocus\":\"Recovery\"}]}")));}
}
