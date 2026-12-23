package com.running.studio.system.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "studio.backup-enabled", havingValue = "true")
public class DatabaseBackupScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(DatabaseBackupScheduler.class);
    private final DatabaseBackupService service;
    public DatabaseBackupScheduler(DatabaseBackupService service) { this.service = service; }
    @Scheduled(cron = "${studio.backup-cron}")
    public void backup() {
        try { service.createSnapshot(); LOG.info("Daily MySQL backup completed"); }
        catch (Exception exception) { LOG.error("Daily MySQL backup failed", exception); }
    }
}
