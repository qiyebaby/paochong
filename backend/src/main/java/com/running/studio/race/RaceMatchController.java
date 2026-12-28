package com.running.studio.race;

import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * 赛事标注接口。全部挂在 /api/activities/** 下，
 * SecurityConfiguration 已登记该路径需 running:access，普通用户可用（参考 #154 教训核实过）。
 */
@RestController
@RequestMapping("/api/activities")
public class RaceMatchController {
    private final RaceMatchService service;

    public RaceMatchController(RaceMatchService service) { this.service = service; }

    public record ManualTag(Long raceEventId, String category) {}

    /** 存量补匹配：扫描本人全部记录幂等补标。 */
    @PostMapping("/race-match/rescan")
    public ApiResponse<RaceMatchService.RescanResult> rescan(Authentication auth) {
        return ApiResponse.success(service.rescan(CurrentUser.id(auth)));
    }

    /** 手动标注赛事下拉搜索；nearDate 传活动日期时按日期接近度排序。 */
    @GetMapping("/race-options")
    public ApiResponse<List<RaceMatchService.RaceOption>> options(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate nearDate) {
        return ApiResponse.success(service.options(keyword, nearDate));
    }

    /** 手动标注/修改标注。 */
    @PutMapping("/{id}/race-match")
    public ApiResponse<Void> tag(Authentication auth, @PathVariable @Positive Long id,
                                 @RequestBody ManualTag input) {
        if (input == null || input.raceEventId() == null)
            throw new com.running.studio.common.ApiException(400, "请选择赛事");
        service.manualTag(CurrentUser.id(auth), id, input.raceEventId(), input.category());
        return ApiResponse.success(null);
    }

    /** 手动取消标注（之后不再自动标注这条记录）。 */
    @DeleteMapping("/{id}/race-match")
    public ApiResponse<Void> dismiss(Authentication auth, @PathVariable @Positive Long id) {
        service.dismiss(CurrentUser.id(auth), id);
        return ApiResponse.success(null);
    }
}
