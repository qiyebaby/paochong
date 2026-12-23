package com.running.studio.system.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.config.StudioProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipInputStream;
import org.springframework.stereotype.Service;

/**
 * 校验 MySQL 备份包：manifest、sha256、zip 内 database.sql 完整性，
 * 以及 SQL 中逐表 INSERT 行数与 manifest.tableCounts 是否一致。
 * 校验通过后把 database.sql 解到 restore/ 目录，人工导入目标库完成恢复。
 */
@Service
public class DatabaseRecoveryService {
    private final StudioProperties properties;
    private final ObjectMapper mapper;

    public DatabaseRecoveryService(StudioProperties properties, ObjectMapper mapper) {
        this.properties = properties;
        this.mapper = mapper;
    }

    public Path verify(Path backup) throws IOException {
        Path root = properties.dataDirectory().resolve("backups").toAbsolutePath().normalize();
        backup = backup.toAbsolutePath().normalize();
        if (!backup.startsWith(root) || backup.equals(root)) {
            throw new IllegalArgumentException("Backup must be inside the configured backup directory");
        }
        Map<String, Object> manifest = mapper.readValue(backup.resolve("manifest.json").toFile(), new TypeReference<>() {});
        Path zip = backup.resolve("database.zip");
        if (!DatabaseBackupService.sha256(zip).equals(manifest.get("sha256"))) {
            throw new IOException("Backup checksum mismatch");
        }
        Path destination = properties.dataDirectory().resolve("restore/" + UUID.randomUUID()).toAbsolutePath().normalize();
        Files.createDirectories(destination);
        Path sqlFile = destination.resolve("database.sql");
        boolean found = false;
        try (var entries = new ZipInputStream(Files.newInputStream(zip))) {
            java.util.zip.ZipEntry entry;
            long bytes = 0;
            while ((entry = entries.getNextEntry()) != null) {
                if (entry.isDirectory() || !entry.getName().equals("database.sql")) {
                    throw new IOException("Unsafe backup entry");
                }
                found = true;
                try (var out = Files.newOutputStream(sqlFile, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                    byte[] buffer = new byte[65536];
                    int count;
                    while ((count = entries.read(buffer)) >= 0) {
                        bytes += count;
                        if (bytes > 2L * 1024 * 1024 * 1024) throw new IOException("Backup exceeds restore limit");
                        out.write(buffer, 0, count);
                    }
                }
            }
        }
        if (!found) throw new IOException("Backup does not contain database.sql");
        if (manifest.get("tableCounts") instanceof Map<?, ?> counts) {
            String sql = Files.readString(sqlFile, StandardCharsets.UTF_8);
            for (var entry : counts.entrySet()) {
                String table = entry.getKey().toString();
                long expected = ((Number) entry.getValue()).longValue();
                long actual = sql.lines().filter(line -> line.startsWith("INSERT INTO `" + table + "`")).count();
                if (actual != expected) {
                    throw new IOException("Backup table count mismatch for " + table + ": manifest=" + expected + " sql=" + actual);
                }
            }
        }
        return destination;
    }
}
