# API 设计草案

## 同步状态用户视图：GET /api/devices/{id}/coros/sync新增syncedRecords及通俗message，普通响应不再输出技术error/rejected字段；失败日期仍保留以便真实重试，UI不说“映射”。后端内部日志与原始数据保存，启动自动重放已保存失败日期；旧快照预览/导入接口仅兼容保留，不作为用户流程。

## Batch008-D 自动同步与详情接口

GET /api/devices/{id}/coros/sync：本人配置/队列/历史范围/进度/失败日期/下一时间/详情待补数。PUT .../sync/settings：autoEnabled、intervalMinutes(5–1440)、historyDays(1–90)，更改范围重建任务、不删除旧数据。POST .../sync：可选startDate/endDate(yyyy-MM-dd，跨度<=90，不未来)，缺省近历史天数；Idempotency-Key可选，重复不重排。暂停保留队列，自动关闭仍可一次手动任务。通用POST /api/devices/{id}/sync已对已授权COROS转入队列，其它来源仍拒绝。
GET /api/activities/{id}/coros-detail：本人活动最新缓存/指标/分圈/趋势/原始内容/文件链接；POST同路径重新取得对应官方详情/分圈；POST .../fit-links按需取文件URL。LabelId/运动类型由服务器真实记录确定，用户不能指定别人活动。写请求保留CSRF，当前用户/设备/活动均隔离。
结果字段status/各工具状态只表示实际取得情况；列表队列完成不代表所有详情/采样已齐。单日达到实际limit明确标可能截断。所有未处理原始字段仍保留可导出，分圈原单位不猜，逐秒曲线/FIT解析未实现。分析接口新增90D，缺失字段保持NULL。

## Batch007-A 分析接口

GET /api/analytics/running-overview：本地登录/当前user_id；range=7D/30D/MONTH/YEAR/ALL，timezone默认Asia/Shanghai，provider可选COROS/MANUAL/GARMIN/FIT_FILE/LOCAL_IMPORT。无效400，匿名401。
返回范围/时区/日月粒度、metrics、trend、sources、recentActivities最多8条。配速仅配对有效距离时长总时长×1000/总距离；心率仅有效心率及时长按时长加权，覆盖数明确。UTC半开范围转用户时区分组；删除和其他用户排除。无记录距离时长0、配速/心率NULL；有记录但全缺失指标为NULL，不填0。不提供单次采样曲线或估算VO2max/负荷。

## Batch008-C 新增快照预览与入库

GET `/api/devices/{id}/coros/snapshots/{snapshot}/preview`：当前登录用户/配置/快照归属校验，只接受querySportRecords；返回snapshotId/status/received/ready/existing/records/issues。解析已核实的本人MCP文本，ID保持字符串、Unix秒转UTC、km转m、Duration秒/kcal保持明确单位。未知格式/类型给UNSUPPORTED/PARTIAL，不生成伪记录。

POST 同前缀`/import`：写请求CSRF；无客户端自定义记录Body，服务端重读不可变快照并规范化。返回created/existing/rejected/createdIds/status；无可映射记录409，跨用户或不归属404，非运动快照400。事务失败回滚记录、映射状态及审计；重复ID跳过，不恢复已删除记录。不要求重新授权才能导入已取得的本人快照。

运动记录API读取真实H2 COROS记录，原手工API保持来源MANUAL且设备记录不可手工编辑。审计明确“快照入库”，不作为实时云端拉取/自动增量证据。当前仅核实Outdoor Run/100，其余类型和详情另行适配。

## Batch008当前接口（0.8.0，真实联网验收待完成）

前缀 `/api/devices/{id}/coros`，全部本地登录及user_id权限校验，写请求保留CSRF。

| 方法/路径 | 输入/行为 |
|---|---|
| POST /authorize | region CN/EU/US/AUTO；动态官方注册，返回当前用户会话/官方loginUrl/到期/状态，不返回Token或pollToken |
| GET /authorize/{session} | 查询本人会话；PENDING超时置EXPIRED并清理载荷 |
| POST /authorize/{session}/finish | claim/严格回调state+PKCE/Token兑换/MCP验证；PENDING或VERIFYING可重试，COMPLETED才已授权 |
| GET /tools | 已验证凭证下实时只读工具发现 |
| POST /read | tool仅querySportRecords/queryDevices/queryUserInfo；日期yyyyMMdd，limit1–100；返回真实rawResult/snapshotId/RAW_CAPTURED/importedCount0 |
| GET /snapshots | 本人当前配置最近20份快照摘要，不返回其他用户原始内容 |
| GET /snapshots/{snapshot} | 本人快照详情 |
| DELETE /authorization | 清理本地凭证/待授权会话；不声称云端撤销 |

第三方失败受控502/503，第三方401映射本地409；本地未登录401、CSRF403、越权404、参数400或前置条件409。高驰密码只在官方页面填写。网络当前EACCES，实际authorize返回503，未产生真人授权成功。接口说明为此文，尚未集成Swagger，不提供虚假的Swagger URL。

## Batch005已实现（0.5.0）

GET/POST /api/activities、GET/PUT/DELETE /api/activities/{id}：本地登录/CSRF、user_id隔离、版本冲突和逻辑删除。创建固定MANUAL/服务器UUID，不接受provider/设备指标伪造；非MANUAL暂不手工编辑。

GET列表参数page/pageSize、start/end UTC半开区间、minDistanceM/maxDistanceM、sportType/provider/keyword、sort DATE/DISTANCE/PACE/HEART_RATE、direction ASC/DESC。只允许固定排序表达式，缺失置后；返回records/total/summary当前筛选次数/距离/有效时长及覆盖样本数。详情是同一真实摘要DTO，不假装提供GPS/采样/AI。

写Body为activityName/sportType/startTime/distanceM/durationS、可选movingDurationS/心率/步频/爬升/热量/notes；更新带version，删除query version。未知来源/VO2max/负荷字段拒绝400，越权404/版本409。

公开Dashboard不返回私人记录，仅说明暂缓并给/activities链接。登录回跳只允许本地白名单；用户名/密码/原设备API保留。前端真实Axios11及后台29测试通过。

## Batch004已实现（0.4.0）

GET /api/auth/status、GET /api/auth/csrf、POST /api/auth/setup/login/logout：本地访问保护；setup仅首次，BCrypt哈希、会话轮换/HttpOnly/SameSite/CSRF，绝非平台OAuth。

GET /api/devices/providers、GET/POST /api/devices、GET/PUT/DELETE /api/devices/{id}、GET /api/devices/{id}/authorization、POST /api/devices/{id}/sync-check、POST /api/devices/{id}/sync、GET /api/devices/{id}/sync-logs、GET /api/device-sync-logs均已实现确认设计。DELETE带version参数；分页page/pageSize、provider/enabled/keyword或日志operation/status/deviceId。登录主体确定user_id，不接受客户端改用户/状态/凭证。

配置创建201/code0，编辑/删除200/code0，校验400、未登录401、CSRF403、越权/删除404、版本409。条件检查200/allowed=false/BLOCKED；实际sync409并留BLOCKED日志，计数NULL，不发平台请求。Idempotency-Key保证重试不重复留日志。

当前不公开Token/密文，不提供平台OAuth/刷新或导入API。002三个公开基础只读接口保留，响应封装不变。所有新设备接口需要本地登录。Swagger仍未集成，以本文和设计文件为接口说明。

以下是原设计历史描述，已按上述实现。

设备providers目录、devices CRUD/详情/授权元数据、sync-check、sync请求拒绝与单设备/全用户sync-logs，具体路由见BATCH_004_DESIGN.md。新API要求本地账号/CSRF及用户隔离；既有002三个基础API保留。

当前平台全部未接入：条件检查返回allowed=false，直接sync拒绝409并可记录BLOCKED；没有OAuth/Token录入/刷新/真实同步/文件导入接口。不要将此草案当成现有可调用接口。

## Batch002已实现

所有响应为code/message/data/traceId/timestamp，成功code0；参数错误HTTP400/code400，其他路径和写操作HTTP403/code403，服务异常HTTP500且前端友好消息。TraceFilter记录路径、状态和耗时，不记录密码或请求完整凭证。

| GET接口 | 返回 |
|---|---|
| /api/health | 实际H2连接健康、service/version/pid |
| /api/system/info | 从sys_setting读取名称、数据库版本/文件模式、Java/profile/结构版本，无外部服务依赖 |
| /api/dashboard/overview?days=30 | days范围1–90；未接入状态、NULL指标、空活动列表和NULL计划 |

Vite通过/api代理到127.0.0.1:8080，Axios同源调用；15项HTTP/代理检查及实际Axios源代码集成通过。Foundation只有只读非运动数据接口，未实现登录或开放写API；不得在后续接入个人运动数据前跳过用户授权。H2 Console关闭。Swagger/OpenAPI尚未集成，当前接口说明即本文件。

以下为后续业务规划，尚未实现。

Batch 001 设计，尚未实现。业务前缀 /api/v1；统一响应拟采用 code、message、data、traceId。HTTP 状态准确反映认证、权限、校验、冲突和服务异常。分页限定 page/size 范围。

资源：devices/providers、devices/bindings、activities（及 laps/samples/import）、analytics（overview/mileage/pace/heart-rate/load/vo2max）、ai（analyze/chat/training-plan）、training/plans、training/workouts、training/calendar、training/push-logs。完整需求路由以总规范第十二章为准。

异步同步和 AI 任务返回任务标识，轮询查询状态；不得未收到平台成功响应即返回推送成功。所有资源按当前用户授权，第三方回调与 Webhook 独立验证。

建议健康接口 /actuator/health；建议文档 /swagger-ui/index.html 与 /v3/api-docs，Batch 002 配置并验证后才报告为可访问 URL。当前 5180 的 /health 是开发辅助服务健康接口，不是业务 API。
