package com.running.studio.integration.fitimport;

import com.running.studio.common.ApiException;
import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/fit-import")
public class FitImportController {
    private final FitImportService service;
    public FitImportController(FitImportService service) { this.service = service; }

    @PostMapping("/preview")
    public ApiResponse<FitImportService.Preview> preview(Authentication auth,
            @RequestParam("files") List<MultipartFile> files) throws Exception {
        if (files == null || files.isEmpty()) throw new ApiException(400, "请选择轨迹文件（FIT/TCX/GPX）或压缩包");
        List<FitImportService.NamedBytes> uploads = new java.util.ArrayList<>();
        for (MultipartFile file : files) {
            if (file.isEmpty()) continue;
            String name = file.getOriginalFilename() == null ? "upload" : file.getOriginalFilename();
            uploads.add(new FitImportService.NamedBytes(name, file.getBytes()));
        }
        if (uploads.isEmpty()) throw new ApiException(400, "请选择轨迹文件（FIT/TCX/GPX）或压缩包");
        return ApiResponse.success(service.preview(CurrentUser.id(auth), uploads));
    }

    @PostMapping("/preview-url")
    public ApiResponse<FitImportService.Preview> previewUrl(Authentication auth,
            @RequestBody Map<String, String> body) {
        return ApiResponse.success(service.previewUrl(CurrentUser.id(auth), body == null ? null : body.get("url")));
    }

    public record ConfirmRequest(String token, List<Integer> indexes) {}

    @GetMapping("/records")
    public ApiResponse<FitImportService.RecordPage> records(Authentication auth,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.success(service.records(CurrentUser.id(auth), page, pageSize));
    }

    @PostMapping("/confirm")
    public ApiResponse<FitImportService.ImportResult> confirm(Authentication auth,
            @RequestBody ConfirmRequest body) {
        if (body == null || body.token() == null) throw new ApiException(400, "导入预览已过期，请重新上传");
        return ApiResponse.success(service.confirm(CurrentUser.id(auth), CurrentUser.username(auth), body.token(), body.indexes()));
    }
}
