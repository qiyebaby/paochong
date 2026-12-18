package com.running.studio.integration.coros;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/devices/{id}/coros/sync")
public class CorosSyncController {
    public record Settings(@NotNull Boolean autoEnabled,@Min(5) @Max(1440) int intervalMinutes,@Min(0) @Max(36600) int historyDays) {}
    public record Range(String startDate,String endDate,Integer limit,Integer days,Boolean all) {}
    private final CorosSyncService service;
    public CorosSyncController(CorosSyncService service){this.service=service;}
    @GetMapping public ApiResponse<ObjectNode> get(Authentication auth,@PathVariable Long id){return ApiResponse.success(service.view(CurrentUser.id(auth),id));}
    @PutMapping("/settings") public ApiResponse<ObjectNode> settings(Authentication auth,@PathVariable Long id,@Valid @RequestBody Settings input){return ApiResponse.success(service.settings(CurrentUser.id(auth),id,input.autoEnabled(),input.intervalMinutes(),input.historyDays()));}
    @PostMapping public ApiResponse<ObjectNode> sync(Authentication auth,@PathVariable Long id,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody(required=false) Range input){return ApiResponse.success(service.request(CurrentUser.id(auth),id,input==null?null:input.startDate(),input==null?null:input.endDate(),key,input==null?null:new com.running.studio.integration.SyncScope(input.limit(),input.days(),input.all())));}
}
