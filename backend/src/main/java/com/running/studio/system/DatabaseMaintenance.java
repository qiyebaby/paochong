package com.running.studio.system;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.running.studio.RunningStudioApplication;
import com.running.studio.config.DataDirectoryInitializer;
import com.running.studio.system.entity.SystemSetting;
import com.running.studio.system.mapper.SystemSettingMapper;
import com.running.studio.system.service.DatabaseBackupService;
import com.running.studio.system.service.DatabaseRecoveryService;
import java.nio.file.Path;
import java.time.LocalDateTime;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

/** Offline maintenance tool. The running backend must be stopped before use. */
public class DatabaseMaintenance {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) throw new IllegalArgumentException("Use backup, verify-backup, write-probe, read-probe or clear-probe");
        try (var context = new SpringApplicationBuilder(RunningStudioApplication.class).web(WebApplicationType.NONE)
                .initializers(new DataDirectoryInitializer()).properties("studio.backup-enabled=false").run()) {
            var mapper = context.getBean(SystemSettingMapper.class);
            var query = new LambdaQueryWrapper<SystemSetting>().eq(SystemSetting::getSettingKey, "verification.persistence");
            switch (args[0]) {
                case "backup" -> System.out.println("BACKUP=" + context.getBean(DatabaseBackupService.class).createSnapshot());
                case "bind-coros" -> System.out.println("COROS_LOCAL_BACKFILL=" + context.getBean(com.running.studio.integration.coros.CorosLocalBackfill.class).run());
                case "verify-backup" -> System.out.println("RESTORE_VERIFIED=" + context.getBean(DatabaseRecoveryService.class).verify(Path.of(args[1])));
                case "write-probe" -> {
                    var item = mapper.selectOne(query); if (item == null) { item = new SystemSetting(); item.setSettingKey("verification.persistence"); }
                    item.setSettingValue(args[1]); item.setUpdatedAt(LocalDateTime.now(java.time.Clock.systemUTC()));
                    if (item.getId() == null) mapper.insert(item); else mapper.updateById(item);
                    System.out.println("PERSISTENCE_PROBE_WRITTEN");
                }
                case "read-probe" -> {
                    var item = mapper.selectOne(query);
                    if (item == null || !args[1].equals(item.getSettingValue())) throw new IllegalStateException("Persistence verification failed");
                    System.out.println("PERSISTENCE_VERIFIED");
                }
                case "clear-probe" -> { mapper.delete(query); System.out.println("PERSISTENCE_PROBE_CLEARED"); }
                default -> throw new IllegalArgumentException("Unknown maintenance operation");
            }
        }
    }
}
