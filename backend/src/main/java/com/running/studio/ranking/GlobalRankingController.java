package com.running.studio.ranking;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 全站跑步排行榜接口；访问需 ranking:access + running:access（见 SecurityConfiguration）。 */
@RestController
@RequestMapping("/api/ranking")
public class GlobalRankingController {
    private final GlobalRankingService ranking;

    public GlobalRankingController(GlobalRankingService ranking) { this.ranking = ranking; }

    @GetMapping
    public ApiResponse<GlobalRankingService.Board> board(Authentication auth,
            @RequestParam(defaultValue = "MONTH") String board) {
        return ApiResponse.success(ranking.board(CurrentUser.id(auth), board));
    }

    @GetMapping("/users/{userId}")
    public ApiResponse<GlobalRankingService.RunnerProfile> profile(Authentication auth,
            @PathVariable long userId) {
        return ApiResponse.success(ranking.profile(CurrentUser.id(auth), userId));
    }

    @GetMapping("/users/{userId}/activities/{activityId}")
    public ApiResponse<GlobalRankingService.RunnerActivityDetail> activityDetail(Authentication auth,
            @PathVariable long userId, @PathVariable long activityId) {
        return ApiResponse.success(ranking.activityDetail(CurrentUser.id(auth), userId, activityId));
    }
}
