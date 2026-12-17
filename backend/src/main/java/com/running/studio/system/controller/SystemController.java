package com.running.studio.system.controller;

import com.running.studio.common.ApiResponse;
import com.running.studio.system.service.SystemService;
import java.sql.SQLException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SystemController {
    private final SystemService service;
    public SystemController(SystemService service) { this.service = service; }
    @GetMapping("/api/health") public ApiResponse<Map<String, Object>> health() throws SQLException { return ApiResponse.success(service.health()); }
    @GetMapping("/api/system/info") public ApiResponse<Map<String, Object>> info() throws SQLException { return ApiResponse.success(service.info()); }
}
