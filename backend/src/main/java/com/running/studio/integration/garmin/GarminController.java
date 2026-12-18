package com.running.studio.integration.garmin;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 佳明 Personal API：密钥连接（加密保存）+ 运动记录同步。 */
@RestController
public class GarminController {
    private final GarminService service;
    public GarminController(GarminService service) { this.service = service; }
    public record Connect(@NotBlank @Size(max = 512) String apiKey, String region) {}

    @GetMapping("/api/devices/{id}/garmin/status")
    public ApiResponse<Map<String, Object>> status(Authentication auth, @PathVariable Long id) {
        return ApiResponse.success(service.status(CurrentUser.id(auth), id));
    }
    @PostMapping("/api/devices/{id}/garmin/connect")
    public ApiResponse<Map<String, Object>> connect(Authentication auth, @PathVariable Long id,
                                                   @Valid @RequestBody Connect input) {
        return ApiResponse.success(service.connect(CurrentUser.id(auth), id, input.apiKey(), input.region()));
    }
    /** 兼容旧测试入口：等同连接保存。 */
    @PostMapping("/api/devices/{id}/garmin/test-key")
    public ApiResponse<Map<String, Object>> testKey(Authentication auth, @PathVariable Long id,
                                                   @Valid @RequestBody Connect input) {
        return ApiResponse.success(service.connect(CurrentUser.id(auth), id, input.apiKey(), input.region()));
    }
    @PostMapping("/api/devices/{id}/garmin/sync")
    public ApiResponse<Map<String, Object>> sync(Authentication auth, @PathVariable Long id, @RequestBody(required=false) com.running.studio.integration.SyncScope scope) {
        return ApiResponse.success(service.sync(CurrentUser.id(auth), id, scope));
    }
}
