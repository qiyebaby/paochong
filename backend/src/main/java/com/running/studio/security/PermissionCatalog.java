package com.running.studio.security;
import java.util.*;
public final class PermissionCatalog {
 private PermissionCatalog(){}
 public static final Map<String,String> ADMIN=Map.ofEntries(Map.entry("user:read","查看用户"),Map.entry("user:write","维护用户"),Map.entry("platform:read","查看设备平台"),Map.entry("platform:write","维护设备平台"),Map.entry("permission:manage","管理权限"),Map.entry("settings:read","查看系统配置"),Map.entry("settings:write","维护系统配置"),Map.entry("ai-user:manage","管理 AI 用户"),Map.entry("club:admin","管理跑团"),Map.entry("race:admin","管理赛事日历"),Map.entry("poster:admin","管理分享海报"));
 public static final Map<String,String> USER=Map.of("running:access","访问跑步数据","device:manage","管理设备（同步需跑步访问权限）","fit:import","手动导入（需跑步访问权限）","club:access","跑团管理-我的跑团（需跑步访问权限）","club:create","创建跑团（需跑团访问权限，默认不授予）","ranking:access","访问全站排行榜（需跑步访问权限）","race:access","访问马拉松赛事日历（需跑步访问权限）");
 public static Map<String,String> forRole(String role){return role.equals("ADMIN")?ADMIN:USER;}
 public static void validate(String role,Collection<String> values){if(role==null||!Set.of("ADMIN","USER").contains(role)||values==null||values.stream().anyMatch(Objects::isNull)||!forRole(role).keySet().containsAll(values))throw new com.running.studio.common.ApiException(400,"角色或权限配置不合法");}
}
