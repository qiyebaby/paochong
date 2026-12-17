package com.running.studio;
import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.activity.dto.ActivityDtos.Write;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.system.service.DatabaseBackupService;
import com.running.studio.system.service.DatabaseRecoveryService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
class ActivityPersistenceIntegrationTest {
    @Test void recordSurvivesRestartAndSchema3BackupRestores()throws Exception{var directory=TestDatabase.directory();String password=UUID.randomUUID().toString(),id;try(var first=TestDatabase.open(directory,password)){id=first.getBean(ActivityService.class).create(1L,new Write("persistent run","OUTDOOR_RUN",Instant.parse("2020-01-01T00:00:00Z"),new BigDecimal("5000"),1500,null,null,null,null,null,null,null,null)).id();var snapshot=first.getBean(DatabaseBackupService.class).createSnapshot();var restored=first.getBean(DatabaseRecoveryService.class).verify(snapshot);assertTrue(java.nio.file.Files.exists(restored.resolve("ai_running_studio.mv.db")));}try(var second=TestDatabase.open(directory,password)){var value=second.getBean(ActivityService.class).get(1L,Long.valueOf(id));assertEquals("persistent run",value.activityName());assertEquals("MANUAL",value.providerCode());assertEquals(0,new BigDecimal("300").compareTo(value.averagePaceSeconds()));}}
}
