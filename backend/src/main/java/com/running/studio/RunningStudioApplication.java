package com.running.studio;

import com.running.studio.config.DataDirectoryInitializer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class RunningStudioApplication {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(RunningStudioApplication.class);
        app.addInitializers(new DataDirectoryInitializer());
        app.run(args);
    }
}
