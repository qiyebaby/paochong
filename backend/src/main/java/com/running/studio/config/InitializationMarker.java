package com.running.studio.config;

import java.io.IOException;
import java.nio.file.Files;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class InitializationMarker {
    private final StudioProperties properties;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    public InitializationMarker(StudioProperties properties,org.springframework.jdbc.core.JdbcTemplate jdbc) { this.properties = properties;this.jdbc=jdbc; }
    @EventListener(ApplicationReadyEvent.class)
    public void ready() throws IOException {
        String version=jdbc.queryForObject("SELECT setting_value FROM sys_setting WHERE setting_key='schema.version'",String.class);
        Files.writeString(properties.dataDirectory().resolve("h2/.initialized"), "schema="+version+"\n");
    }
}
