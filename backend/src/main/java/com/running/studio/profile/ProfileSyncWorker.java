package com.running.studio.profile;

import com.running.studio.integration.coros.*;
import com.running.studio.security.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.condition.*;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.util.concurrent.*;

@Component @ConditionalOnWebApplication(type=ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix="studio.profile",name="auto-sync-enabled",havingValue="true",matchIfMissing=true)
public class ProfileSyncWorker {
    private final UserProfileService profiles;private final ProfileDataMapper mapper;private final CorosService coros;private final CorosRepository snapshots;private final CorosSyncRepository bindings;private final LocalAccountService accounts;private final JdbcTemplate jdbc;private final ObjectMapper json;
    private final Set<Long> queued=ConcurrentHashMap.newKeySet();
    private final ExecutorService executor=Executors.newSingleThreadExecutor(action->{Thread thread=new Thread(action,"profile-auto-sync");thread.setDaemon(true);return thread;});
    public ProfileSyncWorker(UserProfileService profiles,ProfileDataMapper mapper,CorosService coros,CorosRepository snapshots,CorosSyncRepository bindings,LocalAccountService accounts,JdbcTemplate jdbc,ObjectMapper json){this.profiles=profiles;this.mapper=mapper;this.coros=coros;this.snapshots=snapshots;this.bindings=bindings;this.accounts=accounts;this.jdbc=jdbc;this.json=json;}
    @EventListener public void login(UserLoggedIn event){queue(event.userId());}
    @EventListener public void authorized(CorosService.Authorized event){queue(event.user());}
    @EventListener(ApplicationReadyEvent.class) public void ready(){poll();}
    @Scheduled(initialDelay=60000,fixedDelay=60000) public void poll(){for(long[] binding:bindings.authorized())queue(binding[0]);}
    private void queue(Long user){if(!queued.add(user))return;executor.execute(()->{try{synchronize(user);}catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Profile sync deferred for user {}: {}",user,e.getClass().getSimpleName());}finally{queued.remove(user);}});}
    void synchronize(Long user){if(!accounts.canSync(user))return;for(long[] binding:bindings.authorized())if(binding[0]==user){long device=binding[1];
        var cached=jdbc.query("SELECT response_json FROM coros_data_snapshot WHERE user_id=? AND device_config_id=? AND tool_name='queryUserInfo' ORDER BY captured_at DESC LIMIT 1",(row,index)->row.getString(1),user,device);
        if(!cached.isEmpty())try{profiles.applyDevice(user,mapper.map(json.readTree(cached.get(0))));}catch(Exception ignored){}
        jdbc.update("INSERT INTO user_profile_sync(device_config_id,user_id) SELECT ?,? WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM user_profile_sync) _seed WHERE device_config_id=?)",device,user,device);
        if(jdbc.update("UPDATE user_profile_sync SET status='IN_PROGRESS',next_attempt_at=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL 5 MINUTE),updated_at=CURRENT_TIMESTAMP WHERE device_config_id=? AND user_id=? AND next_attempt_at<=CURRENT_TIMESTAMP(3)",device,user)!=1)continue;
        try{var raw=coros.invoke(user,device,"queryUserInfo",Map.of());snapshots.snapshot(UUID.randomUUID().toString(),user,device,"queryUserInfo","{}",json.writeValueAsString(raw));profiles.applyDevice(user,mapper.map(raw));jdbc.update("UPDATE user_profile_sync SET status='AVAILABLE',next_attempt_at=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL 1 DAY),updated_at=CURRENT_TIMESTAMP WHERE device_config_id=? AND user_id=?",device,user);}
        catch(Exception e){jdbc.update("UPDATE user_profile_sync SET status='RETRY',next_attempt_at=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL 15 MINUTE),updated_at=CURRENT_TIMESTAMP WHERE device_config_id=? AND user_id=?",device,user);}
    }}
    @PreDestroy public void stop(){executor.shutdownNow();}
}
