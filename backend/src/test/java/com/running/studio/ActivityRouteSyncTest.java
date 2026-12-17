package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.route.*;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.admin.PlatformPolicyService;
import com.running.studio.common.ApiException;
import com.running.studio.config.StudioProperties;
import com.running.studio.integration.coros.*;
import com.running.studio.security.LocalAccountService;
import org.junit.jupiter.api.Test;

class ActivityRouteSyncTest {
    @Test void missingOfficialFitToolIsTerminalInsteadOfRetriedForever(){
        var activities=mock(ActivityService.class);var accounts=mock(LocalAccountService.class);var platforms=mock(PlatformPolicyService.class);var repository=mock(ActivityRouteRepository.class);var coros=mock(CorosService.class);var json=new ObjectMapper();
        var record=new RunningActivity();record.setId(10L);record.setDeviceConfigId(2L);record.setExternalSportType(100);record.setExternalActivityId("official-id");when(activities.owned(1L,10L)).thenReturn(record);when(accounts.canSync(1L)).thenReturn(true);when(coros.invoke(eq(1L),eq(2L),eq("queryActivityFitFileDownloadUrls"),anyMap())).thenThrow(new ApiException(409,"当前授权未提供工具：queryActivityFitFileDownloadUrls"));
        var routes=new ActivityRouteService(activities,accounts,platforms,json,new StudioProperties(TestDatabase.directory(),false),repository,coros,mock(CorosRepository.class),new CorosFitLinks(json));
        var result=routes.synchronize(1L,10L);assertEquals("NOT_SUPPORTED",result.status());assertNull(result.retryAfter());verify(repository).save(1L,10L,result);
    }
}
