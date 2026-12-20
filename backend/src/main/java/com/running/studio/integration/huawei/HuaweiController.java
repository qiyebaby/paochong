package com.running.studio.integration.huawei;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 华为运动健康实验同步接口：授权链接 + 粘贴回调 + 手动同步。非官方协议，可能失效。 */
@RestController
public class HuaweiController {
    private final HuaweiService service;
    private final HuaweiTrainingCampService trainingCamp;
    public HuaweiController(HuaweiService service, HuaweiTrainingCampService trainingCamp) {
        this.service = service; this.trainingCamp = trainingCamp;
    }

    @GetMapping("/api/devices/{id}/huawei/status")
    public ApiResponse<Map<String, Object>> status(Authentication auth, @PathVariable Long id) {
        return ApiResponse.success(service.status(CurrentUser.id(auth), id));
    }

    @PostMapping("/api/devices/{id}/huawei/authorize-url")
    public ApiResponse<Map<String, Object>> authorizeUrl(Authentication auth, @PathVariable Long id) {
        return ApiResponse.success(service.authorizeUrl(CurrentUser.id(auth), id));
    }

    @PostMapping("/api/devices/{id}/huawei/connect")
    public ApiResponse<Map<String, Object>> connect(Authentication auth, @PathVariable Long id,
                                                   @RequestBody Map<String, String> body) {
        return ApiResponse.success(service.connect(CurrentUser.id(auth), id, body.getOrDefault("answer", "")));
    }

    @PostMapping("/api/devices/{id}/huawei/sync")
    public ApiResponse<Map<String, Object>> sync(Authentication auth, @PathVariable Long id, @RequestBody(required=false) com.running.studio.integration.SyncScope scope) {
        return ApiResponse.success(service.sync(CurrentUser.id(auth), id, scope));
    }

    @GetMapping("/api/devices/{id}/huawei/trainingcamp/status")
    public ApiResponse<Map<String, Object>> tcStatus(Authentication auth, @PathVariable Long id) {
        return ApiResponse.success(trainingCamp.status(CurrentUser.id(auth), id));
    }

    @PostMapping("/api/devices/{id}/huawei/trainingcamp/connect")
    public ApiResponse<Map<String, Object>> tcConnect(Authentication auth, @PathVariable Long id,
                                                     @RequestBody Map<String, String> body) {
        return ApiResponse.success(trainingCamp.connect(CurrentUser.id(auth), id, body.getOrDefault("headers", "")));
    }

    @PostMapping("/api/devices/{id}/huawei/trainingcamp/sync")
    public ApiResponse<Map<String, Object>> tcSync(Authentication auth, @PathVariable Long id,
                                                  @RequestBody(required=false) com.running.studio.integration.SyncScope scope) {
        return ApiResponse.success(trainingCamp.sync(CurrentUser.id(auth), id, scope));
    }
}
