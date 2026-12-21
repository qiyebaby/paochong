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
    private final MapSettingsService settings;private final AmapGateway gateway;private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    public SystemSettingsController(MapSettingsService settings,AmapGateway gateway,org.springframework.jdbc.core.JdbcTemplate jdbc){this.settings=settings;this.gateway=gateway;this.jdbc=jdbc;}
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
    public record PublicOriginUpdate(@Size(max=200) String publicOrigin) {}
    @GetMapping("/api/admin/settings/public-origin") public ApiResponse<java.util.Map<String,String>> publicOrigin(Authentication auth){admin(auth,"settings:read");var v=jdbc.query("SELECT setting_value FROM sys_setting WHERE setting_key='studio.public-origin'",(r,i)->r.getString(1));return ApiResponse.success(java.util.Map.of("publicOrigin",v.isEmpty()||v.get(0)==null?"":v.get(0)));}
    @PutMapping("/api/admin/settings/public-origin") public ApiResponse<java.util.Map<String,String>> publicOrigin(Authentication auth,@Valid @RequestBody PublicOriginUpdate input){admin(auth,"settings:write");String value=input.publicOrigin()==null?"":input.publicOrigin().trim().replaceAll("/+$","");if(!value.isEmpty()){java.net.URI uri;try{uri=java.net.URI.create(value);}catch(Exception e){throw new ApiException(400,"公开访问地址格式不对，示例 https://run.example.com");}boolean ok="https".equals(uri.getScheme())||("http".equals(uri.getScheme())&&("localhost".equals(uri.getHost())||"127.0.0.1".equals(uri.getHost())));if(!ok||uri.getHost()==null)throw new ApiException(400,"公开访问地址须为 https 域名（或 http://localhost），留空表示自动识别");value=uri.getScheme()+"://"+uri.getAuthority();}
      int changed=jdbc.update("UPDATE sys_setting SET setting_value=?,updated_at=CURRENT_TIMESTAMP WHERE setting_key='studio.public-origin'",value);
      if(changed==0)jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) SELECT COALESCE(MAX(id),0)+1,'studio.public-origin',? FROM sys_setting",value);
      return ApiResponse.success(java.util.Map.of("publicOrigin",value));}
    @GetMapping("/api/maps/config") public ResponseEntity<ApiResponse<MapSettingsService.Runtime>> runtime(){return ResponseEntity.ok().header("Cache-Control","no-store").body(ApiResponse.success(settings.runtime()));}
    @GetMapping("/_AMapService/**") public ResponseEntity<byte[]> proxy(HttpServletRequest request){String path=request.getRequestURI().substring("/_AMapService".length());var reply=gateway.proxy(path,request.getParameterMap());return ResponseEntity.ok().header("Content-Type",reply.contentType()).header("Cache-Control","private, max-age=60").body(reply.body());}
}
