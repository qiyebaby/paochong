package com.running.studio.activity.controller;

import com.running.studio.activity.dto.ActivityDtos.*;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.activity.service.ActivityService.Filter;
import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/activities")
public class ActivityController {
    private final ActivityService service;
    public ActivityController(ActivityService service) { this.service=service; }
    @GetMapping public ApiResponse<Page> list(Authentication auth,
        @RequestParam(defaultValue="1") @Min(1) @Max(1000000) int page,
        @RequestParam(defaultValue="20") @Min(1) @Max(100) int pageSize,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant start,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant end,
        @RequestParam(required=false) @DecimalMin("0") BigDecimal minDistanceM,
        @RequestParam(required=false) @DecimalMin("0") BigDecimal maxDistanceM,
        @RequestParam(required=false) String sportType,@RequestParam(required=false) String provider,
        @RequestParam(required=false) @Size(max=100) String keyword,
        @RequestParam(defaultValue="DATE") String sort,@RequestParam(defaultValue="DESC") String direction) {
        return ApiResponse.success(service.list(CurrentUser.id(auth),new Filter(page,pageSize,start,end,minDistanceM,maxDistanceM,sportType,provider,keyword,sort,direction)));
    }
    @GetMapping("/{id}") public ApiResponse<View> get(Authentication auth,@PathVariable @Positive Long id) { return ApiResponse.success(service.get(CurrentUser.id(auth),id)); }
    @PostMapping public ResponseEntity<ApiResponse<View>> create(Authentication auth,@Valid @RequestBody Write input) { return ResponseEntity.status(201).body(ApiResponse.success(service.create(CurrentUser.id(auth),input))); }
    @PutMapping("/{id}") public ApiResponse<View> update(Authentication auth,@PathVariable @Positive Long id,@Valid @RequestBody Write input) { return ApiResponse.success(service.update(CurrentUser.id(auth),id,input)); }
    @DeleteMapping("/{id}") public ApiResponse<Void> delete(Authentication auth,@PathVariable @Positive Long id,@RequestParam @Min(0) int version) { service.delete(CurrentUser.id(auth),id,version);return ApiResponse.success(null); }
}
