package com.running.studio.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("sys_user")
public class StudioUser {
    @TableId(type = IdType.ASSIGN_ID) private Long id;
    private String username;
    private String nickname;
    private LocalDateTime createdAt;
    private String passwordHash;
    private String role="USER";
    private Boolean enabled=true;
    private Integer authVersion=0;
    private Boolean permissionsCustom=false;
    private LocalDateTime lastLoginAt;
    public String getRole(){return role;}public void setRole(String value){role=value;}
    public Boolean getEnabled(){return enabled;}public void setEnabled(Boolean value){enabled=value;}
    public Integer getAuthVersion(){return authVersion;}public void setAuthVersion(Integer value){authVersion=value;}
    public Boolean getPermissionsCustom(){return permissionsCustom;}public void setPermissionsCustom(Boolean value){permissionsCustom=value;}
    public LocalDateTime getLastLoginAt(){return lastLoginAt;}public void setLastLoginAt(LocalDateTime value){lastLoginAt=value;}
    @com.fasterxml.jackson.annotation.JsonIgnore
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
