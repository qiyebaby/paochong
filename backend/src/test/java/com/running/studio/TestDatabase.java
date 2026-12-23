package com.running.studio;

import com.running.studio.config.DataDirectoryInitializer;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * 集成测试数据库：每个测试目录对应一个独立 MySQL 测试库（paochong_test_*），
 * 同目录重复 open 复用同一库，模拟后端重启后数据仍在。
 *
 * 连接参数（环境变量或系统属性）：
 *   STUDIO_TEST_DB_BASE_URL  服务器地址（不带库名），默认 jdbc:mysql://127.0.0.1:3306
 *   STUDIO_TEST_DB_DRIVER    默认 com.mysql.cj.jdbc.Driver
 *   STUDIO_TEST_DB_PARAMS    附加 JDBC 参数（不带 ?），如 socketFactory=...
 *   STUDIO_DB_USER / STUDIO_DB_PASSWORD  账号（需有建 paochong_test_* 库的权限）
 */
public final class TestDatabase {
    private TestDatabase() {}

    public static Path directory() {
        return Path.of(System.getProperty("user.dir")).resolve("../data/tests/" + UUID.randomUUID()).normalize().toAbsolutePath();
    }

    public static ConfigurableApplicationContext open(Path directory, String password) {
        String database = "paochong_test_" + Integer.toHexString(directory.toString().hashCode() & 0x7fffffff);
        createDatabase(database);
        return new SpringApplicationBuilder(RunningStudioApplication.class).web(WebApplicationType.NONE).profiles("test")
            .initializers(new DataDirectoryInitializer())
            .run("--studio.data-directory=" + directory.toString().replace('\\', '/'),
                 "--spring.datasource.url=" + jdbcUrl(database),
                 "--spring.datasource.driver-class-name=" + driver(),
                 "--spring.datasource.username=" + user(),
                 "--spring.datasource.password=" + password());
    }

    /** 给 @SpringBootTest 类登记独立测试库（每类一个库，互不污染）。 */
    public static void register(org.springframework.test.context.DynamicPropertyRegistry registry, Path directory) {
        String database = "paochong_test_" + Integer.toHexString(directory.toString().hashCode() & 0x7fffffff);
        createDatabase(database);
        registry.add("spring.datasource.url", () -> jdbcUrl(database));
        registry.add("spring.datasource.driver-class-name", TestDatabase::driver);
        registry.add("spring.datasource.username", TestDatabase::user);
        registry.add("spring.datasource.password", TestDatabase::password);
    }

    private static void createDatabase(String database) {
        try (Connection connection = DriverManager.getConnection(baseUrl() + params(), user(), password());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS `" + database + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot create test database " + database
                    + "; check STUDIO_TEST_DB_BASE_URL/STUDIO_DB_USER/STUDIO_DB_PASSWORD", exception);
        }
    }

    private static String jdbcUrl(String database) {
        return baseUrl() + "/" + database + params();
    }

    private static String baseUrl() {
        return config("STUDIO_TEST_DB_BASE_URL", "jdbc:mysql://127.0.0.1:3306");
    }

    private static String driver() {
        return config("STUDIO_TEST_DB_DRIVER", "com.mysql.cj.jdbc.Driver");
    }

    private static String params() {
        String value = config("STUDIO_TEST_DB_PARAMS", "");
        // 中文必须走 UTF-8 连接，否则字面量/参数写入会变 ??
        if (!value.contains("characterEncoding")) {
            value = (value.isBlank() ? "" : value + "&") + "useUnicode=true&characterEncoding=utf8&serverTimezone=UTC";
        }
        return "?" + value;
    }

    private static String user() {
        return config("STUDIO_DB_USER", "paochong");
    }

    private static String password() {
        return config("STUDIO_DB_PASSWORD", "");
    }

    private static String config(String key, String fallback) {
        String value = System.getProperty(key);
        if (value == null || value.isBlank()) value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
