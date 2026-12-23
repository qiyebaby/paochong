package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.running.studio.system.entity.SystemSetting;
import com.running.studio.system.mapper.SystemSettingMapper;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PersistenceIntegrationTest {
    @Test
    void writesAndReadsAfterCompleteContextRestartWithoutDuplicateSeeds() {
        var directory = TestDatabase.directory(); String password = UUID.randomUUID().toString(); String value = UUID.randomUUID().toString();
        try (var first = TestDatabase.open(directory, password)) {
            var mapper = first.getBean(SystemSettingMapper.class); var item = new SystemSetting();
            item.setSettingKey("test.persisted"); item.setSettingValue(value); item.setUpdatedAt(LocalDateTime.now());
            long baseline = mapper.selectCount(null);
            assertEquals(1, mapper.insert(item)); assertNotNull(item.getId());
            assertEquals(baseline + 1, mapper.selectCount(null));
        }
        try (var second = TestDatabase.open(directory, password)) {
            var mapper = second.getBean(SystemSettingMapper.class);
            assertEquals(value, mapper.selectOne(new LambdaQueryWrapper<SystemSetting>().eq(SystemSetting::getSettingKey, "test.persisted")).getSettingValue());
            assertTrue(mapper.selectCount(null) >= 2);
            assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> {
                var duplicate = new SystemSetting(); duplicate.setSettingKey("test.persisted"); duplicate.setSettingValue("duplicate"); duplicate.setUpdatedAt(LocalDateTime.now()); mapper.insert(duplicate);
            });
        }
    }
}
