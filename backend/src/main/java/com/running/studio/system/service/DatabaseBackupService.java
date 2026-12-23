package com.running.studio.system.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.config.StudioProperties;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.sql.DataSource;
import org.springframework.stereotype.Service;

/**
 * MySQL 备份：通过 JDBC 把全部业务表导出为可回放的 SQL（database.sql，zip 打包），
 * 附 manifest.json（引擎、schema 版本、逐表行数、sha256）。
 * 恢复方式：先启动后端建好表结构，再把 database.sql 导入目标库（见 docs/mysql-migration.md）。
 * 生产环境仍建议同时用 mysqldump / 云数据库自动备份。
 */
@Service
public class DatabaseBackupService {
    private final DataSource datasource;
    private final StudioProperties properties;
    private final ObjectMapper mapper;

    public DatabaseBackupService(DataSource datasource, StudioProperties properties, ObjectMapper mapper) {
        this.datasource = datasource;
        this.properties = properties;
        this.mapper = mapper;
    }

    public synchronized Path createSnapshot() throws SQLException, IOException {
        Path directory = properties.dataDirectory().resolve("backups/" + Instant.now().toEpochMilli() + "-" + UUID.randomUUID());
        Files.createDirectories(directory);
        Path sqlFile = directory.resolve("database.sql");
        Map<String, Long> counts = new LinkedHashMap<>();
        String engine;
        String engineVersion;
        int schemaVersion;
        try (Connection connection = datasource.getConnection()) {
            engine = connection.getMetaData().getDatabaseProductName();
            engineVersion = connection.getMetaData().getDatabaseProductVersion();
            List<String> tables = tables(connection);
            try (BufferedWriter out = Files.newBufferedWriter(sqlFile, StandardCharsets.UTF_8)) {
                out.write("-- paochong MySQL backup " + Instant.now() + "\n");
                out.write("SET NAMES utf8mb4;\nSET FOREIGN_KEY_CHECKS=0;\n");
                for (String table : tables) {
                    counts.put(table, dumpTable(connection, table, out));
                }
                out.write("SET FOREIGN_KEY_CHECKS=1;\n");
            }
            try (Statement statement = connection.createStatement();
                 ResultSet rows = statement.executeQuery("SELECT setting_value FROM sys_setting WHERE setting_key='schema.version'")) {
                rows.next();
                schemaVersion = Integer.parseInt(rows.getString(1));
            }
        }
        Path zip = directory.resolve("database.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("database.sql"));
            Files.copy(sqlFile, out);
            out.closeEntry();
        }
        Files.delete(sqlFile);
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("databaseEngine", engine);
        manifest.put("databaseVersion", engineVersion);
        manifest.put("schemaVersion", schemaVersion);
        manifest.put("createdAt", Instant.now().toString());
        manifest.put("file", "database.zip");
        manifest.put("sha256", sha256(zip));
        manifest.put("settingCount", counts.getOrDefault("sys_setting", 0L));
        manifest.put("tableCounts", counts);
        manifest.put("originalFiles", List.of());
        manifest.put("scope", "All business tables as replayable SQL; restore into a schema created by the backend");
        mapper.writeValue(directory.resolve("manifest.json").toFile(), manifest);
        return directory;
    }

    private static List<String> tables(Connection connection) throws SQLException {
        List<String> tables = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE' ORDER BY table_name")) {
            while (rows.next()) tables.add(rows.getString(1));
        }
        return tables;
    }

    private static long dumpTable(Connection connection, String table, BufferedWriter out) throws SQLException, IOException {
        out.write("DELETE FROM `" + table + "`;\n");
        long count = 0;
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT * FROM `" + table + "`")) {
            ResultSetMetaData meta = rows.getMetaData();
            StringBuilder columns = new StringBuilder();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                if (i > 1) columns.append(',');
                columns.append('`').append(meta.getColumnLabel(i)).append('`');
            }
            while (rows.next()) {
                StringBuilder line = new StringBuilder("INSERT INTO `").append(table).append("`(").append(columns).append(") VALUES(");
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    if (i > 1) line.append(',');
                    line.append(literal(rows, i, meta.getColumnType(i)));
                }
                out.write(line.append(");\n").toString());
                count++;
            }
        }
        return count;
    }

    private static String literal(ResultSet rows, int index, int type) throws SQLException {
        Object value = rows.getObject(index);
        if (value == null) return "NULL";
        return switch (type) {
            case Types.BOOLEAN, Types.BIT -> rows.getBoolean(index) ? "1" : "0";
            case Types.TINYINT, Types.SMALLINT, Types.INTEGER, Types.BIGINT,
                 Types.DECIMAL, Types.NUMERIC, Types.DOUBLE, Types.FLOAT, Types.REAL -> value.toString();
            case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> {
                Timestamp ts = rows.getTimestamp(index);
                yield "'" + DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").format(ts.toLocalDateTime()) + "'";
            }
            case Types.DATE -> "'" + rows.getDate(index) + "'";
            case Types.BINARY, Types.VARBINARY, Types.BLOB -> "X'" + HexFormat.of().formatHex(rows.getBytes(index)) + "'";
            default -> "'" + value.toString().replace("\\", "\\\\").replace("'", "''")
                    .replace("\n", "\\n").replace("\r", "\\r") + "'";
        };
    }

    public static String sha256(Path path) throws IOException {
        try (var input = Files.newInputStream(path)) {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) >= 0) digest.update(buffer, 0, count);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
