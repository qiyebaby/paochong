package com.running.studio.integration.garmin;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/activities/{id}/garmin-detail")
public class GarminDetailController {
    private final GarminDetailService service;
    public GarminDetailController(GarminDetailService service) { this.service = service; }
    @GetMapping public ApiResponse<GarminDetailService.View> get(Authentication auth, @PathVariable Long id) {
        return ApiResponse.success(service.get(CurrentUser.id(auth), id));
    }
}
