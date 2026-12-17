package com.running.studio.integration.coros;
import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/activities/{id}/coros-detail")
public class CorosDetailController {
    private final CorosDetailService service;
    public CorosDetailController(CorosDetailService service){this.service=service;}
    @GetMapping public ApiResponse<CorosDetailService.View> get(Authentication auth,@PathVariable Long id){return ApiResponse.success(service.get(CurrentUser.id(auth),id));}
    @PostMapping public ApiResponse<CorosDetailService.View> refresh(Authentication auth,@PathVariable Long id){return ApiResponse.success(service.refresh(CurrentUser.id(auth),id,false));}
    @PostMapping("/fit-links") public ApiResponse<CorosDetailService.View> fits(Authentication auth,@PathVariable Long id){return ApiResponse.success(service.get(CurrentUser.id(auth),id));}
}
