package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.system.service.DatabaseBackupService;
import com.running.studio.system.service.DatabaseRecoveryService;
import java.io.IOException;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BackupIntegrationTest {
    @Test
    void onlineSnapshotRestoresInIsolationAndRejectsCorruption() throws Exception {
        var directory = TestDatabase.directory();
        try (var context = TestDatabase.open(directory, UUID.randomUUID().toString())) {
            var backup = context.getBean(DatabaseBackupService.class).createSnapshot();
            var recovery = context.getBean(DatabaseRecoveryService.class);
            var restored = recovery.verify(backup);
            assertTrue(Files.exists(restored.resolve("ai_running_studio.mv.db")));
            assertNotEquals(directory.resolve("h2"), restored);
            Files.write(backup.resolve("database.zip"), new byte[]{0, 1, 2});
            assertThrows(IOException.class, () -> recovery.verify(backup));
            assertThrows(IllegalArgumentException.class, () -> recovery.verify(directory));
        }
    }
}
