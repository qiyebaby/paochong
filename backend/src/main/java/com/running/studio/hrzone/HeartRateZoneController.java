package com.running.studio.hrzone;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import jakarta.validation.constraints.Positive;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/activities")
public class HeartRateZoneController {
    private final HeartRateZoneService service;
    public HeartRateZoneController(HeartRateZoneService service) { this.service = service; }

    @GetMapping("/{id}/heart-rate-zones")
    public ApiResponse<HeartRateZoneEngine.Result> zones(Authentication auth, @PathVariable @Positive Long id) {
        return ApiResponse.success(service.forActivity(CurrentUser.id(auth), id));
    }
}
