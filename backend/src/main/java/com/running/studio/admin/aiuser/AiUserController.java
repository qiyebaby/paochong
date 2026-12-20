package com.running.studio.admin.aiuser;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.running.studio.common.ApiException;
import com.running.studio.common.ApiResponse;
import com.running.studio.security.StudioPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 管理端 AI 用户管理接口。需管理员且具备 ai-user:manage（或既有 user:write，避免存量自定义权限被锁）。 */
@RestController
@RequestMapping("/api/admin/ai-users")
public class AiUserController {
    private final AiUserService service;

    public AiUserController(AiUserService service) { this.service = service; }

    public record ConfigInput(
            @NotBlank String city, @NotBlank String level, String genderPref, String ageRange,
            @NotNull BigDecimal distMinKm, @NotNull BigDecimal distMaxKm,
            int paceMinS, int paceMaxS, int weeklyDays, boolean longPref,
            @NotEmpty List<String> timeSlots, boolean running, boolean autoActivity, boolean autoClub,
            boolean autoCheckin, boolean autoPost, int probability, int dailyMax, String signature) {
        AiUserService.Config toConfig() {
            return new AiUserService.Config(city, level,
                    genderPref == null ? "HIDDEN" : genderPref, ageRange == null ? "20-30" : ageRange,
                    distMinKm, distMaxKm, paceMinS, paceMaxS, weeklyDays, longPref, timeSlots, running,
                    autoActivity, autoClub, autoCheckin, autoPost, probability, dailyMax, signature);
        }
    }
    public record CreateInput(@Size(max = 100) String nickname, @Valid @NotNull ConfigInput config, @Min(0) @Max(200) Integer historyCount) {}
    public record UpdateInput(@Size(max = 100) String nickname, @Valid @NotNull ConfigInput config) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BatchInput(@Min(value = 1, message = "生成数量需在 1–200 之间") @Max(value = 200, message = "生成数量需在 1–200 之间") int count, String cityMode, String city,
                             Map<String, Integer> levelWeights, String slotMode, Boolean autoEnable,
                             @Min(value = 0, message = "历史跑步数据需在 0–200 条之间") @Max(value = 200, message = "历史跑步数据需在 0–200 条之间") Integer historyCount,
                             @Min(value = 0, message = "历史跑步数据下限需在 0–200 条之间") @Max(value = 200, message = "历史跑步数据下限需在 0–200 条之间") Integer historyMin,
                             @Min(value = 0, message = "历史跑步数据上限需在 0–200 条之间") @Max(value = 200, message = "历史跑步数据上限需在 0–200 条之间") Integer historyMax) {}
    public record BatchActionInput(@NotEmpty List<Long> ids,
                                   @Pattern(regexp = "ENABLE|PAUSE|DELETE|CLEAR_ACTIVITIES") String action) {}
    public record ControlInput(@NotNull Boolean enabled) {}

    private StudioPrincipal actorPrincipal(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof StudioPrincipal principal))
            throw new ApiException(401, "请先登录");
        boolean allowed = "ADMIN".equals(principal.getRole()) && principal.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ai-user:manage") || a.getAuthority().equals("user:write"));
        if (!allowed) throw new ApiException(403, "没有 AI 用户管理权限");
        return principal;
    }
    private void actor(Authentication auth) { actorPrincipal(auth); }

    @PostMapping("/{id}/impersonate")
    public ApiResponse<Map<String, String>> impersonate(Authentication auth, @PathVariable Long id) {
        var admin = actorPrincipal(auth);
        return ApiResponse.success(Map.of("token", service.impersonate(id, admin.getId())));
    }

    @GetMapping("/overview")
    public ApiResponse<AiUserService.Overview> overview(Authentication auth) {
        actor(auth); return ApiResponse.success(service.overview());
    }

    @GetMapping("/cities")
    public ApiResponse<List<String>> cities(Authentication auth) {
        actor(auth); return ApiResponse.success(service.cities());
    }

    @GetMapping
    public ApiResponse<AiUserService.Page> list(Authentication auth,
            @RequestParam(required = false) String keyword, @RequestParam(required = false) String city,
            @RequestParam(required = false) String level, @RequestParam(required = false) String status,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "10") int pageSize) {
        actor(auth); return ApiResponse.success(service.list(keyword, city, level, status, sort, page, pageSize));
    }

    @PostMapping
    public ApiResponse<AiUserService.Row> create(Authentication auth, @Valid @RequestBody CreateInput input) {
        actor(auth);
        return ApiResponse.success(service.create(input.nickname(), input.config().toConfig(),
                input.historyCount() == null ? 12 : input.historyCount()));
    }

    @PostMapping("/batch")
    public ApiResponse<Map<String, Integer>> batch(Authentication auth, @Valid @RequestBody BatchInput input) {
        actor(auth);
        int created = (input.historyMin() != null || input.historyMax() != null)
                ? service.batch(input.count(), input.cityMode(), input.city(), input.levelWeights(),
                        input.slotMode(), input.autoEnable() == null || input.autoEnable(),
                        input.historyMin() == null ? 0 : input.historyMin(),
                        input.historyMax() == null ? 200 : input.historyMax())
                : service.batch(input.count(), input.cityMode(), input.city(), input.levelWeights(),
                        input.slotMode(), input.autoEnable() == null || input.autoEnable(),
                        input.historyCount() == null ? 12 : input.historyCount());
        return ApiResponse.success(Map.of("created", created));
    }

    @PutMapping("/{id}")
    public ApiResponse<AiUserService.Row> update(Authentication auth, @PathVariable Long id,
                                                 @Valid @RequestBody UpdateInput input) {
        actor(auth); return ApiResponse.success(service.update(id, input.nickname(), input.config().toConfig()));
    }

    @PostMapping("/batch-action")
    public ApiResponse<Map<String, Integer>> batchAction(Authentication auth, @Valid @RequestBody BatchActionInput input) {
        actor(auth); return ApiResponse.success(Map.of("done", service.batchAction(input.ids(), input.action())));
    }

    @GetMapping("/{id}/logs")
    public ApiResponse<List<AiUserService.LogRow>> logs(Authentication auth, @PathVariable Long id,
                                                        @RequestParam(defaultValue = "50") int limit) {
        actor(auth); return ApiResponse.success(service.logs(id, limit));
    }

    @PostMapping("/control")
    public ApiResponse<AiUserService.Overview> control(Authentication auth, @Valid @RequestBody ControlInput input) {
        actor(auth); service.setMaster(input.enabled()); return ApiResponse.success(service.overview());
    }

    @PostMapping("/run-once")
    public ApiResponse<AiUserService.RunResult> runOnce(Authentication auth,
                                                        @RequestParam(defaultValue = "false") boolean force) {
        actor(auth); return ApiResponse.success(service.runOnce(force));
    }
}
