package com.running.studio.integration.huawei;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/activities/{id}/huawei-detail")
public class HuaweiDetailController {
    private final HuaweiDetailService service;
    public HuaweiDetailController(HuaweiDetailService service) { this.service = service; }
    @GetMapping public ApiResponse<HuaweiDetailService.View> get(Authentication auth, @PathVariable Long id) {
        return ApiResponse.success(service.get(CurrentUser.id(auth), id));
    }
}
