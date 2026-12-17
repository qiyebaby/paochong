# 技术决策

ADR-072：用户要求正式跑虫品牌及全站密码入口，认证前不显示业务布局，所有业务路由和工作台API要求登录，必要健康/登录/CSRF公开保留。原密码/session/CSRF/数据保持；界面不暴露本地账号/部署/开发批次信息。
ADR-073：用户明确要求工作台真实关联全部运动数据，授权实施该部分（覆盖003相关暂缓），复用H2加权统计/来源/最近记录，累计/周/月与当前范围区分；定时及聚焦更新，不做静态演示或运行状态卡。其余003资料/计划不自动实施。

ADR-070：内部数据转换由系统负责，不向普通用户暴露“映射/预览入库/手动导入/工具选择”；界面只展示连接、同步记录数、日期范围、后台补充及真实重试状态，不把失败藏成成功。ADR-071：真实90快照核实46正常空日/4条1秒精度差；识别官方有日期空回复、允许2秒粒度差但不改源值，启动重放已保存数据恢复错误状态。仅Web应用运行后台任务，维护不触发；原授权/数据保留。

ADR-067：增量基于成功覆盖日期加重叠窗口，补齐后端停机缺口；相对历史任务重启补新日期且过滤超当前窗口，显式自定义范围保持。每日一次历史范围校对，近90天详情超过一天再更新，避免设备晚上传记录永久漏掉。失败范围保留真实标志，不以工作队列走过代替完整成功。
ADR-068：H2连接统一UTC避免IDEA/脚本时区导致队列时间差；schema5添加来源字段/同步状态/详情缓存，旧库先备份，SQL重复初始化检查仅隔离库。授权已有密文/主密钥不变，临时刷新网络失败保授权并退避，invalid_grant才置过期。
ADR-069：详情与FIT操作同活动串行；FIT操作不伪装主要详情刚更新，不把文件额度失败永久拖累主详情。各工具成功原文保留快照，缓存最新用于视图，失败保留旧结果并标STALE/来源消息。未确认分圈配速/距离单位保持原值，完整采样需FIT/明确序列，不伪造曲线。功能测试仍用户负责。

ADR-065：用户授权008-D默认绑定后近90日历史及每15分钟最近7日增量，队列/配置/日期/重试持久化H2；单worker短步，不使用Redis；启动恢复，暂停/自选范围可管理。逐日limit达到边界记可能截断，官方历史权限不猜，不以尝试过等同完整同步。
ADR-066：自动补全官方详情/分圈，保存全部原始返回及原生sportType/LabelId；结构化展示和有来源的分圈指标，未知单位不换算，不制造逐秒曲线。FIT链接按需以遵守官方共享额度；仅开发/编译类型检查，功能/视觉由用户。

ADR-063：ECharts5.6.0及zrender5.6.1/tslib2.3.0从公共只读npm缓存复制到项目缓存offline安装，不改系统。SVGRenderer和六份SSR渲染用于图表验证，不当作浏览器视觉；按需分图表核心/渲染chunk，不提高告警阈值。启动日志可指定STUDIO_BATCH_ID=007，应用0.8.0/schema4沿用。
ADR-064：用户最新明确功能测试交给本人，后续直接开发，仅必要编译/类型检查；不自动做整套单元/联调/浏览器流程。既有本批测试结果保留，页面未实测不标用户验收通过。服务仍可按需启停，开发测试后关闭。

ADR-061：用户授权下一批开发，基于已有真实H2运动记录优先007-A独立数据分析页面；003仍暂缓，006/008后续/009不自动开展。ECharts按既有规范，引入项目依赖，不换框架。
ADR-062：分析仅当前用户未删除运动摘要，时区转换/半开时间范围/配对加权配速及有效时长加权平均心率，返回样本覆盖率，NULL不当0；趋势明确为日/月聚合，不伪造单次采样、VO2max或负荷。

ADR-058：本人真实MCP快照证实JSON编码text含稳定LabelId/SportType100与Unix秒窗口，采用有界解码/严格记录块解析，非Open API字段。当前只映射已核实Outdoor Run/100，不以显示编号/日期补ID或时间；记录Duration与窗口差异保持原Duration，不猜移动时长。
ADR-059：用户已授权开发测试期间按需启停项目后端，测试结束关闭；默认仍由本人IDEA运行。允许正常停机窗口只读H2/一致备份和服务层导入自己的数据，不绕过认证/文件锁，不停止其他程序。覆盖ADR053的“开发绝不启停”限制。
ADR-060：快照预览/导入独立，Controller只接受本人snapshot ID，服务端解析/固定COROS/用户隔离；事务校验和唯一键去重，既有/用户删除记录不覆盖不恢复。真实入库审计明确不是重新云端读取，原始快照保留；无DDL，H2备份/重启验证先行。自动增量、详情与FIT另行验收。

ADR-057（覆盖ADR055–056的当前路线建议）：用户最终决定只使用官方COROS MCP，Open API文档留历史参考，本阶段不申请/配置/开发Partner API。无需Open API clientSecret或模型API Key；Java后端动态注册MCP public client、本人OAuth授权、加密Token、直接工具调用。服务依赖官方网络及本人授权，原始读取到规范化/增量分阶段验收，不假报实际成功。

ADR-055：新提供COROS Open API V2.1.1为官方合作伙伴直连REST/推送方案，推荐优先评估用于正式运动同步；前提是应用申请审核clientId/clientSecret、个人资格及回调获批确认。不能用MCP动态注册或Token代替Open API凭证；旧实现/数据保留，确认条件后独立适配，不仅更换URL。
ADR-056：Open API每次查询最多30天、最早前三个月；刷新文档返回result/message并延长当前Token有效期，不照搬MCP旋转Token流程。数据按speedValue/speedType/单位和真实缺失值映射，FIT及Webhook独立验收；本次仅资料评估，不启动/重启IDEA后端或实现接入。

ADR-053：用户改为IDEA自行启动/重启后端以查看日志。后续开发仅构建及隔离测试，正式8080/H2由用户IDEA管理，不自动停止/重启其进程；脚本保持PID所有权保护，不修改H2独占文件锁。
ADR-054：直接main复现sqlSessionTemplate依赖链底层H2密码错误；dev-only EnvironmentPostProcessor在DataSource前只读原.runtime密码/密钥，环境及显式配置优先，prod/test不加载，不生成替代秘密。提供Community兼容Application运行配置，不在其中填秘密；数据库/技术栈/业务代码不变。

ADR-048：008-B本地发布0.8.0/schema4，幂等增量添加两张COROS表及授权endpoint元数据。升级前旧schema3已备份，备份清单/恢复兼容1–4；不清库/重置密码，不引入MySQL/Redis。
ADR-049：官方只读结果保存RAW_CAPTURED且规范导入数0，最近20份快照可刷新后回看；没有真实结构证据前不推测ID/单位/运动类型并写running_activity。通用同步仍明确拒绝，原始读取独立。
ADR-050：第三方HTTP401映射409，不误注销本地会话；前端高驰授权/验证/读取独立120秒超时，后端每次15秒有界请求。日志只记方法/主机/端点/状态，去除claim会话标识，不写查询串/正文/Token。
ADR-051：主密钥通过环境或Git忽略的.runtime/credential-key.json独立持久化；已初始化而密钥文件丢失时拒绝生成替代，恢复须保管原数据库密码及原主密钥。数据库快照不捆绑明文主密钥。
ADR-052：本地38项测试的COROS响应是隔离夹具，真实外部503/EACCES单独记录，不宣布本人绑定成功。浏览器三种渲染失败，SSR/源代码与真实视觉验收分开；当前子任务等待用户验收和联网，不推进其他批次。

ADR-045：用户“开始对接”授权008-B；按下载官方客户端动态注册、PKCE、browser claim及无状态MCP实现Java，优先大陆/自动区域，第三方密码不进平台。
ADR-046：新增加密待授权会话和后端独立持久密钥；授权状态只有token与MCP真实验证后改变。官方连接失败显示明确错误，不模拟成功。
ADR-047：工具输入取官方文档和实时tools/list；读到原始数据但字段未确认时保存私有原始快照/待适配状态，不猜活动字段并假同步。先解决真实授权和数据取得。

## Batch005实施决定

ADR-038：用户授权下一批次，实施运动记录独立单元；只新增摘要表和管理界面，003总览仍暂缓，006解析不提前执行。
ADR-039：手工新增固定MANUAL和服务端UUID来源，禁止伪造设备/负荷/VO2max；列表可读未来来源，非手工记录暂不手工改写。统一m/s/UTC和缺失值。
ADR-040：schema3增量/升级前备份、备份表计数/旧版本恢复兼容；沿用H2、当前依赖/用户会话/CSRF，不引入MySQL/Redis。
ADR-041：保留真实表单model/name，活动列表/详情登录回跳使用固定本地路由白名单；无GPS/采样不绘制虚假曲线，不在公开Dashboard暴露私人记录。

005已实施0.5.0/schema3：依赖版本保持，NullableNumberInput统一AntD可空值转换，不放宽TS；日期界用本地时间转UTC，排序表达式固定、缺失置后、所有查询user_id过滤。可选字段清空用显式SET NULL，设备/导入源编辑只读，保存不能伪造provider。Maven29/实际Axios11/表单7通过，自动浏览器仍受限。
Dashboard仅提供记录页链接并说明汇总暂缓，003整体未实施。备份表计数扩展running_activity，恢复支持1/2/3；旧0.4正式备份先保存，再部署增量。

### 004验收修复决策（2026-12-14）

AntD Form使用finish必须绑定真实reactive model与字段，不能仅依赖v-model输入控件；缺model时组件不会发finish。登录与设备保存统一修复，并增加组件处理器回归，保留既有手动业务校验/CSRF/账号密码。没有新依赖/数据库或批次变更。

## Batch004计划调整

用户明确暂缓Batch003实施，设计已完成但不标开发完成/验收。BATCH_003_DESIGN.md保持原样，ADR027–031仅保留历史草案，不要求Batch004实施Dashboard、profile或跑步表。

当前只设计设备与来源管理，用户确认设计后才编码；沿用H2、现有架构和蓝白亮暗UI，不研究或猜测平台实际OAuth/能力，不做导入解析，不引入MySQL/Redis。

### Batch004已确认设计（开始实施）

用户“确认，请继续”已授权下列ADR032–037实施。当前仍不开发Batch003/005，不再次等待设计批准。先备份旧版本文件库后增量升级，核心版本发布0.4.0，保留原0.2.0产物用于回退。

### Batch004最终实施记录

ADR032–037已按确认方案实现；依赖版本不变，没有新增Redis/MySQL/第三方HTTP库。schema2的唯一初始化入口仍是SpringSQL，原数据/账号保留，新表空起步；本地密码首次由用户设置，无默认密码。

设备API取当前登录主体，Body白名单、CSRF、会话轮换、账号隔离、乐观锁与逻辑删除。凭证结构和AES-GCM可用但无Token/OAuth写API；密钥未配置时拒绝加密，不影响无凭证配置。

Provider当前平台UNKNOWN/NOT_IMPLEMENTED，文件能力NOT_APPLICABLE；所有条件检查/同步请求均BLOCKED且计数NULL，不做真实同步。只有条件检查HTTP200，实际同步请求409，操作类型明确。

0.4构建及21测试通过；前端路由按需加载，设备435KB，原Dashboard不承担整个设备模块；新增移动导航，原颜色/亮暗key保留。真实Axios9及主题源码10通过，自动浏览器失败未标通过。

Git仍使用现有可写快照仓库，原.git不改权限/不覆盖，代码和文档提交及bundle归档；Batch003设计文件哈希保护。升级前旧Jar与schema1备份在.runtime/releases和data/backups，不入Git。

- ADR-032：设备配置与真实连接/授权区分；COROS/Garmin未接入/未授权，FIT/本地不适用/无需授权但导入未开放；来源目录能力官方UNKNOWN、应用NOT_IMPLEMENTED。
- ADR-033：user_device_config/device_authorization/provider_sync_log三表，用户关联、版本/逻辑删除、保留日志快照；不建003跑步/profile表。
- ADR-034：凭证只在后端AES-GCM密文结构及独立主密钥，当前无真实Token/OAuth接口，DTO/日志不输出密文或秘密。
- ADR-035：新增设备写接口先落实必要本地会话/CSRF/账号隔离，与平台OAuth分别处理；保留002三个基础公开接口，不实施003个人资料。
- ADR-036：条件检查及被阻止请求可留真实日志，allowed=false、BLOCKED、计数NULL，不返回同步成功；统一Provider未接入实现不发平台请求。
- ADR-037：唯一增量SQL/升级前备份，版本2及新增表备份校验适配，保留旧数据/旧备份；确认后才编码。

完整设计BATCH_004_DESIGN.md。来源创建后固定，编辑本地显示配置；其他平台功能留官方研究批次。

## Batch003设计草案（设计已完成，实施暂缓，未生效）

用户已验收Batch002，并要求先确认Dashboard布局和基础设置结构。详细方案BATCH_003_DESIGN.md；沿用既定依赖/H2/蓝白亮暗设计，不引入Redis/MySQL。

- ADR-027（待确认）：新增最小running_activity摘要表支撑真实统计，不提前实现采样/路线/设备接入；正式库不插入演示数据，测试夹具只在隔离库。
- ADR-028（待确认）：全部累计与当前范围明确分开，配速/心率按有效距离/时间加权，NULL与覆盖率/来源显式返回；不跨平台合并未知训练负荷或编造VO2max/疲劳。
- ADR-029（待确认）：user_profile与sys_user一对一，身体参数可空，目标秒数、单位偏好、时区及乐观锁；统一内部单位，展示转换不重写数据。
- ADR-030（待确认）：接入个人数据前落实轻量本地账号、BCrypt、HttpOnly会话/CSRF和账号隔离；保留公开健康及非敏感信息，不直接开放PUT。
- ADR-031（待确认）：保留唯一幂等初始化方式，升级前备份，增量升级及备份版本/表校验同步更新；不重新初始化或删除H2。

确认前仅保存设计文档及Git快照，现有接口与应用不变。

## Batch002正式实施决策（2026-12-11，先于工程搭建）

用户已确认Batch001验收并授权Batch002，以下决策覆盖旧阶段记录：

- ADR-016：暂不启用Redis；不安装/启动/连接现有服务，不引入Redis Starter、Redisson或预留缓存/队列依赖。普通业务直接用H2，未来有实证需求再评估。旧ADR006及图中Redis仅历史，不属于当前架构。
- ADR-017：H2正式文件路径改为项目根data/h2/ai_running_studio.mv.db；备份为data/backups，隔离恢复为data/restore；旧storage/data路径未创建，无需迁移。连接信息统一配置，启动器注入规范绝对根目录及本机凭证，不在临时或target目录建正式库。
- ADR-018：本批次只建sys_user、sys_setting基础表与Flyway版本表，不提前建跑步/设备/AI/计划业务表。所有初始化只有Flyway入口，支持重启而不重复插入。
- ADR-019：必需GET接口为/api/health、/api/system/info、/api/dashboard/overview；前端真实调用，运动指标未知保持NULL、列表为空，不展示虚构数值。Spring Security保留默认安全机制，仅公开基础只读接口，其他路径与写操作默认拒绝；身份业务后续批次独立实现。
- ADR-020：Vue3/TS/Vite/Ant Design Vue/Pinia/Router/Axios/Lucide沿用，复用已验收蓝白SaaS视觉变量与亮暗偏好。Batch001辅助页原样保留，5173提供新的真实Vue后台。
- ADR-021：Maven使用现成发行版与JDK17的项目局部脚本，不改系统PATH；依赖版本先核实可获得的兼容组合并通过真实编译测试后记录。重要独立任务同步记日志并Git提交，Batch002完成后暂停，不开始Batch003。
- ADR-022：当前网络及Git目录写入受限；尝试只读缓存作为Maven本地文件镜像/npm离线源，所有新增依赖和产物写入项目。若缓存不足，明确记录，不伪造安装或提交成功。
- ADR-023：本批次基础SQL使用Spring Boot内置spring.sql.init，schema/data脚本全部幂等，仅一个初始化入口；不同时执行Flyway。当前无复杂迁移需求，Flyway作为未来迁移方案重新评估，原ADR013设计在本批次由此替代。
- ADR-024：已实际验证并锁定Java17.0.12、Spring Boot3.5.7、MP3.5.14、MyBatis3.5.16、H22.2.224；后两者因新版本压缩包未缓存显式选取可获得的版本，经过实际CRUD/重启/备份恢复/API测试。不是宣称这些为当期最新版，后续网络恢复后单独评估升级。
- ADR-025：Vue3.5.24/Vite5.4.21/TS5.1.3/AntDesignVue4.2.6/Pinia2.3.1/Router4.6.3/Axios1.13.5/vue-tsc1.8.27已安装构建通过。图标复用已验收SVG，不因当前Lucide压缩包不可取得而更换框架；ECharts在有真实图表的批次再接入。
- ADR-026：原.git因当前权限无法创建index.lock，保持原样；真实Git提交保存到可写.runtime/git-snapshot并导出git-snapshots/BATCH_002.bundle，提供可审阅/导入记录，不伪称原仓库已提交。构建使用Node调用Maven，不关闭PowerShell执行策略或浏览器安全检查。

以下为历史选型记录（2026-12-11，Batch001后的V1.1修订），当前Batch002实施以顶部ADR016–026及实际配置为准。

| 编号 | 决策 | 原因与边界 |
|---|---|---|
| ADR-001 | 前后端分离 Monorepo；后端采用模块化单体 | 本地部署易维护，未来可扩展多用户，不提前引入微服务 |
| ADR-002 | Vue 3、TypeScript、Vite、Ant Design Vue、ECharts、Pinia、Vue Router、Axios、Lucide；日历 FullCalendar | 严格遵守规范；具体依赖版本在 Batch 002 查兼容性并锁定 |
| ADR-003 | Java 17、Spring Boot 3、MyBatis-Plus、H2文件库、Spring Security、Jackson、Spring Scheduler | Redis当前停用；不引入尚无需要的HTTP/AI依赖，不修改系统PATH |
| ADR-004 | Maven 构建；AI 自定义可替换适配器，兼容 OpenAI 格式 | Maven 当前不可用，后续优先项目范围 Maven Wrapper；不在本批次下载安装 |
| ADR-005 | 原MySQL8独立实例方案已被ADR-012替代 | 不再要求安装或配置MySQL8；现有MySQL5.7完全保留，历史检查不作为项目阻塞条件 |
| ADR-006 | Redis旧方案已由ADR016替代 | 当前不安装、不启动、不连接、不引入依赖 |
| ADR-007 | COROS MCP 与 Partner API 分开适配；Garmin 仅官方 API | 第三方能力须依官方实际工具、授权范围及资格确认；本批次没有任何设备接通 |
| ADR-008 | 本批次提供 5180 环境验收页 | Node 标准库静态辅助服务，明确区别于 5173 Vue 与 8080 Spring；没有运动演示数据，不替代业务框架 |
| ADR-009 | 本批次只建目录、文档、环境工具 | Batch 002 建基础框架及数据库，Batch 003 优先可视 Dashboard；本批次不执行 DDL、不实现业务功能 |
| ADR-010 | Batch001辅助页采用蓝白SaaS布局及CSS变量亮暗主题 | 根据用户明确视觉反馈参考Vben Admin，不新增业务菜单、不引入Vue框架；localStorage只存主题，不存凭证；脚本和健康请求限同源CSP |
| ADR-011 | UI修改后仅重启已核对身份的辅助服务，随后页面读取最新文件 | 保留原启动器和/health JSON，避免重复启动；独立浏览器测试不复用或结束用户浏览器，超时如实记为未验收 |
| ADR-012 | H2 2.x文件持久化，单后端进程管理 | 用户指定；默认storage/data/h2/ai-running-studio.mv.db；不使用mem、不启用AUTO_SERVER/TCP，不依赖MySQL；数据目录绝对路径预检，禁止误建/覆盖旧库 |
| ADR-013 | Spring Boot自动连接 + Flyway唯一迁移入口 | H2/Flyway随Boot BOM，MP用Boot3 starter；schema.sql不重复执行，迁移失败不清库；当前只设计，Batch002实现 |
| ADR-014 | 一致性备份ZIP + 原始文件清单 + 隔离恢复验证 | 在线BACKUP TO或停机冷备，不运行中直接复制.mv.db；升级前备份，默认7日/4周/6月保留；替换前停止后端、留旧副本及回滚 |
| ADR-015 | SQL方言只在迁移/Mapper配置层适配 | ASSIGN_ID/BIGINT、UTC、参数绑定、标准SQL；不使用MODE=MySQL，不依赖MySQL专有函数；未来可迁移PostgreSQL/MySQL |

## 架构与职责

```mermaid
flowchart LR
  Web[Vue Web] --> API[Spring Security + REST API]
  API --> Services[Activity / Analytics / Training / Device Services]
  Services --> Mapper[MyBatis-Plus Mapper]
  Mapper --> DB[(Embedded H2 file / MVStore)]
  Services --> Files[Local Storage]
  Services --> Providers[RunningDataProvider + Capabilities]
  Providers --> Official[COROS MCP / Partner API / Garmin Official]
  Services --> Stats[数据统计 + 训练规则]
  Stats --> AI[AI Adapter + 内部授权工具]
```

Controller 处理 HTTP；Service 处理权限和业务；Mapper 访问数据库；Provider 负责第三方协议；DTO/VO/Entity 分离。common 统一响应与异常，config 配置，security 身份与资源授权，integration 平台适配，activity 数据导入，analytics 统计，ai 分析及工具，training 计划及版本，calendar 排期，notification 通知，system 用户及配置。

## 数据、安全与可靠性

- 所有用户数据查询必须包含当前用户 ID，拒绝越权 ID 访问；第一阶段本地单用户仍保留租户隔离模型。
- 内部距离 m、时长 s、配速 s/km、速度 m/s、心率 bpm、步频 spm；时间保存 UTC，并保留来源时区，按用户时区聚合周/月。
- 缺失指标为 NULL；设备原始负荷、估算值与内部统一算法分开保存，标注数据来源、算法版本和可信度。
- 运动去重唯一键 user_id + provider_code + external_activity_id；文件 hash 用于重复导入检查。增量同步保留重叠窗口，分项失败可重试，不以不完整数据覆盖完整数据。
- OAuth Token 和 AI Key 只在后端 AES-GCM 加密存储；主密钥来自环境或本机安全存储，不入 Git。日志脱敏，前端不得接收第三方密钥。OAuth state、PKCE、回调 HTTPS 按官方要求实现。
- Spring Security 本地同源优先；跨域仅允许实际本机前端来源。会话凭证使用 HttpOnly Cookie，写请求保留 CSRF 防护；认证方案在 Batch 002 落地验证。
- 文件上传限制大小、类型、路径和解析时间；原文件存储隔离，禁止路径穿越；XML 禁用外部实体。
- 同步包含限流、超时、Token 刷新、失败补偿和持久化任务；Webhook 验签和幂等，COROS MCP 用轮询。
- AI 读取经权限校验的内部工具，不执行任意 SQL；计划写入由业务规则验证，设备推送需用户确认；保留计划版本与 AI 数据快照。
- 实际HTTP监听仅本机；H2嵌入后端，不开数据库网络端口。现有MySQL5.7属于用户原服务，不作项目依赖且不修改。

兼容性与完整方案见H2_DATABASE_ARCHITECTURE.md：缓存Boot3.5.7 BOM管理H2 2.3.232/Flyway11.7.2，MP3.5.14 Boot3 starter为静态参考；无现有pom.xml、未锁精确版本，外网连接失败，运行兼容性待Batch002验证。Batch001验收页及脚本保持不变，页面中的MySQL检查属于历史环境快照，不再代表现行数据库目标。

## COROS提前接入
ADR-042：用户已有设备记录，008提前优先于006/007，先官方MCP OAuth和只读首次同步。
ADR-043：执行环境官方443报EACCES，未取得实际OAuth/工具资料，不猜地址/scope/client注册，不把004配置当绑定；Partner与MCP独立。
ADR-044：本地官方客户端作为Java接入依据，采用浏览器授权/claim，不用legacy密码流、不装OpenClaw替代平台；正式Token仍H2加密，不照搬明文JSON。文档能力与实时部署/真实授权分开。

ADR-074：工作台/api/dashboard/overview接受range（7D/30D/90D/MONTH/YEAR/ALL），返回current/lifetime/month/recentWeek，复用RunningAnalyticsService的用户隔离、跑步类型、北京时间和有效样本加权。累计不受当前筛选影响；15秒轮询及focus/visibilitychange刷新，范围变更使用请求序号防旧结果覆盖，卸载清理定时器和事件。请求失败不保留冒充最新的旧统计；401业务响应统一返回密码入口。
ADR-075：原.git只读且当前用户归属不同，不修改系统Git配置，继续使用现有.runtime/git-snapshot与git-snapshots bundle做可恢复快照。正式库/密钥/缓存不入Git。用户仍IDEA管理后端，本次只必要构建，不运行自动功能/视觉验收。
`nADR-076：90天是默认范围而非硬上限。MCP文档允许指定更早日期，未承诺全量历史保留；增加180/365和0=全部，全部从1970-01-01分30天查询，饱和细分单日，错误保留不假成功。历史完成后增量与近期校对；现有整数与JSON状态兼容，无DDL/删除。

ADR-077：长范围(>90天)以30天窗口排队，数量达到limit/字段格式问题及多日请求多次失败细分逐日；failedEndDates/dailyDates存现有JSON，旧队列默认batchDays=1兼容。0=全部从Unix历元覆盖，不把若干空窗当成最早记录。单日仍可能达到官方单次上限，保持PARTIAL，不冒充已全量。首次补齐后长范围每日30天校对、短范围原每日校对保持，15分钟增量与旧失败补偿。更老已上传记录可通过重新同步所选历史校对。
`nADR-078：顶部页面Tab按路径区分，工作台永久固定，支持固定/关闭/其他/左右，KeepAlive按路径独立缓存并关闭时清理；详情使用路由id props，避免多个缓存实例跟随全局route串数据；停用页面暂停轮询。ADR-079：记录页中文查询草稿与已执行条件分离，显式查询/重置，后端排序与中文分页，移除开发统计及新增入口。ADR-080：详情统一仅已核实字段/明确单位解析，兼容文本及结构化；已有成功快照启动本地归一，不重拉网络，不以分圈当整场，不填猜测值。

ADR-081：Tab路径白名单与sessionStorage仅元数据，工作台不可关闭/取消固定；KeepAlive具名包装按path隔离，include来自打开标签关闭后清理，最多40缓存；ActivityDetail id由props注入不读全局route，异步结果核对id/请求代次；用户退出/会话过期清空标签。
ADR-082：详情原始返回证据包括Training Load、Average Power、Average Stride Length、Elevation Gain/Loss和Moving Average Pace。统一Mapper只明确单位及已知语义，整场不取分圈，数据不存在保持NULL；移动配速不倒推移动时长，训练重点不当VO2max。实体已有列写入用用户/删除/版本条件；其他指标仍存原payload、从summary展示，无DDL。用户下次启动按200条分页本地归一成功缓存，异常记录不阻断启动。
`nADR-083：Vben5.5.7官方common-ui工作台和主题源码为当前参考，保留MIT来源；完整Vben依赖workspace单体仓库，暂不重写认证/路由/业务。移植工作台头部和指标布局到既有AntD，统一主题变量支持主色/背景/卡片/圆角持久化，保留亮暗/真实数据。

ADR-084：Vben公网获取失败时使用本机官方同源5.5.7公共包源码和MIT，工作台头部/指标结构适配，不借用其中静态示例待办/项目/团队值。完整@vben/layouts/common-ui依赖workspace内部包，整套迁移需独立工程，当前仅组件移植及偏好设计。
ADR-085：外观设置用Hex白名单与每模式独立背景/卡片，CSS变量/AntD tokens/图表同源，自适应前景色与强调色对比，localStorage存偏好，不写业务库。来源SVG本地化，Garmin用已安装Iconify Simple Icons；COROS自绘字标识别明确不是官方图形资源。问候/日期是真实浏览器时间，无天气服务不展示模拟天气。

ADR-086：主内容取消最大宽度居中以利用可用空间，紧凑边距不改变侧栏/主题。首页ALL固定统计而非仅隐藏筛选；快捷入口并入趋势卡顶部，后台刷新不变。
ADR-087：表格默认10、ResizeObserver测表区减表头得到y高度，行高32–48适应页大小；分页不置入可滚动表体，列对齐及排序背景统一。详情摘要提取纯展示组件并作为高驰首Tab slot，原有API/内容保留，不用多个独立页面堆叠；固定可用高度内部滚动，矮屏不强行承诺无滚动。
`nADR-088：ADMIN和USER分端，管理员不授跑步数据能力；保留原用户id1和H2数据，schema6增量，不重置库。admin只首次创建，配置默认123456经BCrypt持久化，不覆盖原密码。注册固定USER不接受角色，登录会话role/permissions按DB确认。ADR-089：角色默认权限+用户覆写，账号/角色权限变更auth_version吊销会话；平台策略限制配置/外部OAuth/后台同步，已同步记录仍可查看。
