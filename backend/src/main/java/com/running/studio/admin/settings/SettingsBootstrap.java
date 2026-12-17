package com.running.studio.admin.settings;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import java.nio.file.Files;
import java.nio.file.Path;

@Component @Order(100) @Profile("!test")
@ConditionalOnWebApplication(type=ConditionalOnWebApplication.Type.SERVLET)
public class SettingsBootstrap implements ApplicationRunner {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(SettingsBootstrap.class);
    private final MapSettingsService settings;private final ObjectMapper json;private final Path file;
    public SettingsBootstrap(MapSettingsService settings,ObjectMapper json,@Value("${studio.project-root:${user.dir}}") String root){this.settings=settings;this.json=json;file=Path.of(root).resolve(".runtime/amap-bootstrap.json");}
    public void run(ApplicationArguments args){settings.initializePermissions();if(!Files.isRegularFile(file))return;try{settings.bootstrap(json.readValue(Files.readAllBytes(file),MapSettingsService.Saved.class));}catch(Exception error){LOG.warn("Initial map configuration could not be imported; existing settings retained. Configure maps from the admin settings page.");}}
}
