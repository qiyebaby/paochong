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
    public AdminRaceController(RaceService races, RaceSyncService sync) {
        this.races = races;
        this.sync = sync;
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

    @DeleteMapping("/announcements/{id}")
    public ApiResponse<Void> deleteAnnouncement(Authentication auth, @PathVariable long id) {
        require(auth);
        races.adminDeleteAnnouncement(id);
        return ApiResponse.success(null);
    }
}
