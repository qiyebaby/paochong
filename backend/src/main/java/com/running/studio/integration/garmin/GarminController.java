package com.running.studio.integration.garmin;

import com.running.studio.common.ApiException;
import com.running.studio.common.ApiResponse;
import com.running.studio.device.service.DeviceService;
import com.running.studio.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Garmin Personal API 连接测试骨架。
 * 官方路线：用户在 Garmin Connect Web 自行创建 Personal API Key（30/90/180/365 天有效），
 * 用 key 换 24 小时 access token 后拉取自己的 Activity/Health 数据（pull only）。
 * 本接口只验证 key 能否换到 token，不保存 key、不返回 token。
 */
@RestController
public class GarminController {
    private final DeviceService devices;
    public GarminController(DeviceService devices){this.devices=devices;}
    public record KeyTest(@NotBlank @Size(max=512) String apiKey) {}
    @PostMapping("/api/devices/{id}/garmin/test-key")
    public ApiResponse<Map<String,Object>> testKey(Authentication auth,@PathVariable Long id,@Valid @RequestBody KeyTest input){
        Long user=CurrentUser.id(auth);
        var device=devices.owned(user,id,false);
        if(!"GARMIN".equals(device.getProviderCode()))throw new ApiException(400,"该数据来源不是佳明");
        try{
            var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            var request=HttpRequest.newBuilder(URI.create("https://personal.connectapi.garmin.com/personalapitoken-service/personal-api/personal-api-key/token"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization","ApiKey "+input.apiKey().trim())
                .POST(HttpRequest.BodyPublishers.noBody()).build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()>=200&&response.statusCode()<300)
                return ApiResponse.success(Map.of("ok",true,"message","佳明 Personal API 密钥验证成功，可以拉取你的运动数据。"));
            return ApiResponse.success(Map.of("ok",false,"message","密钥验证失败（HTTP "+response.statusCode()+"），请确认密钥未过期且复制完整。"));
        }catch(Exception cause){
            return ApiResponse.success(Map.of("ok",false,"message","无法连接佳明服务器，请检查网络后重试。"));
        }
    }
}
