package com.running.studio.race;

import com.running.studio.common.ApiException;
import com.running.studio.common.ApiResponse;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 管理端赛事维护；需 ADMIN + race:admin。 */
@RestController
@RequestMapping("/api/admin/races")
public class AdminRaceController {
    private final RaceService races;
    private final RaceSyncService sync;
    private final RaceRouteService routes;
    private final RaceSearchService search;
    private final com.running.studio.ai.AiRaceService aiRace;
    public AdminRaceController(RaceService races, RaceSyncService sync, RaceRouteService routes,
                               RaceSearchService search,
                               com.running.studio.ai.AiRaceService aiRace) {
        this.races = races;
        this.sync = sync;
        this.routes = routes;
        this.search = search;
        this.aiRace = aiRace;
    }

    private void require(Authentication auth) {
        boolean ok = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("race:admin"));
        if (!ok) throw new ApiException(403, "无赛事管理权限");
    }

    @GetMapping
    public ApiResponse<List<RaceService.Race>> list(Authentication auth,
            @RequestParam(required = false) String keyword) {
        require(auth);
        return ApiResponse.success(races.adminList(keyword));
    }

    @PostMapping
    public ApiResponse<Long> create(Authentication auth, @RequestBody RaceService.RaceInput in) {
        require(auth);
        return ApiResponse.success(races.adminCreate(in));
    }

    @PutMapping("/{id}")
    public ApiResponse<Void> update(Authentication auth, @PathVariable long id,
            @RequestBody RaceService.RaceInput in) {
        require(auth);
        races.adminUpdate(id, in);
        return ApiResponse.success(null);
    }

    /** 联网检索补全：优先 AI 自带联网查官网提取全部字段（含简介/宣传图/路线图），
     *  无 AI 配置或中转不支持 web_search 时后端多引擎检索兜底。返回可预览字段，不直接入库。 */
    @PostMapping("/search")
    public ApiResponse<RaceSearchService.SearchResult> search(Authentication auth,
            @RequestBody RaceSearchService.SearchInput in) {
        require(auth);
        return ApiResponse.success(aiRace.adminSearchCheck(in, null));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(Authentication auth, @PathVariable long id) {
        require(auth);
        races.adminDelete(id);
        return ApiResponse.success(null);
    }

    @PostMapping("/{id}/announcements")
    public ApiResponse<Long> addAnnouncement(Authentication auth, @PathVariable long id,
            @RequestBody RaceService.AnnouncementInput in) {
        require(auth);
        return ApiResponse.success(races.adminAddAnnouncement(id, in));
    }

    /** 手动同步：核查已配置官方链接可达性与报名状态推导并记录日志；赛事内容仍走人工/AI 检索录入。 */
    @PostMapping("/sync")
    public ApiResponse<RaceSyncService.SyncLog> sync(Authentication auth) {
        require(auth);
        return ApiResponse.success(sync.sync("MANUAL"));
    }

    @GetMapping("/sync-logs")
    public ApiResponse<List<RaceSyncService.SyncLog>> syncLogs(Authentication auth,
            @RequestParam(defaultValue = "20") int limit) {
        require(auth);
        return ApiResponse.success(sync.recentLogs(limit));
    }

    // ---- 赛事轨迹维护（官方图 / 实测样本 / 分享审核）----
    @GetMapping("/{id}/route")
    public ApiResponse<RaceRouteService.AdminRouteView> route(Authentication auth, @PathVariable long id) {
        require(auth);
        return ApiResponse.success(routes.adminView(com.running.studio.security.CurrentUser.id(auth), id));
    }

    public record OfficialInput(String category, String imageUrl) {}

    @PostMapping("/{id}/route/official")
    public ApiResponse<Void> setOfficial(Authentication auth, @PathVariable long id, @RequestBody OfficialInput in) {
        require(auth);
        routes.adminSetOfficial(id, in == null ? null : in.category(), in == null ? null : in.imageUrl());
        return ApiResponse.success(null);
    }

    @DeleteMapping("/{id}/route/official")
    public ApiResponse<Void> deleteOfficial(Authentication auth, @PathVariable long id,
            @RequestParam String category) {
        require(auth);
        routes.adminDeleteOfficial(id, category);
        return ApiResponse.success(null);
    }

    @PostMapping(value = "/{id}/route/sample", consumes = "multipart/form-data")
    public ApiResponse<Long> uploadSample(Authentication auth, @PathVariable long id,
            @RequestParam String category,
            @RequestParam("file") org.springframework.web.multipart.MultipartFile file) throws Exception {
        require(auth);
        return ApiResponse.success(routes.adminUploadSample(
            com.running.studio.security.CurrentUser.id(auth), id, category,
            file.getOriginalFilename(), file.getBytes()));
    }

    public record FromActivityInput(String category, String activityId) {
        long parsedActivityId() {
            try { return Long.parseLong(activityId.trim()); }
            catch (Exception e) { throw new ApiException(400, "请选择记录"); }
        }
    }

    @PostMapping("/{id}/route/sample/from-activity")
    public ApiResponse<Long> sampleFromActivity(Authentication auth, @PathVariable long id,
            @RequestBody FromActivityInput in) {
        require(auth);
        if (in == null || in.activityId() == null || in.activityId().isBlank()) throw new ApiException(400, "请选择记录");
        return ApiResponse.success(routes.adminSampleFromActivity(
            com.running.studio.security.CurrentUser.id(auth), id, in.category(), in.parsedActivityId()));
    }

    @GetMapping("/route/reviews")
    public ApiResponse<RaceRouteService.ReviewPage> reviews(Authentication auth,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        require(auth);
        return ApiResponse.success(routes.reviews(status, page, size));
    }

    public record ReviewInput(Boolean approve) {}

    @PostMapping("/route/reviews/{sampleId}")
    public ApiResponse<Void> review(Authentication auth, @PathVariable long sampleId, @RequestBody ReviewInput in) {
        require(auth);
        if (in == null || in.approve() == null) throw new ApiException(400, "请指定通过或拒绝");
        routes.review(sampleId, in.approve());
        return ApiResponse.success(null);
    }

    @DeleteMapping("/route/samples/{sampleId}")
    public ApiResponse<Void> deleteSample(Authentication auth, @PathVariable long sampleId) {
        require(auth);
        routes.adminDeleteSample(sampleId);
        return ApiResponse.success(null);
    }

    @DeleteMapping("/announcements/{id}")
    public ApiResponse<Void> deleteAnnouncement(Authentication auth, @PathVariable long id) {
        require(auth);
        races.adminDeleteAnnouncement(id);
        return ApiResponse.success(null);
    }
}
