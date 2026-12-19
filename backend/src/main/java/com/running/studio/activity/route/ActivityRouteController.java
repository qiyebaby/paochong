package com.running.studio.activity.route;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

@RestController
public class ActivityRouteController {
    private final ActivityRouteService routes;
    public ActivityRouteController(ActivityRouteService routes){this.routes=routes;}
    @GetMapping("/api/activities/{id}/route") public ApiResponse<ActivityRouteService.View> get(Authentication auth,@PathVariable Long id){return ApiResponse.success(routes.get(CurrentUser.id(auth),id));}
    @GetMapping("/api/activities/{id}/samples") public ApiResponse<ActivityRouteService.Samples> samples(Authentication auth,@PathVariable Long id){return ApiResponse.success(routes.samples(CurrentUser.id(auth),id));}
    @GetMapping("/api/activities/{id}/fit") public ResponseEntity<Resource> fit(Authentication auth,@PathVariable Long id){var file=routes.original(CurrentUser.id(auth),id);return ResponseEntity.ok().header("Content-Type","application/octet-stream").header("Content-Disposition","attachment; filename=activity-"+id+file.getFileName().toString().substring(file.getFileName().toString().lastIndexOf('.'))).body(new FileSystemResource(file));}
}
