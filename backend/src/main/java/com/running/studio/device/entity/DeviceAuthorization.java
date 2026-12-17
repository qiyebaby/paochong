package com.running.studio.device.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("device_authorization")
public class DeviceAuthorization {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long deviceConfigId;
    private Long userId;
    private String providerCode;
    private String authorizationStatus;
    private String platformAccountId;
    private String accountLabel;
    private String accessTokenCiphertext;
    private String refreshTokenCiphertext;
    private String keyId;
    private Integer cryptoVersion;
    private LocalDateTime expiresAt;
    private String scopes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    public Long getId() { return id; }
    public void setId(Long value) { this.id = value; }
    public Long getDeviceConfigId() { return deviceConfigId; }
    public void setDeviceConfigId(Long value) { this.deviceConfigId = value; }
    public Long getUserId() { return userId; }
    public void setUserId(Long value) { this.userId = value; }
    public String getProviderCode() { return providerCode; }
    public void setProviderCode(String value) { this.providerCode = value; }
    public String getAuthorizationStatus() { return authorizationStatus; }
    public void setAuthorizationStatus(String value) { this.authorizationStatus = value; }
    public String getPlatformAccountId() { return platformAccountId; }
    public void setPlatformAccountId(String value) { this.platformAccountId = value; }
    public String getAccountLabel() { return accountLabel; }
    public void setAccountLabel(String value) { this.accountLabel = value; }
    @com.fasterxml.jackson.annotation.JsonIgnore
    public String getAccessTokenCiphertext() { return accessTokenCiphertext; }
    public void setAccessTokenCiphertext(String value) { this.accessTokenCiphertext = value; }
    @com.fasterxml.jackson.annotation.JsonIgnore
    public String getRefreshTokenCiphertext() { return refreshTokenCiphertext; }
    public void setRefreshTokenCiphertext(String value) { this.refreshTokenCiphertext = value; }
    @com.fasterxml.jackson.annotation.JsonIgnore
    public String getKeyId() { return keyId; }
    public void setKeyId(String value) { this.keyId = value; }
    public Integer getCryptoVersion() { return cryptoVersion; }
    public void setCryptoVersion(Integer value) { this.cryptoVersion = value; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime value) { this.expiresAt = value; }
    public String getScopes() { return scopes; }
    public void setScopes(String value) { this.scopes = value; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime value) { this.createdAt = value; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime value) { this.updatedAt = value; }
}
