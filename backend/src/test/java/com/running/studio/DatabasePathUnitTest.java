package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.config.DataDirectoryInitializer;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;

class DatabasePathUnitTest {
    @Test void rejectsRelativeDataDirectory() {
        try (var context = new GenericApplicationContext()) {
            context.setEnvironment(new MockEnvironment().withProperty("studio.data-directory", "data"));
            assertThrows(IllegalStateException.class, () -> new DataDirectoryInitializer().initialize(context));
        }
    }
    @Test void createsAbsoluteDataDirectory() throws Exception {
        var directory = TestDatabase.directory();
        try (var context = new GenericApplicationContext()) {
            context.setEnvironment(new MockEnvironment().withProperty("studio.data-directory", directory.toString()));
            new DataDirectoryInitializer().initialize(context);
            assertTrue(Files.isDirectory(directory));
        }
    }
}
