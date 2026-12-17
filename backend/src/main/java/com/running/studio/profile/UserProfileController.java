package com.running.studio.profile;
import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@RestController @RequestMapping("/api/profile")
public class UserProfileController {
    private final UserProfileService profiles;
    public UserProfileController(UserProfileService profiles){this.profiles=profiles;}
    @GetMapping public ApiResponse<UserProfileService.View> get(Authentication auth){return ApiResponse.success(profiles.get(CurrentUser.id(auth)));}
    @PutMapping public ApiResponse<UserProfileService.View> save(Authentication auth,@Valid @RequestBody UserProfileService.Write input){return ApiResponse.success(profiles.save(CurrentUser.id(auth),input));}
    @PostMapping("/reminder") public ApiResponse<Map<String,Boolean>> reminder(Authentication auth){return ApiResponse.success(Map.of("show",profiles.claimReminder(CurrentUser.id(auth))));}
}
