package com.running.studio.device.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("user_device_config")
public class DeviceConfig {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String providerCode;
    private String displayName;
    private String deviceModel;
    private String notes;
    private Boolean enabled;
    private Integer version;
    private Boolean deleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime deletedAt;
    public Long getId() { return id; }
    public void setId(Long value) { this.id = value; }
    public Long getUserId() { return userId; }
    public void setUserId(Long value) { this.userId = value; }
    public String getProviderCode() { return providerCode; }
    public void setProviderCode(String value) { this.providerCode = value; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String value) { this.displayName = value; }
    public String getDeviceModel() { return deviceModel; }
    public void setDeviceModel(String value) { this.deviceModel = value; }
    public String getNotes() { return notes; }
    public void setNotes(String value) { this.notes = value; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean value) { this.enabled = value; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer value) { this.version = value; }
    public Boolean getDeleted() { return deleted; }
    public void setDeleted(Boolean value) { this.deleted = value; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime value) { this.createdAt = value; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime value) { this.updatedAt = value; }
    public LocalDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(LocalDateTime value) { this.deletedAt = value; }
}
