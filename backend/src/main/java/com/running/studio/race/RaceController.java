package com.running.studio.race;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 马拉松赛事日历接口；访问需 race:access + running:access。 */
@RestController
@RequestMapping("/api/races")
public class RaceController {
    private final RaceService races;
    private final RaceRouteService routes;
    public RaceController(RaceService races, RaceRouteService routes) { this.races = races; this.routes = routes; }

    @GetMapping
    public ApiResponse<RaceService.Board> board(Authentication auth,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) String province,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.success(races.board(CurrentUser.id(auth), month, province, level, status, keyword));
    }

    @GetMapping("/my")
    public ApiResponse<RaceService.MyRaces> my(Authentication auth) {
        return ApiResponse.success(races.my(CurrentUser.id(auth)));
    }

    @GetMapping("/{id}")
    public ApiResponse<RaceService.Detail> detail(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(races.detail(CurrentUser.id(auth), id));
    }

    @PostMapping("/{id}/favorite")
    public ApiResponse<Void> favorite(Authentication auth, @PathVariable long id,
            @RequestBody(required = false) Map<String, String> body) {
        // 收藏只保留布尔语义；旧客户端传的 kind（想跑/已报名）忽略，一律按收藏处理。
        races.favorite(CurrentUser.id(auth), id);
        return ApiResponse.success(null);
    }

    /** 赛事轨迹：组别 TAB 数据（实测主样本+样本数、官方图、我的可分享记录与分享状态）。 */
    @GetMapping("/{id}/route")
    public ApiResponse<RaceRouteService.RouteView> route(Authentication auth, @PathVariable long id) {
        return ApiResponse.success(routes.view(CurrentUser.id(auth), id));
    }

    public record ShareInput(String activityId) {
        long parsedActivityId() {
            try { return Long.parseLong(activityId.trim()); }
            catch (Exception e) { throw new com.running.studio.common.ApiException(400, "请选择要分享的运动记录"); }
        }
    }

    /** 分享自己已标注本赛事的记录轨迹，提交待审核。 */
    @PostMapping("/{id}/route/share")
    public ApiResponse<Long> shareRoute(Authentication auth, @PathVariable long id, @RequestBody ShareInput in) {
        if (in == null || in.activityId() == null || in.activityId().isBlank())
            throw new com.running.studio.common.ApiException(400, "请选择要分享的运动记录");
        return ApiResponse.success(routes.share(CurrentUser.id(auth), id, in.parsedActivityId()));
    }

    /** 撤回自己的轨迹分享。 */
    @DeleteMapping("/{id}/route/share/{sampleId}")
    public ApiResponse<Void> withdrawRoute(Authentication auth, @PathVariable long id, @PathVariable long sampleId) {
        routes.withdraw(CurrentUser.id(auth), id, sampleId);
        return ApiResponse.success(null);
    }

    @DeleteMapping("/{id}/favorite")
    public ApiResponse<Void> unfavorite(Authentication auth, @PathVariable long id) {
        races.unfavorite(CurrentUser.id(auth), id);
        return ApiResponse.success(null);
    }
}
