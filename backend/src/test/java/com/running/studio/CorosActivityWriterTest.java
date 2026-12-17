package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.common.ApiException;
import com.running.studio.config.DatabasePathInitializer;
import com.running.studio.device.dto.DeviceDtos;
import com.running.studio.device.service.DeviceService;
import com.running.studio.integration.coros.CorosActivityWriter;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;

@SpringBootTest @ActiveProfiles("test") @ContextConfiguration(initializers=DatabasePathInitializer.class)
class CorosActivityWriterTest {
    static final Path DIRECTORY=TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values){values.add("studio.data-directory",()->DIRECTORY.toString().replace('\\','/'));values.add("spring.datasource.password",()->"isolated-coros-writer");}
    @Autowired CorosActivityWriter writer;@Autowired DeviceService devices;@Autowired JdbcTemplate jdbc;@Autowired RunningActivityMapper activities;
    long device;
    @BeforeEach void fixture(){jdbc.update("DELETE FROM running_activity");jdbc.update("DELETE FROM coros_data_snapshot");jdbc.update("DELETE FROM coros_login_session");jdbc.update("DELETE FROM provider_sync_log");jdbc.update("DELETE FROM device_authorization");jdbc.update("DELETE FROM user_device_config");device=Long.parseLong(devices.create(1L,new DeviceDtos.Create("COROS","isolated fixture",null,null,true)).id());}
    CorosActivityWriter.Draft draft(String id){return new CorosActivityWriter.Draft(id,"OUTDOOR_RUN","isolated fixture",Instant.parse("2026-01-01T00:00:00Z"),new BigDecimal("5000.125"),1500,null,null,null,null,null);}
    @Test void storesCorosSourceUtcAndMissingMetricsWithoutFabrication(){var result=writer.write(1L,device,List.of(draft("stable-id")));assertEquals(1,result.created());var row=activities.selectById(Long.valueOf(result.createdIds().get(0)));assertEquals("COROS",row.getProviderCode());assertEquals("stable-id",row.getExternalActivityId());assertEquals(new BigDecimal("5000.125"),row.getDistanceM());assertEquals("2026-01-01T00:00",row.getStartTime().toString());assertNull(row.getAverageHeartRate());assertNull(row.getVo2max());assertNull(row.getTrainingLoadValue());assertNull(row.getMovingDurationS());}
    @Test void repeatedIdsDoNotOverwriteOrResurrectDeletedRecords(){var first=writer.write(1L,device,List.of(draft("id"),draft("id")));assertEquals(1,first.created());assertEquals(1,first.existing());assertEquals(0,writer.write(1L,device,List.of(draft("id"))).created());jdbc.update("UPDATE running_activity SET deleted=TRUE WHERE external_activity_id='id'");assertEquals(0,writer.write(1L,device,List.of(draft("id"))).created());assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity WHERE deleted=TRUE",Integer.class));}
    @Test void invalidBatchCannotPartiallyWrite(){var invalid=new CorosActivityWriter.Draft("","OUTDOOR_RUN","fixture",Instant.now(),null,null,null,null,null,null,null);assertThrows(ApiException.class,()->writer.write(1L,device,List.of(draft("valid"),invalid)));assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity",Integer.class));}
    @Test void anotherUserAndNonCorosDeviceCannotWrite(){assertEquals(404,assertThrows(ApiException.class,()->writer.write(2L,device,List.of(draft("id")))).getStatus());long garmin=Long.parseLong(devices.create(1L,new DeviceDtos.Create("GARMIN","fixture",null,null,true)).id());assertEquals(400,assertThrows(ApiException.class,()->writer.write(1L,garmin,List.of(draft("id")))).getStatus());assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity",Integer.class));}
    @Test void databaseFailureRollsBackEarlierInserts(){var overflow=new CorosActivityWriter.Draft("overflow","OUTDOOR_RUN","fixture",Instant.parse("2026-01-01T00:00:00Z"),new BigDecimal("10000000000000"),1,null,null,null,null,null);assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->writer.write(1L,device,List.of(draft("first"),overflow)));assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity",Integer.class));}
    @Test void normalizedRecordsPersistAcrossFileDatabaseRestart(){var directory=TestDatabase.directory();String id;try(var context=TestDatabase.open(directory,"writer-persistence")){var ds=context.getBean(DeviceService.class);long config=Long.parseLong(ds.create(1L,new DeviceDtos.Create("COROS","fixture",null,null,true)).id());id=context.getBean(CorosActivityWriter.class).write(1L,config,List.of(draft("persist-id"))).createdIds().get(0);}try(var context=TestDatabase.open(directory,"writer-persistence")){assertEquals("COROS",context.getBean(RunningActivityMapper.class).selectById(Long.valueOf(id)).getProviderCode());}}
}
