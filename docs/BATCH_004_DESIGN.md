# Batch 004 — 运动设备管理与数据来源管理

设计版本0.1，2026-12-11；用户已确认并实施，当前0.4.0。以下保留确认时的范围与设计。Batch003设计已完成、实施暂缓，原设计文件原样保留。本方案不依赖003的profile、Dashboard统计或跑步表。

实施结果：新设备与登录页、H2三表/密码哈希、CRUD/会话/CSRF/用户隔离/Provider/BLOCKED日志已完成；Maven21测试、Vue构建、真实Axios9和主题源码10通过。现有库增量schema2，新旧备份恢复已验证；未调用平台，无模拟授权/同步/导入。自动浏览器仍目标崩溃/启动超时，视觉待用户验收，未进入005。

## 范围与当前基础

沿用Vue3/TS/Vite/AntDesignVue/Pinia/Axios、已验收蓝白SaaS亮暗主题，后端Java17/SpringBoot/MyBatis-Plus，H2正式文件data/h2/ai_running_studio.mv.db。当前只有sys_user/sys_setting两表和三个只读基础API，设备模块不存在；5173/8080服务健康，Git快照f96c23d。

只实现本地配置增删改查、来源分类、状态展示、授权安全结构、统一Provider及同步记录。不实际调用COROS/Garmin，不猜OAuth URL/参数/工具/作用域，不做导入/FIT解析、不建跑步表、不引入MySQL/Redis。

## 页面布局

新增侧栏“设备与数据来源”，路由/devices；原Dashboard与主题保留。

```text
设备与数据来源                              添加设备/来源
本地配置数          已启用配置数          平台已授权数
来源筛选 / 启用状态 / 名称搜索
[设备配置] [同步记录]
名称/型号 | 来源 | 连接状态 | 授权状态 | 最近成功同步 | 启用 | 操作
操作：查看详情、编辑、检查同步条件、删除本地配置
```

- 添加/编辑使用抽屉或弹窗：来源、名称必填，型号/备注可选，配置启用开关。名称去首尾空白并校验长度，前后端校验一致。
- 来源可选COROS、Garmin、FIT文件、本地导入。来源创建后固定，编辑名称/型号/备注/启用状态；换来源通过新建，防止未来凭证及同步历史串平台。
- “配置已启用”只描述本地开关；不使用它推断连接或授权。FIT/本地配置只描述未来来源，当前不提供文件选择、导入或解析按钮。
- 详情展示配置、授权元数据与最近检查/请求记录；不展示Token、密文、主密钥或Client Secret。
- 删除确认明确“删除本地配置，操作记录保留”，不是平台解绑/撤销授权。服务端成功后才移除前端记录，失败保留状态。
- 同步记录支持设备/来源/状态筛选和分页，区分“条件检查”“同步请求”；没有真实记录则空状态，无演示成功日志。
- 桌面使用表格，窄屏使用可滚动表格或摘要卡；抽屉、表单、标签、加载/错误/空状态随亮暗主题同步，不增加未实现的业务菜单。

## 状态真实性

| 来源 | 连接状态 | 授权状态 | 本批次同步能力 |
|---|---|---|---|
| COROS / Garmin | 未接入 | 未授权 | 未实现，不能实际同步 |
| FIT文件 / 本地导入 | 不适用 | 无需授权 | 导入/解析未开放 |

最近成功同步时间取真实SUCCEEDED同步记录，当前必为NULL。新增配置不会生成成功同步或已授权状态。连接/授权/同步状态均由后端事实及Provider元数据生成，客户端不接受写入这些状态。

现阶段Provider的“应用实现”明确NOT_IMPLEMENTED；“官方支持”记UNKNOWN，不能把尚未实现说成官方不支持。平台OAuth/读取/写入/Webhook能力留到专门批次研究后更新。

## H2数据库结构

新增三张设备相关表，保留已有两表；只做增量、幂等升级，不重新初始化或删除数据库。

| 表 | 主要字段/职责 |
|---|---|
| user_device_config | id BIGINT/ASSIGN_ID、user_id、provider_code、display_name、device_model、notes、enabled、version、deleted、created_at/updated_at/deleted_at |
| device_authorization | id、device_config_id唯一、user_id、provider_code、authorization_status、platform_account_id/label、access_token_ciphertext/refresh_token_ciphertext、key_id/crypto_version、expires_at/scopes、created_at/updated_at |
| provider_sync_log | id、device_config_id/user_id、provider_code/name快照、operation_kind、request_id/idempotency_key、trigger_type、status、started_at/ended_at、总数/成功数/失败数、error_code/安全错误说明 |

配置与现有sys_user关联；授权为配置一对一元数据，仅平台来源建立未授权占位，Token和平台账号字段全部NULL。文件来源授权状态由目录规则返回NOT_REQUIRED，不存凭证。

配置索引(user_id,deleted,provider_code,updated_at)；授权配置唯一约束；日志索引(user_id,device_config_id,started_at)，请求幂等约束(user_id,idempotency_key)。user_device_config同时提供(id,user_id)唯一关系，授权/日志使用复合外键或等价校验避免跨用户关联。

配置删除采用逻辑删除，详情/列表排除；日志保留名称/来源快照，仍只对原用户可见。清理本地凭证不声称已调用平台撤销接口。已有实际授权的处理以后依官方撤销能力设计，本批次没有这种授权状态。

字段采用标准类型、UTC时间和参数绑定。状态用受控枚举/约束，版本用于乐观锁；不使用MySQL专属SQL或兼容模式。来源名称不强加物理设备唯一性，用户配置不等于硬件识别结果。

## 授权信息安全结构

当前不提供Token录入、OAuth发起/回调、刷新或撤销API，未授权记录不能由用户提交状态改成AUTHORIZED。当前不要求配置真实平台密钥，不能拿用户密码模拟平台登录。

预留后端AES-256-GCM加密服务：每次随机96位nonce、认证标签与密文版本；AAD绑定user_id/device_config_id/provider_code，防止密文跨用户或平台串用。主密钥经环境或本机受限密钥文件加载，key_id支持后续轮换；密钥不存数据库、不入Git、不与普通数据库备份放在一起。

密文列不出现在前端DTO、普通日志或错误响应。当前只建立元数据/加密基础及隔离测试，不写真正第三方Token；未来缺少密钥时拒绝保存凭证，不明文回退。恢复凭证时必须另外安全恢复匹配密钥。

## 本地配置权限

现有写接口默认拒绝，不能为CRUD直接全部放行。拟加入设备配置所必需的轻量本地账号初始化/登录：沿用sys_user、密码BCrypt哈希、HttpOnly/SameSite会话Cookie与CSRF，不引入Redis、第三方登录或Batch003个人资料。

这只用于本地配置访问，与运动平台OAuth分别处理。保留Batch002三个非敏感基础只读接口，新设备及日志接口要求登录；首次在页面为现有local账号设置访问密码，不要求把密码发送给开发助手，不预置默认明文密码。

所有user_id来自后端登录主体，不能信任请求携带的用户ID。用户越权/已删除资源返回统一404；未登录401、缺CSRF403、参数400、版本/状态冲突409。DTO白名单排除凭证、授权/连接状态，拒绝非法来源及长度；编辑/删除检查版本，失败不丢失前端草稿。

## API草案

| 方法/路径 | 功能与本批次行为 |
|---|---|
| GET /api/devices/providers | 可配置来源目录、类别、应用未接入状态及待核实能力；不是设备连接结果 |
| GET /api/devices | 当前用户配置分页，provider/enabled/keyword筛选 |
| POST /api/devices | 创建本地配置，平台状态仍未授权/未接入 |
| GET /api/devices/{id} | 当前用户配置详情及安全状态元数据 |
| PUT /api/devices/{id} | 更新名称/型号/备注/启用状态和version，不更新来源或凭证/状态 |
| DELETE /api/devices/{id} | 校验版本后逻辑删除本地配置，清理本地凭证并保留日志 |
| GET /api/devices/{id}/authorization | 仅状态、账号标签/有效期/是否存有凭证；当前未授权、无凭证 |
| POST /api/devices/{id}/sync-check | 真实执行配置/接入条件检查，返回allowed=false及阻止原因，记录READINESS_CHECK日志 |
| POST /api/devices/{id}/sync | 当前拒绝实际同步，HTTP409/NOT_IMPLEMENTED；可记录真实被阻止请求，绝不返回同步成功 |
| GET /api/devices/{id}/sync-logs | 当前用户单配置操作记录 |
| GET /api/device-sync-logs | 当前用户设备/来源/状态/操作类型分页筛选 |

保留code/message/data/traceId/timestamp封装；POST创建可用201/code0，编辑/删除200/code0；条件检查HTTP200仅表示检查请求完成，数据明确allowed=false，不代表同步成功。

当前UI实际同步按钮不开放，保留“检查同步条件”这个真实操作。检查日志标operation_kind=READINESS_CHECK，不能计作运动同步。直接同步请求被阻止时标ACTIVITY_SYNC/BLOCKED，计数NULL；不能用0条处理记录包装成功。

状态模型预留NOT_STARTED/PENDING/RUNNING/SUCCEEDED/FAILED/BLOCKED/CANCELLED，但本批次只有初始未开始与真实检查/拒绝产生的BLOCKED；不模拟队列执行或RUNNING→SUCCEEDED。最近成功同步与最近检查时间分开。

另加入仅必要的本地auth/status/setup/login/logout/csrf接口，具体路由和会话保护在确认后实现；不是COROS/Garmin授权接口。

## 设备扩展方案

ProviderRegistry按provider_code选择实现，统一RunningDataProvider/ProviderCapabilities/ProviderContext，提供来源描述、能力查询、前置检查及同步请求入口。Context只由业务层创建并带当前用户/配置，凭证仅在后端按权限解密。

本批次各平台使用明确未接入的实现，同步入口返回受控NOT_IMPLEMENTED，不发第三方HTTP请求、不产生运动数据。Controller处理HTTP，Service负责用户/状态/事务，Mapper访问H2，Provider处理平台能力边界。

后续官方研究完成后替换Provider实现；COROS MCP与Partner API各自适配，不混授权/参数；Garmin仅官方方案；FIT/本地导入以后接独立解析器。未知能力使用UNKNOWN，不提前猜工具名、scope、历史回溯范围或推送支持。

## 增量升级及验收计划

004-A（当前）：计划调整、检查、设计/日志/Git快照，等待用户确认。
004-B：升级前真实备份；本地配置访问保护、三表/必要密码哈希增量结构、CRUD和用户关联。
004-C：Provider目录/状态、条件检查和被阻止请求日志、授权安全基础，全部不调用平台。
004-D：设备页面/筛选/抽屉/删除/日志/主题；前后端构建、H2重启/权限/状态/浏览器验收；文档与Git归档。

schema.version从现有1升级到2，沿用唯一SQL初始化入口。现有备份/恢复/初始化标记硬编码版本1，必须同步改为实际版本及新增表校验，保留旧备份可隔离验证。升级前用旧版本工具备份，不能先把新SQL写进正式库再声称已备份。

确认后必测：四类配置CRUD/筛选/版本冲突、非法来源/越权/CSRF、逻辑删除与日志保留、H2写入/重启读回、来源状态真实性、客户端伪造已授权状态被拒绝、条件检查和同步拒绝日志/幂等、计数NULL及成功时间NULL；加密往返/随机nonce/AAD错配/缺密钥/DTO不泄露（隔离测试，无真实Token）；旧API和备份恢复回归、两套主题/响应式/控制台/网络。

正式库不种演示设备、授权或成功日志，初始为空，由用户添加真实的本地配置。自动浏览器如仍目标崩溃需尝试可用方式并如实报告；已有人工验收Batch002不撤销。

当前只交付设计。确认后实施Batch004，完成时提供实际页面与服务URL，等待用户验收；不进入Batch005。Batch003后续再安排，届时重新核对schema版本，原设计不覆盖。
