package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.config.DatabasePathInitializer;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;

class DatabasePathUnitTest {
    @Test void rejectsRelativeAndInMemoryConfiguration() {
        try (var context = new GenericApplicationContext()) {
            context.setEnvironment(new MockEnvironment().withProperty("studio.data-directory", "data").withProperty("spring.datasource.url", "jdbc:h2:mem:invalid"));
            assertThrows(IllegalStateException.class, () -> new DatabasePathInitializer().initialize(context));
            context.setEnvironment(new MockEnvironment().withProperty("studio.data-directory", TestDatabase.directory().toString()).withProperty("spring.datasource.url", "jdbc:h2:mem:invalid"));
            assertThrows(IllegalStateException.class, () -> new DatabasePathInitializer().initialize(context));
        }
    }
    @Test void refusesToReplaceMissingPreviouslyInitializedDatabase() throws Exception {
        var directory=TestDatabase.directory();Files.createDirectories(directory.resolve("h2"));Files.writeString(directory.resolve("h2/.initialized"),"schema=1");
        try (var context=new GenericApplicationContext()) {
            context.setEnvironment(new MockEnvironment().withProperty("studio.data-directory",directory.toString())
                .withProperty("spring.datasource.url","jdbc:h2:file:"+directory.resolve("h2/ai_running_studio").toString().replace('\\','/')+";DB_CLOSE_ON_EXIT=FALSE"));
            assertThrows(IllegalStateException.class,()->new DatabasePathInitializer().initialize(context));
            assertFalse(Files.exists(directory.resolve("h2/ai_running_studio.mv.db")));
        }
    }
}
