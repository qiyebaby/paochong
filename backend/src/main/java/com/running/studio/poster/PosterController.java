package com.running.studio.poster;

import com.running.studio.common.ApiException;
import com.running.studio.common.ApiResponse;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 分享海报：管理端模板 CRUD（ADMIN + poster:admin），用户端只读启用模板（running:access）。 */
@RestController
public class PosterController {
    private final PosterTemplateService posters;
    public PosterController(PosterTemplateService posters) { this.posters = posters; }

    private void requireAdmin(Authentication auth) {
        boolean ok = auth != null && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("poster:admin"));
        if (!ok) throw new ApiException(403, "无分享海报管理权限");
    }

    @GetMapping("/api/admin/posters")
    public ApiResponse<List<PosterTemplateService.Template>> adminList(Authentication auth,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Boolean enabled) {
        requireAdmin(auth);
        return ApiResponse.success(posters.adminList(keyword, category, enabled));
    }

    @PostMapping("/api/admin/posters")
    public ApiResponse<Long> create(Authentication auth, @RequestBody PosterTemplateService.TemplateInput in) {
        requireAdmin(auth);
        return ApiResponse.success(posters.create(in));
    }

    @PutMapping("/api/admin/posters/{id}")
    public ApiResponse<Void> update(Authentication auth, @PathVariable long id,
                                    @RequestBody PosterTemplateService.TemplateInput in) {
        requireAdmin(auth); posters.update(id, in); return ApiResponse.success(null);
    }

    @PostMapping("/api/admin/posters/{id}/copy")
    public ApiResponse<Long> copy(Authentication auth, @PathVariable long id) {
        requireAdmin(auth); return ApiResponse.success(posters.copy(id));
    }

    @DeleteMapping("/api/admin/posters/{id}")
    public ApiResponse<Void> delete(Authentication auth, @PathVariable long id) {
        requireAdmin(auth); posters.delete(id); return ApiResponse.success(null);
    }

    @PutMapping("/api/admin/posters/{id}/enabled")
    public ApiResponse<Void> enabled(Authentication auth, @PathVariable long id, @RequestBody Map<String, Boolean> body) {
        requireAdmin(auth);
        posters.setEnabled(id, Boolean.TRUE.equals(body == null ? null : body.get("enabled")));
        return ApiResponse.success(null);
    }

    @PostMapping("/api/admin/posters/upload-image")
    public ApiResponse<Map<String, String>> upload(Authentication auth, @RequestBody Map<String, String> body) {
        requireAdmin(auth);
        return ApiResponse.success(Map.of("url", posters.uploadImage(body == null ? null : body.get("dataUrl"))));
    }

    @GetMapping("/api/poster/templates")
    public ApiResponse<List<PosterTemplateService.Template>> templates() {
        return ApiResponse.success(posters.enabledList());
    }
}
