package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.config.LocalDevelopmentEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;

class LocalDevelopmentEnvironmentTest {
    @TempDir Path root;
    MockEnvironment environment(String... profiles) throws Exception {
        Files.createDirectories(root.resolve("backend"));Files.writeString(root.resolve("backend/pom.xml"),"fixture");
        Files.createDirectories(root.resolve("backend/src/main/resources/sql"));Files.writeString(root.resolve("backend/src/main/resources/sql/mysql_master.sql"),"fixture");
        Files.createDirectories(root.resolve(".runtime"));
        var environment=new MockEnvironment().withProperty("studio.project-root",root.toString());
        environment.setActiveProfiles(profiles);return environment;
    }
    void credentials() throws Exception {
        Files.writeString(root.resolve(".runtime/backend-secret.json"),"{\"databasePassword\":\"isolated-database-password\"}");
        Files.writeString(root.resolve(".runtime/credential-key.json"),"{\"key\":\""+Base64.getEncoder().encodeToString(new byte[32])+"\",\"id\":\"fixture-v1\"}");
    }
    void process(MockEnvironment environment){new LocalDevelopmentEnvironment().postProcessEnvironment(environment,new SpringApplication(RunningStudioApplication.class));}
    @Test void loadsIgnoredExistingCredentialsWithoutChangingFiles() throws Exception {
        var env=environment("dev");credentials();var password=Files.readString(root.resolve(".runtime/backend-secret.json"));var key=Files.readString(root.resolve(".runtime/credential-key.json"));
        env.withProperty("spring.datasource.password","${STUDIO_DB_PASSWORD}");process(env);
        assertEquals("isolated-database-password",env.getProperty("STUDIO_DB_PASSWORD"));
        assertEquals("isolated-database-password",env.getProperty("spring.datasource.password"));
        assertEquals("fixture-v1",env.getProperty("STUDIO_CREDENTIAL_KEY_ID"));
        assertEquals(password,Files.readString(root.resolve(".runtime/backend-secret.json")));assertEquals(key,Files.readString(root.resolve(".runtime/credential-key.json")));
    }
    @Test void environmentVariablesAndExplicitPasswordTakePriority() throws Exception {
        var env=environment("dev");credentials();env.getPropertySources().addFirst(new MapPropertySource("explicit",Map.of("STUDIO_DB_PASSWORD","explicit-password","STUDIO_CREDENTIAL_KEY",Base64.getEncoder().encodeToString(new byte[32]),"STUDIO_CREDENTIAL_KEY_ID","explicit-key")));process(env);
        assertEquals("explicit-password",env.getProperty("STUDIO_DB_PASSWORD"));assertEquals("explicit-key",env.getProperty("STUDIO_CREDENTIAL_KEY_ID"));
        var direct=environment("dev").withProperty("spring.datasource.password","direct-password");process(direct);assertEquals("direct-password",direct.getProperty("spring.datasource.password"));assertNull(direct.getProperty("STUDIO_DB_PASSWORD"));
    }
    @Test void productionAndTestNeverLoadLocalCredentials() throws Exception {
        for(String[] profiles:new String[][]{{"prod"},{"test"},{"dev","prod"},{"dev","test"}}){var env=environment(profiles);credentials();process(env);assertNull(env.getProperty("STUDIO_DB_PASSWORD"));assertNull(env.getProperty("STUDIO_CREDENTIAL_KEY"));}
    }
    @Test void defaultDevProfileAlsoLoadsCredentials() throws Exception {var env=environment();env.setDefaultProfiles("dev");credentials();process(env);assertEquals("isolated-database-password",env.getProperty("STUDIO_DB_PASSWORD"));}
    @Test void missingPasswordFailsClearlyAndDoesNotCreateNewDatabase() throws Exception {var env=environment("dev");var error=assertThrows(IllegalStateException.class,()->process(env));assertTrue(error.getMessage().contains("backend-secret.json"));assertFalse(Files.exists(root.resolve("data")));}
    @Test void initializedKeyCannotBeSilentlyReplaced() throws Exception {var env=environment("dev");credentials();Files.delete(root.resolve(".runtime/credential-key.json"));Files.createDirectories(root.resolve("data"));Files.writeString(root.resolve("data/credential-key.initialized"),"fixture-v1");var error=assertThrows(IllegalStateException.class,()->process(env));assertTrue(error.getMessage().contains("No replacement key"));assertFalse(Files.exists(root.resolve(".runtime/credential-key.json")));}
    @Test void malformedCredentialsFailWithoutExposingValues() throws Exception {var env=environment("dev");credentials();Files.writeString(root.resolve(".runtime/credential-key.json"),"{\"key\":\"invalid-secret-value\",\"id\":\"fixture\"}");var error=assertThrows(IllegalStateException.class,()->process(env));assertFalse(error.getMessage().contains("invalid-secret-value"));}
}
