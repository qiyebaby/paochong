package com.running.studio.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

/**
 * SQL 版本管理（MySQL 8 / utf8mb4），脚本都在 classpath:sql/ 目录：
 * <ul>
 *   <li>{@code mysql_master.sql}：V001 全量基线（全部表+种子），全新安装可手动执行一次，
 *       也可什么都不做、由后端首次启动自动执行。</li>
 *   <li>{@code V002__xxx.sql}、{@code V003__xxx.sql}…：后续增量，拉取新代码后后端启动时
 *       自动只执行未登记过的，并写入 schema_migration 登记表，不用手动记执行过哪些。</li>
 * </ul>
 * 已有业务表但无登记记录的库（手动执行过 master、或 H2 数据迁移过来的）只登记 V001，不重跑基线。
 * 增量脚本请写标准 MySQL；{@code ADD COLUMN IF NOT EXISTS} 等 MySQL 不支持的写法
 * 这里会先查 information_schema 再决定是否执行，作为兜底。
 */
@Configuration
public class MysqlSchemaInitializer {

    private static final Set<DataSource> INITIALIZED = Collections.newSetFromMap(new WeakHashMap<>());

    private static final Pattern ADD_COLUMN = Pattern.compile(
            "(?is)^ALTER TABLE\\s+(\\w+)\\s+ADD COLUMN IF NOT EXISTS\\s+(\\w+)\\s+(.+)$");
    private static final Pattern CREATE_INDEX = Pattern.compile(
            "(?is)^CREATE (UNIQUE )?INDEX IF NOT EXISTS\\s+(\\w+)\\s+ON\\s+(\\w+)\\s*(\\(.+\\))$");
    private static final Pattern ADD_CONSTRAINT = Pattern.compile(
            "(?is)^ALTER TABLE\\s+(\\w+)\\s+ADD CONSTRAINT IF NOT EXISTS\\s+(\\w+)\\s+(.+)$");
    private static final Pattern DROP_CONSTRAINT = Pattern.compile(
            "(?is)^ALTER TABLE\\s+(\\w+)\\s+DROP CONSTRAINT IF EXISTS\\s+(\\w+)$");

    @Bean
    static BeanPostProcessor mysqlSchemaBeforeUse() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                if (!(bean instanceof DataSource source)) return bean;
                synchronized (INITIALIZED) {
                    if (!INITIALIZED.add(source)) return bean;
                }
                try {
                    initialize(source);
                } catch (Exception exception) {
                    throw new IllegalStateException(
                            "MySQL schema initialization failed; check STUDIO_DB_URL/USER/PASSWORD and that the database exists (utf8mb4)",
                            exception);
                }
                return bean;
            }
        };
    }

    static void initialize(DataSource source) throws SQLException, IOException {
        try (Connection connection = source.getConnection()) {
            connection.setAutoCommit(true);
            run(connection, "CREATE TABLE IF NOT EXISTS schema_migration ("
                    + "version VARCHAR(20) PRIMARY KEY, file_name VARCHAR(200) NOT NULL,"
                    + "applied_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3))");
            if (!isApplied(connection, "V001")) {
                if (!tableExists(connection, "sys_user")) {
                    for (String sql : readStatements("sql/mysql_master.sql")) execute(connection, sql);
                }
                register(connection, "V001", "mysql_master.sql");
            }
            for (org.springframework.core.io.Resource resource : incrementScripts()) {
                String fileName = resource.getFilename();
                String version = fileName.substring(0, fileName.indexOf("__"));
                if (isApplied(connection, version)) continue;
                try (InputStream input = resource.getInputStream()) {
                    for (String sql : split(new String(input.readAllBytes(), StandardCharsets.UTF_8))) {
                        execute(connection, sql);
                    }
                }
                register(connection, version, fileName);
            }
        }
    }

    private static org.springframework.core.io.Resource[] incrementScripts() throws IOException {
        var resolver = new org.springframework.core.io.support.PathMatchingResourcePatternResolver();
        var resources = resolver.getResources("classpath*:sql/V*__*.sql");
        java.util.Arrays.sort(resources, java.util.Comparator.comparing(
                r -> r.getFilename() == null ? "" : r.getFilename()));
        return resources;
    }

    private static boolean isApplied(Connection connection, String version) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT 1 FROM schema_migration WHERE version=?")) {
            query.setString(1, version);
            try (ResultSet rows = query.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static void register(Connection connection, String version, String fileName) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO schema_migration(version,file_name) VALUES(?,?)")) {
            insert.setString(1, version);
            insert.setString(2, fileName);
            insert.executeUpdate();
        }
    }

    private static boolean tableExists(Connection connection, String table) throws SQLException {
        return exists(connection,
                "SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name=? AND table_type='BASE TABLE' AND ? IS NOT NULL",
                table, table);
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        String statement = sql.trim();
        if (statement.isEmpty()) return;
        Matcher matcher;
        if ((matcher = ADD_COLUMN.matcher(statement)).matches()) {
            if (!columnExists(connection, matcher.group(1), matcher.group(2))) {
                run(connection, "ALTER TABLE " + matcher.group(1) + " ADD COLUMN " + matcher.group(2) + " " + matcher.group(3));
            }
        } else if ((matcher = CREATE_INDEX.matcher(statement)).matches()) {
            if (!indexExists(connection, matcher.group(3), matcher.group(2))) {
                String unique = matcher.group(1) == null ? "" : "UNIQUE ";
                run(connection, "CREATE " + unique + "INDEX " + matcher.group(2) + " ON " + matcher.group(3) + matcher.group(4));
            }
        } else if ((matcher = ADD_CONSTRAINT.matcher(statement)).matches()) {
            if (!constraintExists(connection, matcher.group(1), matcher.group(2))) {
                run(connection, "ALTER TABLE " + matcher.group(1) + " ADD CONSTRAINT " + matcher.group(2) + " " + matcher.group(3));
            }
        } else if ((matcher = DROP_CONSTRAINT.matcher(statement)).matches()) {
            String type = constraintType(connection, matcher.group(1), matcher.group(2));
            if (type != null) {
                // MySQL 删除 CHECK 用 DROP CHECK，删除唯一约束用 DROP INDEX。
                if ("CHECK".equalsIgnoreCase(type)) {
                    try {
                        run(connection, "ALTER TABLE " + matcher.group(1) + " DROP CHECK " + matcher.group(2));
                    } catch (SQLException mysqlSyntax) {
                        run(connection, "ALTER TABLE " + matcher.group(1) + " DROP CONSTRAINT " + matcher.group(2));
                    }
                } else {
                    run(connection, "ALTER TABLE " + matcher.group(1) + " DROP INDEX " + matcher.group(2));
                }
            }
        } else {
            run(connection, statement);
        }
    }

    private static void run(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException exception) {
            throw new SQLException("Failed SQL: " + abbreviate(sql) + " -> " + exception.getMessage(),
                    exception.getSQLState(), exception.getErrorCode(), exception);
        }
    }

    private static boolean columnExists(Connection connection, String table, String column) throws SQLException {
        return exists(connection,
                "SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=? AND column_name=?",
                table, column);
    }

    private static boolean indexExists(Connection connection, String table, String index) throws SQLException {
        return exists(connection,
                "SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name=? AND index_name=?",
                table, index);
    }

    private static boolean constraintExists(Connection connection, String table, String constraint) throws SQLException {
        return constraintType(connection, table, constraint) != null
                || indexExists(connection, table, constraint);
    }

    private static String constraintType(Connection connection, String table, String constraint) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT constraint_type FROM information_schema.table_constraints WHERE table_schema=DATABASE() AND table_name=? AND constraint_name=?")) {
            query.setString(1, table);
            query.setString(2, constraint);
            try (ResultSet rows = query.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        }
    }

    private static boolean exists(Connection connection, String sql, String table, String name) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setString(1, table);
            query.setString(2, name);
            try (ResultSet rows = query.executeQuery()) {
                return rows.next();
            }
        }
    }

    static List<String> readStatements(String classpathLocation) throws IOException {
        try (InputStream input = new ClassPathResource(classpathLocation).getInputStream()) {
            return split(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /** 按分号拆分，忽略单引号字符串内与 -- 行注释中的分号。 */
    static List<String> split(String script) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inString = false;
        for (int i = 0; i < script.length(); i++) {
            char c = script.charAt(i);
            if (inString) {
                current.append(c);
                if (c == '\'') {
                    if (i + 1 < script.length() && script.charAt(i + 1) == '\'') {
                        current.append('\'');
                        i++;
                    } else {
                        inString = false;
                    }
                }
            } else if (c == '\'') {
                inString = true;
                current.append(c);
            } else if (c == '-' && i + 1 < script.length() && script.charAt(i + 1) == '-'
                    && (i == 0 || script.charAt(i - 1) == '\n' || script.charAt(i - 1) == ' ' || script.charAt(i - 1) == '\t')) {
                while (i < script.length() && script.charAt(i) != '\n') i++;
                current.append('\n');
            } else if (c == ';') {
                statements.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        if (!current.toString().isBlank()) statements.add(current.toString());
        return statements;
    }

    private static String abbreviate(String sql) {
        String oneLine = sql.replaceAll("\\s+", " ");
        return oneLine.length() <= 200 ? oneLine : oneLine.substring(0, 200) + "...";
    }
}
