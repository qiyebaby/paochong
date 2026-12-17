package com.running.studio.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

public class DatabasePathInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
        String configured = context.getEnvironment().getRequiredProperty("studio.data-directory");
        Path path = Path.of(configured);
        if (!path.isAbsolute()) throw new IllegalStateException("Studio data directory must be absolute");
        path = path.normalize();
        Set<String> forbidden = Set.of("target", "temp", "tmp", "dist", "build");
        for (Path segment : path) {
            if (forbidden.contains(segment.toString().toLowerCase())) throw new IllegalStateException("Unsafe database directory");
        }
        String url = context.getEnvironment().getRequiredProperty("spring.datasource.url");
        String expected = "jdbc:h2:file:" + path.resolve("h2/ai_running_studio").toString().replace('\\', '/');
        if (!url.startsWith(expected + ";")) throw new IllegalStateException("Datasource must use the configured H2 file path");
        try {
            Files.createDirectories(path.resolve("h2"));
            if (!Files.isWritable(path.resolve("h2"))) throw new IllegalStateException("Database directory is not writable");
            if (Files.exists(path.resolve("h2/.initialized")) && !Files.exists(path.resolve("h2/ai_running_studio.mv.db"))) {
                throw new IllegalStateException("Previously initialized database is missing; restore it instead of creating an empty database");
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot prepare Studio data directory", exception);
        }
    }
}
