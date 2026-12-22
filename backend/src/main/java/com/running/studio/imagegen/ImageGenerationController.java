package com.running.studio.imagegen;

import com.running.studio.admin.AdminService;
import com.running.studio.common.ApiException;
import com.running.studio.common.ApiResponse;
import com.running.studio.race.RaceService;
import com.running.studio.security.StudioPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * AI 生图：系统配置（settings 权限）、异步生成任务与赛事批量入库（race:admin）、生成图片访问。
 */
@RestController
public class ImageGenerationController {
    private final ImageGenerationSettingsService settings;
    private final ImageGenerationJobService jobs;
    private final GeneratedImageStore store;
    private final RaceService races;

    public ImageGenerationController(ImageGenerationSettingsService settings,
                                     ImageGenerationJobService jobs,
                                     GeneratedImageStore store, RaceService races) {
        this.settings = settings;
        this.jobs = jobs;
        this.store = store;
        this.races = races;
    }

    public record SettingsUpdate(@Size(max = 300) String baseUrl, @Size(max = 500) String apiKey,
                                 Boolean clearKey, @Size(max = 100) String model,
                                 @Size(max = 20) String size, @Size(max = 20) String quality, long revision) {}
    public record GenerateInput(@Size(max = 4000) String prompt, List<Long> raceIds) {}
    public record AssignInput(List<RaceService.ImageAssignment> items) {}
    public record QuadBatchInput(List<ImageGenerationJobService.GroupInput> groups) {}

    private StudioPrincipal admin(Authentication auth, String permission) {
        if (auth == null || !(auth.getPrincipal() instanceof StudioPrincipal actor))
            throw new ApiException(401, "请先登录");
        AdminService.require(actor, permission);
        return actor;
    }

    private void requireRaceAdmin(Authentication auth) {
        boolean ok = auth != null && auth.getAuthorities().stream()
            .anyMatch(a -> a.getAuthority().equals("race:admin"));
        if (!ok) throw new ApiException(403, "无赛事管理权限");
    }

    @GetMapping("/api/admin/settings/image-generation")
    public ApiResponse<ImageGenerationSettingsService.View> settings(Authentication auth) {
        admin(auth, "settings:read");
        return ApiResponse.success(settings.view());
    }

    @PutMapping("/api/admin/settings/image-generation")
    public ApiResponse<ImageGenerationSettingsService.View> updateSettings(
            Authentication auth, @Valid @RequestBody SettingsUpdate input) {
        StudioPrincipal actor = admin(auth, "settings:write");
        return ApiResponse.success(settings.update(actor.getId(), input.baseUrl(), input.apiKey(),
            Boolean.TRUE.equals(input.clearKey()), input.model(), input.size(), input.quality(),
            input.revision()));
    }

    /** 单张生成任务（赛事编辑等场景复用）：提交后轮询 /jobs/{id}。 */
    @PostMapping("/api/admin/image-generation/jobs")
    public ApiResponse<ImageGenerationJobService.Job> submitSingle(
            Authentication auth, @Valid @RequestBody GenerateInput input) {
        requireRaceAdmin(auth);
        return ApiResponse.success(jobs.submitSingle(input.prompt()));
    }

    /** 四宫格一组任务（1~4 场，也用于失败组重试）：结果裁剪图与 raceIds 对应。 */
    @PostMapping("/api/admin/image-generation/quad-jobs")
    public ApiResponse<ImageGenerationJobService.Job> submitQuad(
            Authentication auth, @Valid @RequestBody GenerateInput input) {
        requireRaceAdmin(auth);
        return ApiResponse.success(jobs.submitQuad(input.prompt(), input.raceIds()));
    }

    /** 批量队列：多组四宫格逐组生成，单组失败不中断，轮询 jobs/{id} 看每组进度。 */
    @PostMapping("/api/admin/image-generation/quad-batch-jobs")
    public ApiResponse<ImageGenerationJobService.Job> submitQuadBatch(
            Authentication auth, @RequestBody QuadBatchInput input) {
        requireRaceAdmin(auth);
        return ApiResponse.success(jobs.submitQuadBatch(input == null ? null : input.groups()));
    }

    @GetMapping("/api/admin/image-generation/jobs/{id}")
    public ApiResponse<ImageGenerationJobService.Job> job(Authentication auth, @PathVariable String id) {
        requireRaceAdmin(auth);
        return ApiResponse.success(jobs.job(id));
    }

    /** 四宫格预览确认后入库：只填无图赛事，已有图的跳过不覆盖。 */
    @PostMapping("/api/admin/races/ai-image/assign")
    public ApiResponse<RaceService.AssignResult> assign(
            Authentication auth, @RequestBody AssignInput input) {
        requireRaceAdmin(auth);
        return ApiResponse.success(races.assignGeneratedImages(input == null ? null : input.items()));
    }

    @GetMapping("/api/generated-images/{name}")
    public ResponseEntity<byte[]> image(@PathVariable String name) {
        return ResponseEntity.ok()
            .contentType(MediaType.IMAGE_JPEG)
            .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(30)).cachePrivate())
            .body(store.read(name));
    }
}
