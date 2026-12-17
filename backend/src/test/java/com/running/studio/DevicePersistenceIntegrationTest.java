package com.running.studio;
import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.device.dto.DeviceDtos;
import com.running.studio.device.service.DeviceService;
import com.running.studio.device.service.DeviceSyncService;
import com.running.studio.system.service.DatabaseBackupService;
import com.running.studio.system.service.DatabaseRecoveryService;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.jupiter.api.Test;
class DevicePersistenceIntegrationTest {
    @Test void configurationAndBlockedLogSurviveRestartAndBackup()throws Exception{
        var directory=TestDatabase.directory();String password=UUID.randomUUID().toString();String id;
        try(var first=TestDatabase.open(directory,password)){var devices=first.getBean(DeviceService.class);id=devices.create(1L,new DeviceDtos.Create("COROS","persisted fixture",null,null,true)).id();first.getBean(DeviceSyncService.class).check(1L,Long.valueOf(id),"READINESS_CHECK",UUID.randomUUID().toString());var backup=first.getBean(DatabaseBackupService.class).createSnapshot();var restored=first.getBean(DatabaseRecoveryService.class).verify(backup);assertTrue(Files.exists(restored.resolve("ai_running_studio.mv.db")));}
        try(var second=TestDatabase.open(directory,password)){var value=second.getBean(DeviceService.class).get(1L,Long.valueOf(id));assertEquals("persisted fixture",value.displayName());assertEquals("NOT_AUTHORIZED",value.authorizationStatus());assertNull(value.lastSuccessfulSyncAt());assertEquals(1,second.getBean(DeviceSyncService.class).list(1L,Long.valueOf(id),1,20,null,null,null).total());}
    }
}
