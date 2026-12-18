package com.running.studio.device.dto;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

public final class DeviceDtos {
    private DeviceDtos() {}
    public record Create(@NotBlank @Pattern(regexp="COROS|GARMIN|XIAOMI|HUAWEI|FIT_FILE|LOCAL_IMPORT") String providerCode,@NotBlank @Size(max=100) String displayName,@Size(max=120) String deviceModel,@Size(max=500) String notes,@NotNull Boolean enabled) {}
    public record Update(@NotBlank @Size(max=100) String displayName,@Size(max=120) String deviceModel,@Size(max=500) String notes,@NotNull Boolean enabled,@NotNull @Min(0) Integer version) {}
    public record DeviceView(String id,String providerCode,String providerName,String category,String displayName,String deviceModel,String notes,boolean enabled,int version,String connectionStatus,String authorizationStatus,Instant lastSuccessfulSyncAt,Instant lastCheckAt,Instant createdAt,Instant updatedAt) {}
    public record Summary(long configured,long enabled,long authorized) {}
    public record DevicePage(List<DeviceView> records,long total,int page,int pageSize,Summary summary) {}
    public record AuthorizationView(String status,String accountLabel,boolean hasCredentials,Instant expiresAt) {}
    public record CheckResult(boolean allowed,String code,List<String> reasons,String logId,String operationKind,Instant checkedAt) {}
    public record LogView(String id,String deviceConfigId,String deviceName,String providerCode,String operationKind,String status,Instant startedAt,Instant endedAt,Integer totalCount,Integer successCount,Integer failureCount,String errorCode,String errorMessage,boolean deviceDeleted) {}
    public record LogPage(List<LogView> records,long total,int page,int pageSize) {}
}
