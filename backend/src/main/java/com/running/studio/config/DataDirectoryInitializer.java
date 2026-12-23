package com.running.studio.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * 校验并准备本地数据目录（备份、导入文件等仍存本地；业务数据在 MySQL）。
 * 原 DataDirectoryInitializer 的 H2 文件路径校验已随 MySQL 迁移移除。
 */
public class DataDirectoryInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
        String configured = context.getEnvironment().getRequiredProperty("studio.data-directory");
        Path path = Path.of(configured);
        if (!path.isAbsolute()) throw new IllegalStateException("Studio data directory must be absolute");
        path = path.normalize();
        Set<String> forbidden = Set.of("target", "temp", "tmp", "dist", "build");
        for (Path segment : path) {
            if (forbidden.contains(segment.toString().toLowerCase())) throw new IllegalStateException("Unsafe data directory");
        }
        try {
            Files.createDirectories(path);
            if (!Files.isWritable(path)) throw new IllegalStateException("Data directory is not writable");
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot prepare Studio data directory", exception);
        }
    }
}
