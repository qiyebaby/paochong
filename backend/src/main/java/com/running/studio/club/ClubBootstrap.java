package com.running.studio.club;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** 启动时为存量普通用户回填跑友编码；失败不阻断启动，首次进入跑团中心时仍会补生成。 */
@Component
public class ClubBootstrap implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(ClubBootstrap.class);
    private final ClubService club;

    public ClubBootstrap(ClubService club) { this.club = club; }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int created = club.backfillRunnerCodes();
            if (created > 0) LOG.info("Runner codes backfilled for {} existing users", created);
        } catch (Exception e) {
            LOG.warn("Runner code backfill deferred: {}", e.getClass().getSimpleName());
        }
    }
}
