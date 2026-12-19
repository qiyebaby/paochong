package com.running.studio.club;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 跑团中心接口；访问需 club:access + running:access（见 SecurityConfiguration）。 */
@RestController
@RequestMapping("/api/club")
public class ClubController {
    private final ClubService club;

    public ClubController(ClubService club) { this.club = club; }

    @GetMapping("/me")
    public ApiResponse<ClubService.Me> me(Authentication auth) {
        return ApiResponse.success(club.me(CurrentUser.id(auth)));
    }

    @GetMapping("/runners/search")
    public ApiResponse<List<ClubService.Runner>> search(Authentication auth, @RequestParam String keyword) {
        return ApiResponse.success(club.search(CurrentUser.id(auth), keyword));
    }

    @GetMapping("/sharing")
    public ApiResponse<ClubService.Sharing> sharing(Authentication auth) {
        return ApiResponse.success(club.sharing(CurrentUser.id(auth)));
    }

    @PutMapping("/sharing")
    public ApiResponse<ClubService.Sharing> updateSharing(Authentication auth, @Valid @RequestBody ClubService.Sharing input) {
        return ApiResponse.success(club.updateSharing(CurrentUser.id(auth), input));
    }
}
