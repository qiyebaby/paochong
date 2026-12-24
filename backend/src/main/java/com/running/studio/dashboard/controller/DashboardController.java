package com.running.studio.dashboard.controller;

import com.running.studio.common.ApiResponse;
import com.running.studio.dashboard.service.DashboardService;
import com.running.studio.security.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DashboardController {
    private final DashboardService service;
    public DashboardController(DashboardService service) { this.service = service; }
    @GetMapping("/api/dashboard/overview")
    public ApiResponse<DashboardService.Overview> overview(Authentication auth,
        @RequestParam(defaultValue = "30D") String range) {
        return ApiResponse.success(service.overview(CurrentUser.id(auth), range));
    }
    @PutMapping("/api/dashboard/goals")
    public ApiResponse<DashboardService.Goals> updateGoals(Authentication auth,
        @RequestBody DashboardService.GoalsRequest request) {
        return ApiResponse.success(service.updateGoals(CurrentUser.id(auth), request));
    }
}
