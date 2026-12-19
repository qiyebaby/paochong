package com.running.studio.club;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
    private final ClubManagementService clubs;

    public ClubController(ClubService club, ClubManagementService clubs) { this.club = club; this.clubs = clubs; }

    @GetMapping("/me")
    public ApiResponse<ClubService.Me> me(Authentication auth) {
        return ApiResponse.success(club.me(CurrentUser.id(auth)));
    }

    @GetMapping("/runners/search")
    public ApiResponse<List<ClubService.Runner>> search(Authentication auth, @RequestParam String keyword) {
        return ApiResponse.success(club.search(CurrentUser.id(auth), keyword));
    }

    @GetMapping("/eligibility")
    public ApiResponse<ClubManagementService.Eligibility> eligibility(Authentication auth) {
        return ApiResponse.success(clubs.eligibility(CurrentUser.id(auth)));
    }

    @PostMapping("/clubs")
    public ApiResponse<ClubManagementService.ClubCard> create(Authentication auth,
            @Valid @RequestBody ClubManagementService.ClubInput input) {
        return ApiResponse.success(clubs.create(CurrentUser.id(auth), input));
    }

    @PutMapping("/clubs/{id}")
    public ApiResponse<ClubManagementService.ClubCard> update(Authentication auth, @PathVariable long id,
            @Valid @RequestBody ClubManagementService.ClubInput input) {
        return ApiResponse.success(clubs.update(CurrentUser.id(auth), id, input));
    }

    @GetMapping("/clubs")
    public ApiResponse<ClubManagementService.ClubPage> browse(Authentication auth,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "ALL") String sort,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String size,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "12") int pageSize) {
        return ApiResponse.success(clubs.browse(CurrentUser.id(auth), keyword, sort, region, size, page, pageSize));
    }

    @GetMapping("/clubs/mine")
    public ApiResponse<ClubManagementService.MyClubs> mine(Authentication auth) {
        return ApiResponse.success(clubs.mine(CurrentUser.id(auth)));
    }

    @GetMapping("/clubs/{id}")
    public ApiResponse<ClubManagementService.ClubCard> detail(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(clubs.detail(CurrentUser.id(auth), id));
    }

    @GetMapping("/regions")
    public ApiResponse<List<String>> regions(Authentication auth) {
        return ApiResponse.success(clubs.regions(CurrentUser.id(auth)));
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
