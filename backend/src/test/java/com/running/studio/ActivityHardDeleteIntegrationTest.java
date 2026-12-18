package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.common.ApiException;
import com.running.studio.device.dto.DeviceDtos;
import com.running.studio.device.service.DeviceService;
import com.running.studio.integration.coros.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class ActivityHardDeleteIntegrationTest {
    @Test void deletionRemovesRowLinkedCachesAndFilesAndFreshSyncCreatesNewId()throws Exception{
        Path data=TestDatabase.directory();
        try(var app=TestDatabase.open(data,"hard-delete-test")){
            var jdbc=app.getBean(JdbcTemplate.class);var service=app.getBean(ActivityService.class);var writer=app.getBean(CorosActivityWriter.class);
            long device=Long.parseLong(app.getBean(DeviceService.class).create(1L,new DeviceDtos.Create("COROS","hard delete fixture",null,null,true)).id());
            var draft=new CorosActivityWriter.Draft("fresh-source","OUTDOOR_RUN","fixture",Instant.parse("2026-01-01T00:00:00Z"),new BigDecimal("8190"),2916,141,161,180,new BigDecimal("41"),new BigDecimal("603"),100);
            long id=Long.parseLong(writer.write(1L,device,List.of(draft)).createdIds().get(0));
            jdbc.update("INSERT INTO coros_activity_detail(activity_id,user_id,device_config_id,payload_json,status,fetched_at) VALUES(?,1,?,'{}','COMPLETE',CURRENT_TIMESTAMP)",id,device);
            jdbc.update("INSERT INTO running_activity_route(activity_id,user_id,status,payload_json) VALUES(?,1,'AVAILABLE','{}')",id);
            jdbc.update("INSERT INTO coros_data_snapshot(id,user_id,device_config_id,tool_name,arguments_json,response_json,mapping_status,captured_at) VALUES('delete-target',1,?,'getActivityDetail','{\"labelId\":\"fresh-source\"}','{}','RAW_CAPTURED',CURRENT_TIMESTAMP)",device);
            Path directory=data.resolve("activity-routes/1");Files.createDirectories(directory);
            for(String suffix:List.of(".fit",".samples.json",".json"))Files.writeString(directory.resolve(id+suffix),"fixture");
            assertEquals(404,assertThrows(ApiException.class,()->service.delete(2L,id,0)).getStatus());
            assertEquals(409,assertThrows(ApiException.class,()->service.delete(1L,id,99)).getStatus());
            assertTrue(Files.exists(directory.resolve(id+".fit")));
            service.delete(1L,id,0);
            for(String table:List.of("running_activity","coros_activity_detail","running_activity_route"))assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class));
            assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM coros_data_snapshot WHERE id='delete-target'",Integer.class));
            for(String suffix:List.of(".fit",".samples.json",".json"))assertFalse(Files.exists(directory.resolve(id+suffix)));
            var fresh=writer.write(1L,device,List.of(draft));assertEquals(1,fresh.created());assertNotEquals(Long.toString(id),fresh.createdIds().get(0));
            var row=service.get(1L,Long.parseLong(fresh.createdIds().get(0)));assertEquals(161,row.maxHeartRate());assertEquals(180,row.averageCadence());
        }
    }
    @Test void wholeActivityMaximumIsUsedWithoutMistakingOrdinaryLapsForTheSummary()throws Exception{
        var json=new ObjectMapper();var mapper=new CorosSummaryMapper(json);
        assertTrue(mapper.lapSummary(json.readTree("{\"source\":\"activityDetail\",\"lapGroups\":[{\"type\":2,\"laps\":[{\"maxHr\":190}]}]}")).isEmpty());
        var summary=mapper.lapSummary(json.readTree("{\"source\":\"activityDetail\",\"lapGroups\":[{\"type\":2,\"laps\":[{\"maxHr\":190}]},{\"type\":-1,\"laps\":[{\"maxHr\":161,\"avgHr\":141,\"avgCadence\":180}]}]}"));
        assertEquals(new BigDecimal("161"),summary.get("maxHeartRate"));assertEquals(new BigDecimal("180"),summary.get("averageCadence"));
        assertTrue(mapper.lapSummary(json.readTree("{\"source\":\"custom\",\"lapGroups\":[{\"type\":-1,\"laps\":[{\"maxHr\":190}]}]}")).isEmpty());
    }
}
