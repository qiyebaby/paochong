package com.running.studio.admin.club;

import com.running.studio.club.ClubMemberService;
import com.running.studio.common.ApiException;
import com.running.studio.common.ApiResponse;
import com.running.studio.security.StudioPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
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

/** 管理端跑团管理接口。需管理员且具备 club:admin 权限。 */
@RestController
@RequestMapping("/api/admin/clubs")
public class AdminClubController {
    private final AdminClubService service;
    private final ClubMemberService members;

    public AdminClubController(AdminClubService service, ClubMemberService members) {
        this.service = service;
        this.members = members;
    }

    public record PinInput(@NotNull(message = "请指定是否置顶") Boolean pinned) {}
    public record HeatInput(@NotNull(message = "请填写热度值")
                            @Min(value = 0, message = "热度值需在 0–100000 之间")
                            @Max(value = 100000, message = "热度值需在 0–100000 之间") Integer heatValue) {}

    private StudioPrincipal actor(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof StudioPrincipal principal))
            throw new ApiException(401, "请先登录");
        boolean allowed = "ADMIN".equals(principal.getRole()) && principal.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("club:admin"));
        if (!allowed) throw new ApiException(403, "没有跑团管理权限");
        return principal;
    }

    @GetMapping
    public ApiResponse<AdminClubService.Page> list(Authentication auth,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Boolean pinned,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        actor(auth);
        return ApiResponse.success(service.list(keyword, status, pinned, sort, page, pageSize));
    }

    @GetMapping("/{id}")
    public ApiResponse<AdminClubService.Detail> detail(Authentication auth, @PathVariable long id) {
        actor(auth);
        return ApiResponse.success(service.detailWithMembers(id));
    }

    @GetMapping("/{id}/members")
    public ApiResponse<List<AdminClubService.MemberRow>> members(Authentication auth, @PathVariable long id) {
        actor(auth);
        return ApiResponse.success(service.members(id));
    }

    @PutMapping("/{id}/pin")
    public ApiResponse<AdminClubService.Row> pin(Authentication auth, @PathVariable long id,
            @Valid @RequestBody PinInput input) {
        var admin = actor(auth);
        return ApiResponse.success(service.setPinned(admin.getId(), id, input.pinned()));
    }

    @PutMapping("/{id}/heat")
    public ApiResponse<AdminClubService.Row> heat(Authentication auth, @PathVariable long id,
            @Valid @RequestBody HeatInput input) {
        var admin = actor(auth);
        return ApiResponse.success(service.setHeat(admin.getId(), id, input.heatValue()));
    }

    /** 解散跑团：输入完整跑团名称二次确认，级联清理成员/申请/邀请等，不删成员运动记录。 */
    @PostMapping("/{id}/dissolve")
    public ApiResponse<ClubMemberService.JoinResult> dissolve(Authentication auth, @PathVariable long id,
            @Valid @RequestBody(required = false) ClubMemberService.DissolveInput input) {
        var admin = actor(auth);
        return ApiResponse.success(members.dissolveAsAdmin(admin.getId(), id, input));
    }
}
