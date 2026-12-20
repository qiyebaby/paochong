package com.running.studio.device.controller;

import com.running.studio.common.ApiResponse;
import com.running.studio.device.dto.DeviceDtos.*;
import com.running.studio.device.service.*;
import com.running.studio.integration.ProviderRegistry;
import com.running.studio.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
public class DeviceController {
    private final DeviceService devices;private final DeviceSyncService sync;private final ProviderRegistry providers;private final ProviderPurgeService purge;
    private final com.running.studio.integration.coros.CorosSyncService corosSync;
    private final com.running.studio.integration.CurrentSourceAutoSyncService autoSync;
    public DeviceController(DeviceService devices,DeviceSyncService sync,ProviderRegistry providers,com.running.studio.integration.coros.CorosSyncService corosSync,ProviderPurgeService purge,com.running.studio.integration.CurrentSourceAutoSyncService autoSync){this.devices=devices;this.sync=sync;this.providers=providers;this.corosSync=corosSync;this.purge=purge;this.autoSync=autoSync;}
    @GetMapping("/api/devices/providers") public ApiResponse<List<ProviderRegistry.Descriptor>> providers(){return ApiResponse.success(providers.descriptors());}
    @GetMapping("/api/devices") public ApiResponse<DevicePage> list(Authentication auth,@RequestParam(defaultValue="1") @Min(1) @Max(1000000) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int pageSize,@RequestParam(required=false) String provider,@RequestParam(required=false) Boolean enabled,@RequestParam(required=false) @Size(max=100) String keyword){return ApiResponse.success(devices.list(CurrentUser.id(auth),page,pageSize,provider,enabled,keyword));}
    @PostMapping("/api/devices") public ResponseEntity<ApiResponse<DeviceView>> create(Authentication auth,@Valid @RequestBody Create input){return ResponseEntity.status(201).body(ApiResponse.success(devices.create(CurrentUser.id(auth),input)));}
    @GetMapping("/api/devices/{id}") public ApiResponse<DeviceView> get(Authentication auth,@PathVariable @Positive Long id){return ApiResponse.success(devices.get(CurrentUser.id(auth),id));}
    @PutMapping("/api/devices/{id}") public ApiResponse<DeviceView> update(Authentication auth,@PathVariable @Positive Long id,@Valid @RequestBody Update input){return ApiResponse.success(devices.update(CurrentUser.id(auth),id,input));}
    @DeleteMapping("/api/devices/{id}") public ApiResponse<Void> delete(Authentication auth,@PathVariable @Positive Long id,@RequestParam @Min(0) int version){devices.delete(CurrentUser.id(auth),id,version);return ApiResponse.success(null);}
    @GetMapping("/api/devices/{id}/authorization") public ApiResponse<AuthorizationView> authorization(Authentication auth,@PathVariable @Positive Long id){return ApiResponse.success(devices.authorization(CurrentUser.id(auth),id));}
    @PostMapping("/api/devices/{id}/sync-check") public ApiResponse<CheckResult> check(Authentication auth,@PathVariable @Positive Long id,@RequestHeader(value="Idempotency-Key",required=false) String key){return ApiResponse.success(sync.check(CurrentUser.id(auth),id,"READINESS_CHECK",key));}
    @PostMapping("/api/devices/{id}/sync") public ResponseEntity<ApiResponse<Object>> sync(Authentication auth,@PathVariable @Positive Long id,@RequestHeader(value="Idempotency-Key",required=false) String key){Long user=CurrentUser.id(auth);var device=devices.owned(user,id,false);if(device.getProviderCode().equals("COROS")&&device.getEnabled()&&devices.authorization(user,id).status().equals("AUTHORIZED"))return ResponseEntity.ok(ApiResponse.<Object>success(corosSync.request(user,id,null,null,key)));var result=sync.check(user,id,"ACTIVITY_SYNC",key);return ResponseEntity.status(409).body(new ApiResponse<>(409,"当前来源未满足同步条件",result,MDC.get("traceId"),Instant.now()));}
    @PostMapping("/api/devices/auto-sync") public ApiResponse<com.running.studio.integration.CurrentSourceAutoSyncService.Result> autoSync(Authentication auth){return ApiResponse.success(autoSync.trigger(CurrentUser.id(auth)));}
    @GetMapping("/api/devices/auto-sync") public ApiResponse<com.running.studio.integration.CurrentSourceAutoSyncService.Result> autoSyncStatus(Authentication auth){return ApiResponse.success(autoSync.status(CurrentUser.id(auth)));}
    @GetMapping("/api/devices/{id}/synced-count") public ApiResponse<java.util.Map<String,Object>> syncedCount(Authentication auth,@PathVariable @Positive Long id){return ApiResponse.success(purge.count(CurrentUser.id(auth),id));}
    @DeleteMapping("/api/devices/{id}/synced-data") public ApiResponse<java.util.Map<String,Object>> purgeSynced(Authentication auth,@PathVariable @Positive Long id){return ApiResponse.success(purge.purge(CurrentUser.id(auth),id));}
    @GetMapping("/api/devices/{id}/sync-logs") public ApiResponse<LogPage> deviceLogs(Authentication auth,@PathVariable @Positive Long id,@RequestParam(defaultValue="1") @Min(1) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int pageSize){return ApiResponse.success(sync.list(CurrentUser.id(auth),id,page,pageSize,null,null,null));}
    @GetMapping("/api/device-sync-logs") public ApiResponse<LogPage> logs(Authentication auth,@RequestParam(required=false) @Positive Long deviceId,@RequestParam(defaultValue="1") @Min(1) @Max(1000000) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int pageSize,@RequestParam(required=false) String provider,@RequestParam(required=false) String status,@RequestParam(required=false) String operation){return ApiResponse.success(sync.list(CurrentUser.id(auth),deviceId,page,pageSize,provider,status,operation));}
}
