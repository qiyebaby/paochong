package com.running.studio.integration.coros;

import com.fasterxml.jackson.databind.JsonNode;
import com.running.studio.common.ApiResponse;
import com.running.studio.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/devices/{id}/coros")
public class CorosController {
    public record Start(@NotBlank @Pattern(regexp="AUTO|CN|EU|US") String region) {}
    public record Read(@NotBlank String tool,String startDate,String endDate,Integer limit) {}
    private final CorosService service;
    private final CorosImportService imports;
    public CorosController(CorosService service,CorosImportService imports){this.service=service;this.imports=imports;}
    @PostMapping("/authorize") public ApiResponse<CorosService.LoginState> start(Authentication auth,@PathVariable @Positive Long id,@Valid @RequestBody Start body){return ApiResponse.success(service.start(CurrentUser.id(auth),id,body.region()));}
    @GetMapping("/authorize/{session}") public ApiResponse<CorosService.LoginState> status(Authentication auth,@PathVariable @Positive Long id,@PathVariable String session){return ApiResponse.success(service.status(CurrentUser.id(auth),id,session));}
    @PostMapping("/authorize/{session}/finish") public ApiResponse<CorosService.LoginState> finish(Authentication auth,@PathVariable @Positive Long id,@PathVariable String session){return ApiResponse.success(service.finish(CurrentUser.id(auth),id,session));}
    @GetMapping("/tools") public ApiResponse<List<JsonNode>> tools(Authentication auth,@PathVariable @Positive Long id){return ApiResponse.success(service.tools(CurrentUser.id(auth),id));}
    @PostMapping("/read") public ApiResponse<CorosService.ReadResult> read(Authentication auth,@PathVariable @Positive Long id,@Valid @RequestBody Read body){return ApiResponse.success(service.read(CurrentUser.id(auth),id,body.tool(),body.startDate(),body.endDate(),body.limit()));}
    @GetMapping("/snapshots/{snapshot}") public ApiResponse<CorosRepository.Snapshot> snapshot(Authentication auth,@PathVariable @Positive Long id,@PathVariable String snapshot){return ApiResponse.success(service.snapshot(CurrentUser.id(auth),id,snapshot));}
    @GetMapping("/snapshots") public ApiResponse<List<CorosRepository.SnapshotSummary>> snapshots(Authentication auth,@PathVariable @Positive Long id){return ApiResponse.success(service.snapshots(CurrentUser.id(auth),id));}
    @GetMapping("/snapshots/{snapshot}/preview") public ApiResponse<CorosImportService.Preview> preview(Authentication auth,@PathVariable @Positive Long id,@PathVariable String snapshot){return ApiResponse.success(imports.preview(CurrentUser.id(auth),id,snapshot));}
    @PostMapping("/snapshots/{snapshot}/import") public ApiResponse<CorosImportService.Imported> importSnapshot(Authentication auth,@PathVariable @Positive Long id,@PathVariable String snapshot){return ApiResponse.success(imports.importSnapshot(CurrentUser.id(auth),id,snapshot));}
    @DeleteMapping("/authorization") public ApiResponse<Void> disconnect(Authentication auth,@PathVariable @Positive Long id){service.disconnect(CurrentUser.id(auth),id);return ApiResponse.success(null);}
}
