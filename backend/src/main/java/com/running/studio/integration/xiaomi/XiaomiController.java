package com.running.studio.integration.xiaomi;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 小米运动健康实验同步接口：扫码登录 + 手动同步。非官方协议，可能失效。 */
@RestController
public class XiaomiController {
    private final XiaomiService service;
    public XiaomiController(XiaomiService service) { this.service = service; }

    @GetMapping("/api/devices/{id}/xiaomi/status")
    public ApiResponse<Map<String, Object>> status(Authentication auth, @PathVariable Long id) {
        return ApiResponse.success(service.status(CurrentUser.id(auth), id));
    }

    @PostMapping("/api/devices/{id}/xiaomi/qr")
    public ApiResponse<Map<String, Object>> startQr(Authentication auth, @PathVariable Long id) {
        return ApiResponse.success(service.startQr(CurrentUser.id(auth), id));
    }

    @GetMapping("/api/devices/{id}/xiaomi/qr/{sessionId}")
    public ApiResponse<Map<String, Object>> qrStatus(Authentication auth, @PathVariable Long id,
                                                     @PathVariable String sessionId) {
        return ApiResponse.success(service.qrStatus(CurrentUser.id(auth), id, sessionId));
    }

    @PostMapping("/api/devices/{id}/xiaomi/sync")
    public ApiResponse<Map<String, Object>> sync(Authentication auth, @PathVariable Long id, @RequestBody(required=false) com.running.studio.integration.SyncScope scope) {
        return ApiResponse.success(service.sync(CurrentUser.id(auth), id, scope));
    }
}
