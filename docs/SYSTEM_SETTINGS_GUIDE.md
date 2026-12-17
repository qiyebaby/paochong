# 系统配置与高德地图

## 运动记录地图显示配置（2026-12-16）

管理页增加独立卡片与分类导航，可选择简洁底图（默认）、标准底图、跟随主题、深色底图、仅轨迹。前三类底图分别使用高德官方 whitesmoke/normal/dark 样式，简洁模式弱化兴趣点/地名；“仅轨迹”只显示自己的真实轨迹与起终点，不加载高德底图，可减少渲染与网络开销。带底图的模式继续保留高德标识版权。

显示配置通过 GET/PUT `/api/admin/settings/activity-map` 管理，读写权限、CSRF、版本保护和审计与授权配置一致；独立保存在现有 sys_setting 的 maps.activity-display，不修改授权凭证或数据库结构。用户端 `/api/maps/config` 返回 displayMode。首次无配置时默认SIMPLE，无需重新填写Key。

部署本次代码后，用户先在IDEA重启后端加载新接口；之后保存配置无需后端重启，刷新运动记录读取即可。列表舒适/紧凑视图单独保存在浏览器 localStorage，默认紧凑，不受地图模式影响。

管理端新增 `/admin/settings`，菜单为“系统配置”。当前提供地图服务分类，后续服务沿用同一配置入口扩展。

## 管理页面

管理员需要 `settings:read` 查看、`settings:write` 保存和检查连接。首次启动增量授予默认管理员角色这两项权限；迁移只执行一次，后续删除权限不会在重启时被重新添加。自定义用户权限保持原样，可在权限管理/用户管理中授权。

高德配置包括启用状态、Web端（JS API）Key、安全密钥（securityJsCode）。已保存凭证脱敏展示，留空保留原值；关闭服务保留凭证与原轨迹。保存有版本冲突保护与管理审计。保存后后端直接从数据库读取，不需要重启或重新编译。更换 Key 后，用户刷新运动记录页面以重新加载高德 SDK；当前页面中的已加载 SDK 不混用不同 Key。

使用高德控制台的域名限制时，允许实际访问的域名，如 localhost/127.0.0.1。不能使用 Android SDK 或普通 Web服务类型的 Key 替代 Web端（JS API）Key。

## 初始配置与存储

用户提供的初始凭证已生成 `.runtime/amap-bootstrap.json` 的 AES-GCM 密文，使用项目原凭证主密钥。文件被 Git 忽略，不包含明文 Key/安全密钥。首次运行新版本后端时，若数据库尚无地图配置，导入为默认启用配置；已有配置绝不覆盖。之后修改以后台保存的配置为准。

配置保存在现有 `sys_setting` 表的 `maps.amap` 项，无数据库 DDL/schema 版本变更。Key 和安全密钥均加密存储。保留原 `.runtime/credential-key.json`，不可更换主密钥，否则原高驰凭证及地图凭证无法解密。

管理 API：GET/PUT `/api/admin/settings/maps`；POST `/api/admin/settings/maps/verify`。普通用户通过 GET `/api/maps/config` 获取渲染所需的 Web Key、启用状态和代理地址，绝不取得安全密钥。

## 高德地图接入

运动记录小地图改为官方在线高德 JS API 2.0。SDK 从 `https://webapi.amap.com/maps` 在线加载，不打包或本地转存。FIT 轨迹保持 WGS84 本地缓存，在地图显示时转换为 GCJ-02；保留起终点、分段、按可见范围加载、页面停用销毁和现有详情入口。高德标识及版权不隐藏；亮暗模式使用官方 normal/dark 样式。

采用高德官方建议的代理安全方案：`window._AMapSecurityConfig.serviceHost` 指向同源 `/_AMapService` 一级路由，Vite 代理该路由至后端。后端仅转发限定路径至官方固定域名，注入数据库中的 Key/securityJsCode，丢弃客户端伪造的凭证参数。安全密钥不进入前端包/接口返回/日志，并从可能回显凭证的高德错误响应中移除。

官方文档：https://lbs.amap.com/api/javascript-api-v2/guide/abc/jscode 。自定义样式 `/v4/map/styles*` 转发至 webapi.amap.com，Web 服务转发至 restapi.amap.com。生产反向代理也需将 `/_AMapService` 转发至后端，保留会话 Cookie；代理要求已登录且拥有运动访问或系统配置查看权限，不是匿名开放代理。

## 验证与运行

最终 Java 编译和前端类型/Vite 构建通过。隔离 H2 内存库验证初始导入、加密持久化、脱敏、运行配置不返回安全密钥、启停保留凭证、版本冲突、重载读取、初始值不覆盖管理员配置。真实高德 JS API `/v4/map/styles2` 接口返回 errcode=0/OK；SDK `/maps` 在线资源可达。通用 `/v3/config/*` Web 服务曾返回平台类型不匹配，不把它误判为 JS API 授权失败；管理检查使用 JS API 样式接口。真实地图显示、域名限制及 FIT/浏览器效果由用户验收。

本次未启动浏览器、未重启用户正式后端、未直接修改正式 H2 文件。请在 IDEA 重启 `RunningStudioApplication` 加载新 API/默认配置；Vite 配置修改通常自动重启开发服务，若没有则重新启动前端。然后访问管理页查看默认配置，在运动记录页验收地图。
