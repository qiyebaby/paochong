package com.running.studio.device.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("provider_sync_log")
public class ProviderSyncLog {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long deviceConfigId;
    private Long userId;
    private String providerCode;
    private String deviceNameSnapshot;
    private String operationKind;
    private String requestId;
    private String idempotencyKey;
    private String triggerType;
    private String status;
    private LocalDateTime startedAt;
    private LocalDateTime endedAt;
    private Integer totalCount;
    private Integer successCount;
    private Integer failureCount;
    private String errorCode;
    private String errorMessage;
    public Long getId() { return id; }
    public void setId(Long value) { this.id = value; }
    public Long getDeviceConfigId() { return deviceConfigId; }
    public void setDeviceConfigId(Long value) { this.deviceConfigId = value; }
    public Long getUserId() { return userId; }
    public void setUserId(Long value) { this.userId = value; }
    public String getProviderCode() { return providerCode; }
    public void setProviderCode(String value) { this.providerCode = value; }
    public String getDeviceNameSnapshot() { return deviceNameSnapshot; }
    public void setDeviceNameSnapshot(String value) { this.deviceNameSnapshot = value; }
    public String getOperationKind() { return operationKind; }
    public void setOperationKind(String value) { this.operationKind = value; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String value) { this.requestId = value; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String value) { this.idempotencyKey = value; }
    public String getTriggerType() { return triggerType; }
    public void setTriggerType(String value) { this.triggerType = value; }
    public String getStatus() { return status; }
    public void setStatus(String value) { this.status = value; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime value) { this.startedAt = value; }
    public LocalDateTime getEndedAt() { return endedAt; }
    public void setEndedAt(LocalDateTime value) { this.endedAt = value; }
    public Integer getTotalCount() { return totalCount; }
    public void setTotalCount(Integer value) { this.totalCount = value; }
    public Integer getSuccessCount() { return successCount; }
    public void setSuccessCount(Integer value) { this.successCount = value; }
    public Integer getFailureCount() { return failureCount; }
    public void setFailureCount(Integer value) { this.failureCount = value; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String value) { this.errorCode = value; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String value) { this.errorMessage = value; }
}
