package com.running.studio.config;

import java.io.IOException;
import java.nio.file.Files;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Local filesystem control; no HTTP shutdown endpoint is exposed. */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class LocalShutdown {
    private static final Logger LOG = LoggerFactory.getLogger(LocalShutdown.class);
    private final StudioProperties properties;
    private final ConfigurableApplicationContext context;
    public LocalShutdown(StudioProperties properties, ConfigurableApplicationContext context) { this.properties = properties; this.context = context; }
    @Scheduled(fixedDelay = 500)
    public void check() throws IOException {
        var signal = properties.dataDirectory().resolve("backend.stop");
        if (Files.exists(signal) && Files.readString(signal).trim().equals(String.valueOf(ProcessHandle.current().pid()))) {
            Files.delete(signal); LOG.info("Received local stop request; closing database and web server");
            new Thread(context::close, "studio-local-shutdown").start();
        }
    }
}
