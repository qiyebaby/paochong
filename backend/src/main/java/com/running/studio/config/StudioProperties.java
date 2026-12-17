package com.running.studio.config;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "studio")
public record StudioProperties(Path dataDirectory, boolean backupEnabled) {}
