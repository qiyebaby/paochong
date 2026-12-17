package com.running.studio.integration.coros;

import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.route.*;
import com.running.studio.security.LocalAccountService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class CorosSyncWorkerTest {
    @Test void backgroundWorkerFetchesDetailsAndRoutesWithoutAnyPageRequest()throws Exception{
        var repository=mock(CorosSyncRepository.class);var sync=mock(CorosSyncService.class);var details=mock(CorosDetailService.class);var recovery=mock(CorosSyncRecovery.class);var accounts=mock(LocalAccountService.class);var backfill=mock(CorosLocalBackfill.class);var routes=mock(ActivityRouteService.class);var routeRepository=mock(ActivityRouteRepository.class);
        var data=new ObjectMapper().createObjectNode();data.put("mode","HISTORY").putArray("pendingDates");when(sync.state(1L,2L)).thenReturn(new CorosSyncRepository.State(1L,2L,true,15,90,data,"SUCCEEDED",Instant.now(),0));when(repository.authorized()).thenReturn(List.of(new long[]{1,2}));when(accounts.canSync(1L)).thenReturn(true);when(repository.pendingDetails(1L,2L)).thenReturn(List.of(10L));when(routeRepository.pending(1L,2L,2)).thenReturn(List.of(10L));var result=mock(CorosDetailService.View.class);when(result.status()).thenReturn("COMPLETE");when(details.refresh(1L,10L,false)).thenReturn(result);
        var worker=new CorosSyncWorker(repository,sync,details,recovery,accounts,backfill,routeRepository,routes);
        try{worker.ready();worker.cycle();verify(sync,times(1)).step(1L,2L);worker.cycle();verify(details,times(1)).refresh(1L,10L,false);worker.cycle();verify(routes,times(1)).synchronizeBatch(eq(1L),eq(2L),eq(List.of(10L)),any());verify(backfill).run();}finally{worker.stop();}
    }
}
