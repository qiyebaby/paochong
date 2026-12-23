package com.running.studio.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/** Read the same ignored local credentials as scripts/runtime.mjs, for IDE dev runs only. */
public class LocalDevelopmentEnvironment implements EnvironmentPostProcessor, Ordered {
    @Override public int getOrder() { return ConfigDataEnvironmentPostProcessor.ORDER + 1; }

    @Override public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String[] profiles = environment.getActiveProfiles().length == 0
            ? environment.getDefaultProfiles() : environment.getActiveProfiles();
        if (!Arrays.asList(profiles).contains("dev") || Arrays.asList(profiles).contains("prod")
                || Arrays.asList(profiles).contains("test")) return;
        Path root = projectRoot(environment);
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("studio.project-root", portable(root));
        Path runtime = root.resolve(".runtime");
        if (!present(environment, "STUDIO_DB_PASSWORD") && !present(environment, "spring.datasource.password")) {
            defaults.put("STUDIO_DB_PASSWORD", required(read(runtime.resolve("backend-secret.json")), "databasePassword"));
        }
        if (!present(environment, "STUDIO_CREDENTIAL_KEY")) {
            Path keyFile = runtime.resolve("credential-key.json");
            if (Files.exists(keyFile)) {
                JsonNode saved = read(keyFile);
                String key = required(saved, "key"), id = required(saved, "id");
                try {
                    if (Base64.getDecoder().decode(key).length != 32 || !id.matches("[A-Za-z0-9_-]{1,64}"))
                        throw new IllegalArgumentException();
                } catch (IllegalArgumentException exception) {
                    throw new IllegalStateException("Local credential key is invalid; restore the original credential-key.json (values are not logged)");
                }
                defaults.put("STUDIO_CREDENTIAL_KEY", key);
                if (!present(environment, "STUDIO_CREDENTIAL_KEY_ID")) defaults.put("STUDIO_CREDENTIAL_KEY_ID", id);
            } else {
                String directory = environment.getProperty("STUDIO_DATA_DIR", portable(root.resolve("data")));
                if (Files.exists(Path.of(directory).resolve("credential-key.initialized")))
                    throw new IllegalStateException("Original credential-key.json is missing; restore it before starting. No replacement key was generated.");
            }
        }
        // Environment variables, command line arguments and explicit configuration remain authoritative.
        environment.getPropertySources().addLast(new MapPropertySource("studioLocalDevelopment", defaults));
    }

    private boolean present(ConfigurableEnvironment environment, String key) {
        try { String value = environment.getProperty(key); return value != null && !value.isBlank() && !value.contains("${"); }
        catch (IllegalArgumentException unresolvedPlaceholder) { return false; }
    }

    private Path projectRoot(ConfigurableEnvironment environment) {
        String configured = environment.getProperty("studio.project-root");
        if (configured != null && !configured.isBlank()) {
            Path root = Path.of(configured).toAbsolutePath().normalize();
            if (isRoot(root)) return root;
            throw new IllegalStateException("studio.project-root must identify the AI Running Studio project");
        }
        Path root = findRoot(Path.of(System.getProperty("user.dir")));
        if (root != null) return root;
        try {
            root = findRoot(Path.of(LocalDevelopmentEnvironment.class.getProtectionDomain().getCodeSource().getLocation().toURI()));
            if (root != null) return root;
        } catch (Exception ignored) { /* Fall through to an actionable message, without credential output. */ }
        throw new IllegalStateException("Cannot locate project root. Use the project/backend working directory or set studio.project-root.");
    }

    private Path findRoot(Path start) {
        Path path = start.toAbsolutePath().normalize();
        for (int depth = 0; path != null && depth < 8; depth++, path = path.getParent()) if (isRoot(path)) return path;
        return null;
    }
    private boolean isRoot(Path root) { return Files.isRegularFile(root.resolve("backend/pom.xml")) && Files.isRegularFile(root.resolve("backend/src/main/resources/sql/mysql_master.sql")); }
    private String portable(Path path) { return path.toAbsolutePath().normalize().toString().replace('\\', '/'); }
    private JsonNode read(Path file) {
        try { return new ObjectMapper().readTree(Files.readString(file)); }
        catch (IOException exception) {
            throw new IllegalStateException("Cannot read local development credentials: " + file.getFileName()
                + ". Restore the original ignored file or provide environment variables. Existing database and keys were not changed.");
        }
    }
    private String required(JsonNode json, String field) {
        JsonNode value = json == null ? null : json.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank())
            throw new IllegalStateException("Local development credential file is incomplete (values are not logged)");
        return value.asText();
    }
}
