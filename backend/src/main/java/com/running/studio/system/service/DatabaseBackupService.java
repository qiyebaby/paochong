package com.running.studio.system.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.config.StudioProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.stereotype.Service;

@Service
public class DatabaseBackupService {
    private final DataSource datasource;
    private final StudioProperties properties;
    private final ObjectMapper mapper;
    public DatabaseBackupService(DataSource datasource, StudioProperties properties, ObjectMapper mapper) { this.datasource = datasource; this.properties = properties; this.mapper = mapper; }
    public synchronized Path createSnapshot() throws SQLException, IOException {
        Path directory = properties.dataDirectory().resolve("backups/" + Instant.now().toEpochMilli() + "-" + UUID.randomUUID());
        Files.createDirectories(directory);
        Path zip = directory.resolve("database.zip");
        try (Connection connection = datasource.getConnection(); var statement = connection.createStatement()) {
            statement.execute("BACKUP TO '" + zip.toString().replace("'", "''") + "'");
            int version;
            try(var rows=statement.executeQuery("SELECT setting_value FROM sys_setting WHERE setting_key='schema.version'")){rows.next();version=Integer.parseInt(rows.getString(1));}
            Map<String,Long> counts=new LinkedHashMap<>();
            for(String table:List.of("sys_user","sys_setting","user_device_config","device_authorization","provider_sync_log","running_activity","coros_login_session","coros_data_snapshot","coros_sync_state","coros_activity_detail","sys_role_permission","sys_user_permission","sys_platform","sys_admin_audit","running_activity_route","user_profile","user_profile_sync")){
                try(var rows=statement.executeQuery("SELECT COUNT(*) FROM "+table)){rows.next();counts.put(table,rows.getLong(1));}
            }
            Map<String,Object> manifest=new LinkedHashMap<>();
            manifest.put("databaseEngine","H2");manifest.put("databaseVersion",connection.getMetaData().getDatabaseProductVersion());manifest.put("schemaVersion",version);
            manifest.put("createdAt",Instant.now().toString());manifest.put("file","database.zip");manifest.put("sha256",sha256(zip));manifest.put("settingCount",counts.get("sys_setting"));manifest.put("tableCounts",counts);manifest.put("originalFiles",List.of());manifest.put("scope","Local users, settings and device infrastructure; no activity files in this batch");
            mapper.writeValue(directory.resolve("manifest.json").toFile(),manifest);
        }
        return directory;
    }
    public static String sha256(Path path) throws IOException {
        try (var input = Files.newInputStream(path)) {
            var digest = MessageDigest.getInstance("SHA-256"); byte[] buffer = new byte[65536]; int count;
            while ((count = input.read(buffer)) >= 0) digest.update(buffer, 0, count);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }
}
