package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.route.*;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.common.ApiException;
import com.running.studio.device.dto.DeviceDtos;
import com.running.studio.device.service.DeviceService;
import com.running.studio.integration.coros.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

class CorosLocalBackfillTest {
    static final Path DIRECTORY=TestDatabase.directory();
    static ConfigurableApplicationContext context;
    JdbcTemplate jdbc;DeviceService devices;CorosRepository snapshots;CorosLocalBackfill migration;ObjectMapper json;
    @BeforeAll static void open(){context=TestDatabase.open(DIRECTORY,"isolated-local-backfill");}
    @AfterAll static void close(){context.close();}
    @BeforeEach void clean(){
        jdbc=context.getBean(JdbcTemplate.class);devices=context.getBean(DeviceService.class);snapshots=context.getBean(CorosRepository.class);migration=context.getBean(CorosLocalBackfill.class);json=context.getBean(ObjectMapper.class);
        for(String table:List.of("running_activity","coros_data_snapshot","coros_login_session","coros_sync_state","provider_sync_log","device_authorization","user_device_config"))jdbc.update("DELETE FROM "+table);
        jdbc.update("DELETE FROM sys_setting WHERE setting_key='coros.local-backfill.v1'");
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 2,'other-runner','other' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=2)");
    }
    long device(long user){return Long.parseLong(devices.create(user,new DeviceDtos.Create("COROS","isolated fixture",null,null,true)).id());}
    void record(long id,long user,Long device,String external){jdbc.update("INSERT INTO running_activity(id,user_id,provider_code,external_activity_id,sport_type,activity_name,start_time,device_config_id,created_at,updated_at) VALUES(?,?,'COROS',?,'OUTDOOR_RUN','Tempo name must not classify this run',TIMESTAMP '2026-01-01 00:00:00',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",id,user,external,device);}
    void snapshot(long user,long device)throws Exception{snapshots.snapshot(UUID.randomUUID().toString(),user,device,"querySportRecords","{}",CorosSportRecordParserTest.valid());}
    @Test void bindsOnlyTheOwnerAndMigratesCachedLabelsAndRoutesIdempotently()throws Exception{
        long device=device(1);record(1001,1,null,"1234567890123456789");record(1002,2,null,"1234567890123456789");snapshot(1,device);
        var raw=json.createObjectNode();raw.putObject("getActivityDetail").put("status","AVAILABLE").putObject("result").putObject("structuredContent").put("trainingFocus","VO2 Max");
        context.getBean(CorosSyncRepository.class).detail(1L,device,1001L,raw,"COMPLETE",Instant.now(),false);
        Path directory=DIRECTORY.resolve("activity-routes/1");Files.createDirectories(directory);
        var legacy=new ActivityRouteService.View("AVAILABLE","legacy","WGS84",List.of(List.of(new FitRouteParser.Point(31,121),new FitRouteParser.Point(31.1,121.1))),2,Instant.now(),null);
        Files.write(directory.resolve("1001.json"),json.writeValueAsBytes(legacy));
        var result=migration.run();assertEquals(1,result.bound());assertEquals(1,result.unresolved());
        var saved=context.getBean(ActivityService.class).get(1L,1001L);assertEquals("VO2MAX",saved.trainingCode());assertEquals("最大摄氧量训练",saved.trainingLabel());assertTrue(saved.gpsAvailable());
        assertEquals(device,jdbc.queryForObject("SELECT device_config_id FROM running_activity WHERE id=1001",Long.class));assertEquals(100,jdbc.queryForObject("SELECT external_sport_type FROM running_activity WHERE id=1001",Integer.class));assertNull(jdbc.queryForObject("SELECT device_config_id FROM running_activity WHERE id=1002",Long.class));
        int version=saved.version();assertEquals(0,migration.run().bound());assertEquals(version,context.getBean(ActivityService.class).get(1L,1001L).version());assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity",Integer.class));assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity_route",Integer.class));
        try(var paths=Files.list(DIRECTORY.resolve("backups"))){assertTrue(paths.findAny().isPresent());}
    }
    @Test void ambiguousDeviceEvidenceIsNotAssigned()throws Exception{long first=device(1),second=device(1);record(2001,1,null,"1234567890123456789");snapshot(1,first);snapshot(1,second);var result=migration.run();assertEquals(0,result.bound());assertEquals(1,result.unresolved());assertNull(jdbc.queryForObject("SELECT device_config_id FROM running_activity WHERE id=2001",Long.class));}
    @Test void existingDeviceAssociationIsNeverReplaced()throws Exception{long first=device(1),second=device(1);record(3001,1,first,"1234567890123456789");snapshot(1,second);assertEquals(0,migration.run().bound());assertEquals(first,jdbc.queryForObject("SELECT device_config_id FROM running_activity WHERE id=3001",Long.class));}
    @Test void readingAPendingRouteDoesNotParseLocalFilesOrCreateData()throws Exception{record(4001,1,null,"pending");Path directory=DIRECTORY.resolve("activity-routes/1");Files.createDirectories(directory);Files.writeString(directory.resolve("4001.fit"),"invalid FIT must not be parsed by GET");var routes=context.getBean(ActivityRouteService.class);assertEquals("NOT_FETCHED",routes.get(1L,4001L).status());assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity_route",Integer.class));assertEquals(404,assertThrows(ApiException.class,()->routes.get(2L,4001L)).getStatus());}
}
