package com.running.studio.integration.coros;
import jakarta.annotation.PreDestroy;
import com.running.studio.activity.route.ActivityRouteRepository;
import com.running.studio.activity.route.ActivityRouteService;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
@Component @ConditionalOnProperty(prefix="studio.coros",name="auto-sync-enabled",havingValue="true",matchIfMissing=true)
@ConditionalOnWebApplication(type=ConditionalOnWebApplication.Type.SERVLET)
public class CorosSyncWorker {
    private static final Logger LOG=LoggerFactory.getLogger(CorosSyncWorker.class);
    private final com.running.studio.security.LocalAccountService accounts;private final CorosSyncRepository repository;private final CorosSyncService sync;private final CorosDetailService details;private final CorosSyncRecovery recovery;
    private final ExecutorService executor=Executors.newSingleThreadExecutor(r->{Thread thread=new Thread(r,"coros-auto-sync");thread.setDaemon(true);return thread;});
    private final AtomicBoolean busy=new AtomicBoolean();private int stage;private volatile boolean initialized;
    private final CorosLocalBackfill backfill;private final ActivityRouteRepository routeRepository;private final ActivityRouteService routes;
    private final ExecutorService io=Executors.newFixedThreadPool(2,r->{Thread thread=new Thread(r,"coros-fit-sync");thread.setDaemon(true);return thread;});
    public CorosSyncWorker(CorosSyncRepository repository,CorosSyncService sync,CorosDetailService details,CorosSyncRecovery recovery,com.running.studio.security.LocalAccountService accounts,CorosLocalBackfill backfill,ActivityRouteRepository routeRepository,ActivityRouteService routes){this.accounts=accounts;this.repository=repository;this.sync=sync;this.details=details;this.recovery=recovery;this.backfill=backfill;this.routeRepository=routeRepository;this.routes=routes;}
    @EventListener(ApplicationReadyEvent.class) public void ready(){try{LOG.info("COROS local migration: {}",backfill.run());}catch(Exception e){LOG.error("COROS local migration failed; background sync remains stopped",e);return;}repository.recover();for(long[] binding:repository.authorized())try{if(!accounts.canSync(binding[0]))continue;sync.state(binding[0],binding[1]);int retried=repository.retryLegacyDetails(binding[0],binding[1]);if(retried>0)LOG.info("COROS legacy detail records requeued: {}",retried);recovery.recover(binding[0],binding[1]);sync.resume(binding[0],binding[1]);}catch(Exception e){LOG.warn("COROS startup recovery deferred for device {}: {}",binding[1],e.getClass().getSimpleName());}initialized=true;}
    @EventListener public void authorized(CorosService.Authorized event){try{sync.authorized(event.user(),event.device());}catch(Exception e){LOG.warn("COROS authorized but initial sync queue needs retry: {}",e.getClass().getSimpleName());}}
    @Scheduled(initialDelayString="${studio.coros.poll-interval-ms:5000}",fixedDelayString="${studio.coros.poll-interval-ms:5000}") public void poll(){if(!initialized||!busy.compareAndSet(false,true))return;executor.execute(()->{try{cycle();}finally{busy.set(false);}});}
    void cycle(){for(long[] binding:repository.authorized())try{step(binding[0],binding[1]);}catch(Exception e){LOG.warn("COROS background step deferred for device {}: {}",binding[1],e.getClass().getSimpleName());}stage=(stage+1)%3;}
    void step(Long user,Long device){if(!accounts.canSync(user))return;var state=sync.state(user,device);if(state.data().path("pauseManual").asBoolean(false))return;if(!state.autoEnabled()&&(!state.data().path("mode").asText().startsWith("MANUAL")||(state.data().path("pendingDates").isEmpty()&&repository.pendingDetailCount(user,device)==0&&routeRepository.pendingCount(user,device)==0)))return;var pending=repository.pendingDetails(user,device);var pendingRoutes=routeRepository.pending(user,device,2);if(stage==1&&!pending.isEmpty()){for(Long activity:pending.stream().limit(5).toList()){var result=details.refresh(user,activity,false);sync.detailResult(user,device,result.status().equals("COMPLETE")||result.status().equals("NOT_SUPPORTED"));}}else if(stage==2&&!pendingRoutes.isEmpty())routes.synchronizeBatch(user,device,pendingRoutes,io);else sync.step(user,device);}
    @PreDestroy public void stop(){initialized=false;executor.shutdownNow();io.shutdownNow();}
}
