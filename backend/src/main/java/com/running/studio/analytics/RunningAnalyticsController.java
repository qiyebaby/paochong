package com.running.studio.analytics;
import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/analytics")
public class RunningAnalyticsController {
    private final RunningAnalyticsService service;
    public RunningAnalyticsController(RunningAnalyticsService service){this.service=service;}
    @GetMapping("/running-overview") public ApiResponse<RunningAnalyticsService.Overview> overview(Authentication auth,
        @RequestParam(defaultValue="30D") String range,@RequestParam(defaultValue="Asia/Shanghai") String timezone,@RequestParam(required=false) String provider){
        return ApiResponse.success(service.overview(CurrentUser.id(auth),range,timezone,provider));
    }
}
