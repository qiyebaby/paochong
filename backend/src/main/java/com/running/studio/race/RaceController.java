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
    public RaceController(RaceService races) { this.races = races; }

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

    @DeleteMapping("/{id}/favorite")
    public ApiResponse<Void> unfavorite(Authentication auth, @PathVariable long id) {
        races.unfavorite(CurrentUser.id(auth), id);
        return ApiResponse.success(null);
    }
}
