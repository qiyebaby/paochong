package com.running.studio.admin.settings;

import com.running.studio.admin.AdminService;
import com.running.studio.common.ApiException;
import com.running.studio.common.ApiResponse;
import com.running.studio.security.StudioPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
public class SystemSettingsController {
    private final MapSettingsService settings;private final AmapGateway gateway;
    public SystemSettingsController(MapSettingsService settings,AmapGateway gateway){this.settings=settings;this.gateway=gateway;}
    public record Update(@NotNull Boolean enabled,@Size(max=64) String apiKey,@Size(max=64) String securityCode,@Min(0) long revision) {}
    public record DisplayUpdate(@NotBlank @Pattern(regexp="SIMPLE|STANDARD|AUTO|DARK|ROUTE_ONLY") String mode,@Min(0) long revision) {}
    public record DownloadsUpdate(@NotNull Boolean autoEnabled,@Min(1) @Max(50) int dailyLimit,@Min(0) long revision) {}
    private StudioPrincipal admin(Authentication auth,String permission){if(auth==null||!(auth.getPrincipal() instanceof StudioPrincipal actor))throw new ApiException(401,"请先登录");AdminService.require(actor,permission);return actor;}
    @GetMapping("/api/admin/settings/maps") public ApiResponse<MapSettingsService.View> get(Authentication auth){admin(auth,"settings:read");return ApiResponse.success(settings.view());}
    @PutMapping("/api/admin/settings/maps") public ApiResponse<MapSettingsService.View> update(Authentication auth,@Valid @RequestBody Update input){return ApiResponse.success(settings.update(admin(auth,"settings:write").getId(),input.enabled(),input.apiKey(),input.securityCode(),input.revision()));}
    @PostMapping("/api/admin/settings/maps/verify") public ApiResponse<AmapGateway.Verification> verify(Authentication auth){admin(auth,"settings:write");return ApiResponse.success(gateway.verify());}
    @GetMapping("/api/admin/settings/activity-map") public ApiResponse<MapSettingsService.Display> display(Authentication auth){admin(auth,"settings:read");return ApiResponse.success(settings.display());}
    @PutMapping("/api/admin/settings/activity-map") public ApiResponse<MapSettingsService.Display> display(Authentication auth,@Valid @RequestBody DisplayUpdate input){return ApiResponse.success(settings.updateDisplay(admin(auth,"settings:write").getId(),input.mode(),input.revision()));}
    @GetMapping("/api/admin/settings/activity-map-detail") public ApiResponse<MapSettingsService.Display> detailDisplay(Authentication auth){admin(auth,"settings:read");return ApiResponse.success(settings.detailDisplay());}
    @PutMapping("/api/admin/settings/activity-map-detail") public ApiResponse<MapSettingsService.Display> detailDisplay(Authentication auth,@Valid @RequestBody DisplayUpdate input){return ApiResponse.success(settings.updateDetailDisplay(admin(auth,"settings:write").getId(),input.mode(),input.revision()));}
    @GetMapping("/api/admin/settings/activity-download") public ApiResponse<MapSettingsService.Downloads> downloads(Authentication auth){admin(auth,"settings:read");return ApiResponse.success(settings.downloads());}
    @PutMapping("/api/admin/settings/activity-download") public ApiResponse<MapSettingsService.Downloads> downloads(Authentication auth,@Valid @RequestBody DownloadsUpdate input){return ApiResponse.success(settings.updateDownloads(admin(auth,"settings:write").getId(),input.autoEnabled(),input.dailyLimit(),input.revision()));}
    @GetMapping("/api/maps/config") public ResponseEntity<ApiResponse<MapSettingsService.Runtime>> runtime(){return ResponseEntity.ok().header("Cache-Control","no-store").body(ApiResponse.success(settings.runtime()));}
    @GetMapping("/_AMapService/**") public ResponseEntity<byte[]> proxy(HttpServletRequest request){String path=request.getRequestURI().substring("/_AMapService".length());var reply=gateway.proxy(path,request.getParameterMap());return ResponseEntity.ok().header("Content-Type",reply.contentType()).header("Cache-Control","private, max-age=60").body(reply.body());}
}
