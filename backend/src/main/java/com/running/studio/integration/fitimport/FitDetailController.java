package com.running.studio.integration.fitimport;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/activities/{id}/fit-detail")
public class FitDetailController {
    private final FitDetailService service;
    public FitDetailController(FitDetailService service) { this.service = service; }
    @GetMapping public ApiResponse<FitDetailService.View> get(Authentication auth, @PathVariable Long id) {
        return ApiResponse.success(service.get(CurrentUser.id(auth), id));
    }
}
