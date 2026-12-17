package com.running.studio;

import com.running.studio.config.DatabasePathInitializer;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

public final class TestDatabase {
    private TestDatabase() {}
    public static Path directory() { return Path.of(System.getProperty("user.dir")).resolve("../data/tests/" + UUID.randomUUID()).normalize().toAbsolutePath(); }
    public static ConfigurableApplicationContext open(Path directory, String password) {
        return new SpringApplicationBuilder(RunningStudioApplication.class).web(WebApplicationType.NONE).profiles("test")
            .initializers(new DatabasePathInitializer()).run("--studio.data-directory=" + directory.toString().replace('\\', '/'), "--spring.datasource.password=" + password);
    }
}
