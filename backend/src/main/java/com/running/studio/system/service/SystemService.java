package com.running.studio.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.running.studio.system.entity.SystemSetting;
import com.running.studio.system.mapper.SystemSettingMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

@Service
public class SystemService {
    private final DataSource datasource;
    private final SystemSettingMapper settings;
    private final Environment environment;
    public SystemService(DataSource datasource, SystemSettingMapper settings, Environment environment) { this.datasource = datasource; this.settings = settings; this.environment = environment; }
    public Map<String, Object> health() throws SQLException {
        try (Connection connection = datasource.getConnection()) {
            if (!connection.isValid(2)) throw new SQLException("Database connection is not valid");
            return Map.of("status", "UP", "database", "UP", "service", "ai-running-studio", "version", "0.8.0", "pid", ProcessHandle.current().pid());
        }
    }
    public Map<String, Object> info() throws SQLException {
        try (Connection connection = datasource.getConnection()) {
            SystemSetting name = settings.selectOne(new LambdaQueryWrapper<SystemSetting>().eq(SystemSetting::getSettingKey, "studio.name"));
            var schema=settings.selectOne(new LambdaQueryWrapper<SystemSetting>().eq(SystemSetting::getSettingKey,"schema.version"));
            return Map.of("name", name.getSettingValue(), "version", "0.8.0", "batch", "008", "javaVersion", System.getProperty("java.version"),
                "databaseEngine", connection.getMetaData().getDatabaseProductName(), "databaseVersion", connection.getMetaData().getDatabaseProductVersion(),
                "databaseMode", "FILE", "schemaVersion", Integer.parseInt(schema.getSettingValue()), "profile", String.join(",", environment.getActiveProfiles()), "externalServices", java.util.List.of());
        }
    }
}
