package com.running.studio.system.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.config.StudioProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipInputStream;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

@Service
public class DatabaseRecoveryService {
    private final StudioProperties properties;
    private final ObjectMapper mapper;
    private final Environment environment;
    public DatabaseRecoveryService(StudioProperties properties, ObjectMapper mapper, Environment environment) { this.properties = properties; this.mapper = mapper; this.environment = environment; }
    public Path verify(Path backup) throws IOException, SQLException {
        Path root = properties.dataDirectory().resolve("backups").toAbsolutePath().normalize();
        backup = backup.toAbsolutePath().normalize();
        if (!backup.startsWith(root) || backup.equals(root)) throw new IllegalArgumentException("Backup must be inside the configured backup directory");
        Map<String, Object> manifest = mapper.readValue(backup.resolve("manifest.json").toFile(), new TypeReference<>() {});
        Path zip = backup.resolve("database.zip");
        if (!DatabaseBackupService.sha256(zip).equals(manifest.get("sha256"))) throw new IOException("Backup checksum mismatch");
        int version=((Number)manifest.get("schemaVersion")).intValue();
        if(version<1||version>17)throw new IOException("Unsupported backup schema version");
        Path destination = properties.dataDirectory().resolve("restore/" + UUID.randomUUID()).toAbsolutePath().normalize();
        Files.createDirectories(destination);
        try (var entries = new ZipInputStream(Files.newInputStream(zip))) {
            java.util.zip.ZipEntry entry; long bytes = 0;
            while ((entry = entries.getNextEntry()) != null) {
                Path target = destination.resolve(entry.getName()).normalize();
                if (!target.startsWith(destination) || entry.isDirectory() || !target.getFileName().toString().endsWith(".mv.db")) throw new IOException("Unsafe backup entry");
                if (!target.getFileName().toString().equals("ai_running_studio.mv.db")) throw new IOException("Unexpected database filename");
                try (var out = Files.newOutputStream(target, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                    byte[] buffer = new byte[65536]; int count;
                    while ((count = entries.read(buffer)) >= 0) { bytes += count; if (bytes > 2L * 1024 * 1024 * 1024) throw new IOException("Backup exceeds restore limit"); out.write(buffer, 0, count); }
                }
            }
        }
        Path database = destination.resolve("ai_running_studio");
        String url = "jdbc:h2:file:" + database.toString().replace('\\', '/') + ";IFEXISTS=TRUE;DB_CLOSE_ON_EXIT=FALSE";
        try (var connection = DriverManager.getConnection(url, environment.getRequiredProperty("spring.datasource.username"), environment.getRequiredProperty("spring.datasource.password")); var statement = connection.createStatement()) {
            if (!connection.getMetaData().getDatabaseProductVersion().equals(manifest.get("databaseVersion"))) throw new IOException("H2 version mismatch");
            try (var rows = statement.executeQuery("SELECT COUNT(*) FROM sys_setting")) {
                rows.next(); if (rows.getInt(1) != ((Number) manifest.get("settingCount")).intValue()) throw new IOException("Restored setting count mismatch");
            }
            try (var rows = statement.executeQuery("SELECT setting_value FROM sys_setting WHERE setting_key='schema.version'")) {
                if (!rows.next() || !String.valueOf(version).equals(rows.getString(1))) throw new IOException("Restored schema not valid");
            }
            if(manifest.get("tableCounts") instanceof Map<?,?> counts){
                for(var entry:counts.entrySet()){
                    String table=entry.getKey().toString();if(!List.of("sys_user","sys_setting","user_device_config","device_authorization","provider_sync_log","running_activity","coros_login_session","coros_data_snapshot","coros_sync_state","coros_activity_detail","sys_role_permission","sys_user_permission","sys_platform","sys_admin_audit","running_activity_route","user_profile","user_profile_sync").contains(table))throw new IOException("Unknown backup table");
                    try(var rows=statement.executeQuery("SELECT COUNT(*) FROM "+table)){rows.next();if(rows.getLong(1)!=((Number)entry.getValue()).longValue())throw new IOException("Restored table count mismatch");}
                }
            }
        }
        return destination;
    }
}
