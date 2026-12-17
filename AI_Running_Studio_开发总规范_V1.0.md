# AI Running Studio — 智能跑步训练管理平台

**2026-12-15 紧凑布局修订：** 主区取消居中最大宽度，左右边距约14–18px；工作台无重复页头/日期范围/刷新控件，默认ALL真实数据，快捷入口与趋势同卡放在趋势上方。记录10条默认、紧凑列宽/对齐，排序日期不额外深色；自适应行高/内部滚动，分页留在可见位置。详情数据摘要为第一Tab，指标/分圈/趋势/FIT/原始内容均通过标签，固定面板内部滚动，保留全部数据与多活动隔离。

**2026-12-15 Vben视觉修订：** 查询条件及查询/重置同一行，不再展示更多条件；来源加品牌标识。参考并移植Vben5.5.7工作台公共组件布局（欢迎头部/指标卡/彩色快捷入口），保留MIT；本次没有替换整套Vben Monorepo/认证路由。新增强调色、每模式背景/卡片、圆角/淡彩开关持久化；保留真实统计与亮暗，不填演示天气。完整Vben依赖内部workspace包，需独立迁移而非单包装入。

**2026-12-15 多标签与运动记录修订：** 正式系统顶部页面Tab支持切换、关闭、固定及关闭其他/左右；工作台永久固定。按路径独立缓存，不同运动详情通过id props隔离，退出/会话失效清空，隐藏页面暂停轮询。运动记录只展示中文查询/列表/分页，移除旧标题/刷新/添加/筛选统计与开发说明。详情统一已知字段/明确单位摘要，兼容文本与结构化；训练重点VO2 Max不能当VO2max数值。已有成功缓存在用户启动后端时本地归一，原始数据保留，无DDL。功能/视觉仍用户验收。

**2026-12-15 同步范围修订：** 默认近90天，不作为硬上限。高驰MCP支持明确指定更早日期，文档未注明90天保留限制；界面增加半年(180天)、1年(365天)、全部历史(0)及保留自选日期。全部从1970-01-01开始分段覆盖，不以空月推断已到最早记录；数量达到上限/格式问题分段细分逐日，真实失败保留重试。平台可访问范围仍以实际账号响应为准，不承诺已实际读取完整历史。扩大范围保留原记录；历史补齐后正常增量，长范围每日只校对近期30天，不每日重扫全部，原<=90天日校对保持。

**2026-12-15 跑虫产品界面修订：** 正式系统品牌为“跑虫”，首页叫“工作台”，页面不显示本地部署、本地账号/跑者、Batch、开发进度、系统运行状态等内部信息。输入现有密码后才进入管理布局，所有业务路由及工作台/系统信息API认证，保留健康与登录必要入口、Session/CSRF。工作台复用真实H2跑步统计，累计/本月/近7天与当前筛选分别展示，15秒及页面聚焦更新。用户本次授权工作台实施，003原设计保留，其余资料/计划仍暂缓。功能/视觉由用户验收。

**2026-12-15 用户流程修订：** 数据转换/格式兼容/保存/重试必须由系统自动完成，普通页面不能要求用户理解“映射”、挑字段或预览导入。只展示同步结果/日期范围/后台补充，真实错误自动重试且不假成功。本次已修46正常空日误报与4条精度差拒绝，数据已确认45条；原授权/数据不重置，功能常规验收仍用户。

**008-D反馈实施：** 用户要求自动近90日和清晰完整详情，源码已加入绑定/启动队列、增量补停机/每日校对、日期/暂停/重试与数据完整状态、官方详情/分圈/所有返回保留及分组页面。schema5旧库先备份，编译类型/隔离SQL检查通过；生产迁移和功能由用户IDEA启动验收，未宣称已完成90天同步。未提供/未知单位不猜，逐秒GPS/心率仍需FIT/明确采样后续；其余批次不开展。

**Batch007-A及开发节奏修订：** 用户授权下一批，先完成真实H2运动汇总/analytics页面（ECharts跑量/加权配速/平均心率/范围来源/最近记录），无DDL、003仍暂缓。用户最新要求功能联调和视觉测试交本人，后续直接开发，仅保留必要编译/类型检查，不自动执行早期规范中的整套测试流程；既有结果如实保留，未用户验收不标通过。服务需要可启停，测试结束关闭。
## 项目总体开发规范 V1.6

**Batch008-C真实入库修订：** 用户已验收本人MCP绑定/原始读取，授权继续规范化及测试启停后端。按真实快照LabelId/SportType100/Unix秒/距离时长HRkcal完成预览、事务入库与去重；正式4条/31960m11171s备份后入库、重复0/重启读回4。未知类型格式不猜；schema4无DDL，缺失指标NULL，真实入库审计不冒充重新云端同步。后端测试结束关闭，通常IDEA自行启动。自动增量/详情/FIT及其他批次未实施。

**2026-12-14 用户最终确认MCP路线：** 当前高驰接入只使用官方MCP，不实施合作伙伴Open API，不申请其clientId/clientSecret。Java后端作为MCP客户端动态注册、网页登录授权、加密保存Token并调用工具，不依赖模型API Key。仍必须用户真实授权及后端访问官方云端；本人数据首次读取未验收。沿用现实现/H2/IDEA管理，下一步先完成本人绑定与原始读取，再独立做规范记录映射/增量。下段Open API仅为历史评估，不再是当前开发前提。

**2026-12-14 Open API路线评估：** 用户提供官方coros-open-api-main文档。现优先评估合作伙伴Open API作为正式运动同步路线，需确认审核颁发clientId/clientSecret、个人申请及回调条件；每次查询最多30天、最早前三个月。下面MCP要求及已实现部分保留为历史/备选，不把其Token或动态注册当成Open API凭证，不直接替换代码。详细评估COROS_OPEN_API_ANALYSIS；此阶段不宣称已接入Open API，不改变H2/IDEA管理或开启其他批次。

**Batch008提前接入修订：** 用户授权先高驰绑定，0.8.0/schema4实现官方MCP浏览器授权/动态注册/PKCE/state/Token刷新、设备页绑定入口、三个只读工具和本人私有原始快照。凭证与待授权敏感载荷后端AES-GCM加密，真实MCP验证后才AUTHORIZED；未知字段不猜写运动记录。当前本地实现/回归完成，真实高驰联网和本人授权仍待验收；不把外网EACCES或下载文档当成绑定成功。003设计保留且实施暂缓，006/007及训练写入未启动。H2/已有账号数据/亮暗UI保留，不接MySQL/Redis。详见BATCH_008_DESIGN及COROS_CONNECT_GUIDE。

**Batch005实施修订：** 用户授权运动记录独立单元，0.5.0/schema3增量活动表、登录隔离CRUD/筛选/详情/手工录入；来源MANUAL固定，不种设备演示数据，GPS/采样缺失保持空。不执行006导入解析，不调用实际平台；003仍暂缓。H2/原密码配置/蓝白亮暗保持。

**Batch004实施修订：** 用户确认设备/来源基础设施设计后实现0.4.0；H2schema2增量三表及本地账号保护，SQL初始化为唯一入口，不使用Flyway/Redis/MySQL。保留原数据及Batch003原设计，003实施暂缓；本批次不做真实平台OAuth/同步/导入，不预置演示成功状态。详见BATCH_004_DESIGN与TECH_DECISIONS。

**Batch002正式修订：** 用户已验收Batch001并授权基础框架开发；H2正式文件路径为项目根data/h2/ai_running_studio.mv.db；当前不启用Redis、不依赖MySQL。基础API使用/api/health、/api/system/info、/api/dashboard/overview。只建必要用户及系统设置表，真实Dashboard无运动数据时为空。以下早期修订记录保留为历史。

**2026-12-11 技术选型修订：** 根据用户明确要求，数据库由 MySQL 8 改为 H2 Database 2.x 文件持久化模式；取消安装或配置 MySQL 8 的要求。现有 MySQL 5.7 服务保持原状，不接入、不停止、不升级。本次只调整规范和设计，未开始 Batch 002，未改写已完成的 Batch 001 页面。文件名保留 V1.0 以兼容现有引用，正文版本以 V1.1 为准。

**项目类型：** 本地部署 / Web 应用 / AI 跑步训练平台  
**开发模式：** AI 辅助开发，分阶段迭代  
**部署模式：** Windows 本地部署，浏览器访问  
**主要语言：** Java / TypeScript / SQL  
**文档状态：** 项目总需求与技术开发规范

---

# 一、项目介绍

## 1.1 项目目标

开发一套现代化的 AI 跑步数据管理平台。

用户可以将自己的运动设备或运动数据平台绑定到本系统，例如：

- COROS 高驰
- Garmin 佳明
- Strava
- 其他开放 API 的运动平台
- FIT / TCX / GPX 文件导入

系统自动获取用户的运动记录、跑步心率、配速、步频、GPS 轨迹、训练负荷、恢复情况等数据。

在此基础上，通过 AI 对用户的跑步能力、训练情况、疲劳程度和运动表现进行综合分析，生成个性化训练计划。

训练计划经过用户确认后，可以同步到支持官方写入接口的运动设备平台，使用户能够直接在运动手表上执行训练。

## 1.2 核心功能

整个系统分为三个核心业务模块：

### 模块 A：运动数据中心

负责设备绑定、运动数据同步、数据存储、运动记录查询和可视化展示。

### 模块 B：AI 智能训练中心

负责运动能力分析、训练负荷分析、心率分析、疲劳评估、比赛预测和个性化训练计划生成。

### 模块 C：训练计划管理中心

负责训练计划创建、编辑、日历安排、执行跟踪，以及将训练计划推送到高驰、佳明等支持的平台。

## 1.3 项目设计原则

1. 本地优先：第一阶段在个人电脑上运行，不依赖云端部署。
2. 数据自主：所有运动记录保存在自己的数据库中。
3. 多设备兼容：不能将系统与某一个手表品牌绑定。
4. AI 可替换：不能将 AI 逻辑写死在某一家模型中。
5. 数据标准化：不同设备的数据统一转换成内部数据模型。
6. 双向同步：既能读取运动记录，也能向支持的平台推送训练计划。
7. 可扩展：未来可以扩展多用户、云端部署、移动端等功能。
8. 安全优先：授权凭证加密保存，禁止在前端暴露密钥。

---

# 二、技术架构

## 2.1 技术选型

### 前端

| 技术 | 选型 | 用途 |
|---|---|---|
| 框架 | Vue 3 | 前端框架 |
| 语言 | TypeScript | 类型安全 |
| 构建工具 | Vite | 项目构建 |
| UI | Ant Design Vue | 基础组件 |
| 图表 | ECharts | 跑步数据可视化 |
| 状态管理 | Pinia | 全局状态 |
| 路由 | Vue Router | 页面路由 |
| HTTP | Axios | 接口请求 |
| 日历 | FullCalendar 或同类组件 | 训练日历 |
| 图标 | Lucide | 图标库 |

前端可以参考现代运动数据分析平台的视觉风格，但不要直接照搬某个现有产品。

### 后端

| 技术 | 选型 | 用途 |
|---|---|---|
| JDK | Java 17+ | 开发环境 |
| 框架 | Spring Boot 3 | 后端服务 |
| ORM | MyBatis-Plus | 数据库操作 |
| 数据库 | H2 Database 2.x | 嵌入式文件持久化，禁止业务使用纯内存模式 |
| 临时数据 | Java 内存对象 / H2 | 当前不启用 Redis，不引入缓存或分布式中间件 |
| HTTP | Hutool / WebClient | 外部 API |
| JSON | Jackson | JSON 处理 |
| 定时任务 | Spring Scheduler | 数据同步 |
| 安全 | Spring Security | 身份认证 |
| AI | Spring AI / 自定义模型适配器 | AI 调用 |
| 文件处理 | FIT SDK | FIT 运动文件解析 |

### 部署

第一阶段采用本地部署：

```text
Windows 电脑
    |
    +-- Frontend
    |      Vue 3 + Vite
    |
    +-- Backend
    |      Spring Boot
    |      Embedded H2 (file / MVStore)
    |
    +-- Local File Storage
           FIT / TCX / GPX
```

访问地址：

```text
http://localhost:5173
```

后续可以将前后端整合，通过 Spring Boot 统一提供 Web 服务。

## 2.2 项目目录

建议采用前后端分离的 Monorepo 结构：

```text
ai-running-studio/
│
├── frontend/
│   ├── src/
│   │   ├── api/
│   │   ├── assets/
│   │   ├── components/
│   │   ├── layouts/
│   │   ├── router/
│   │   ├── stores/
│   │   ├── views/
│   │   │   ├── dashboard/
│   │   │   ├── devices/
│   │   │   ├── activities/
│   │   │   ├── analytics/
│   │   │   ├── ai-coach/
│   │   │   ├── training/
│   │   │   ├── calendar/
│   │   │   └── settings/
│   │   └── types/
│   └── package.json
│
├── backend/
│   ├── src/main/java/
│   │   └── com/running/studio/
│   │       ├── common/
│   │       ├── config/
│   │       ├── security/
│   │       ├── device/
│   │       ├── integration/
│   │       ├── activity/
│   │       ├── analytics/
│   │       ├── ai/
│   │       ├── training/
│   │       ├── calendar/
│   │       ├── notification/
│   │       └── system/
│   │
│   └── src/main/resources/
│       ├── mapper/
│       └── application.yml
│
├── storage/
│   ├── fit/
│   ├── tcx/
│   ├── gpx/
│   ├── exports/
│   ├── data/h2/          # 持久化数据库，不能放到 target / temp
│   └── backups/          # 数据库及原始文件备份
│
├── database/
│   ├── schema.sql
│   └── migration/
│
├── docs/
│   ├── PROJECT_SPEC.md
│   ├── API_DESIGN.md
│   ├── DATABASE_DESIGN.md
│   └── DEVELOPMENT_PROGRESS.md
│
└── README.md
```

如果开发时发现更合理的目录划分，可以调整，但必须保持模块职责清晰。

---

# 三、系统功能规划

整个系统采用左侧导航栏 + 顶部工具栏 + 主内容区域的布局。

一级菜单：

```text
AI Running Studio

├── 总览 Dashboard
│
├── 运动数据
│   ├── 跑步记录
│   ├── 运动详情
│   ├── 跑步日历
│   └── 文件导入
│
├── 设备管理
│   ├── 已绑定设备
│   ├── 绑定新设备
│   ├── 同步管理
│   └── 授权管理
│
├── 数据分析
│   ├── 跑量分析
│   ├── 配速分析
│   ├── 心率分析
│   ├── 训练负荷
│   ├── VO₂max 趋势
│   ├── 跑步能力
│   └── 恢复与健康
│
├── AI 智能教练
│   ├── 综合能力评估
│   ├── 训练诊断
│   ├── 比赛预测
│   ├── 训练计划生成
│   └── AI 对话
│
├── 训练计划
│   ├── 当前计划
│   ├── 计划库
│   ├── 每周训练
│   ├── 训练日历
│   ├── 训练执行情况
│   └── 设备推送
│
└── 系统设置
    ├── 个人资料
    ├── 运动参数
    ├── AI 模型配置
    ├── 数据管理
    └── 系统配置
```

---

# 四、设备绑定与数据同步

这是整个系统最重要的基础功能之一。

## 4.1 设备管理首页

设计一个独立的设备管理页面。

展示已支持的平台：

- COROS 高驰
- Garmin 佳明
- Strava
- 文件导入

每个平台采用独立卡片展示。

卡片内容：

- 平台 Logo
- 平台名称
- 授权状态
- 账号信息
- 最近同步时间
- 数据记录数量
- 授权有效状态
- 立即同步按钮
- 解除绑定按钮

未绑定状态显示：

绑定设备按钮。

已绑定状态显示：

已连接、最后同步时间、同步状态。

## 4.2 统一设备接口

不同品牌必须实现统一接口，禁止将第三方 API 逻辑直接写入业务 Controller。

建议设计：

```java
public interface RunningDataProvider {

    String getProviderCode();

    boolean supportsOAuth();

    boolean supportsActivityRead();

    boolean supportsWorkoutPush();

    boolean supportsWebhook();

    void authorize();

    void refreshToken();

    List<ActivityDTO> getActivities(
        LocalDate startDate,
        LocalDate endDate
    );

    ActivityDetailDTO getActivityDetail(
        String externalActivityId
    );

    void pushWorkout(WorkoutDTO workout);

    void revokeAuthorization();
}
```

具体方法可以根据不同平台能力调整。

必须注意：

不同平台不一定支持所有方法。

应当使用能力声明机制，而不是假设所有设备都有相同功能。

建议增加：

```java
public class ProviderCapabilities {

    private boolean oauth;

    private boolean activityRead;

    private boolean activityDetail;

    private boolean fitDownload;

    private boolean healthDataRead;

    private boolean historicalData;

    private boolean webhook;

    private boolean workoutPush;

    private boolean trainingPlanPush;

    private boolean routePush;
}
```

前端根据能力动态展示操作按钮。

## 4.3 COROS 高驰接入

优先实现 COROS 官方 MCP OAuth 接入。

官方入口：

https://mcp.coros.com/mcp

官方仓库：

https://github.com/coroslab/COROS-MCP

官方文档：

https://support.coros.com/hc/en-us/articles/53181619102996-Build-on-COROS-MCP

功能：

1. 用户点击绑定高驰。
2. 跳转到高驰官方授权页面。
3. 用户登录并授权。
4. 系统完成 OAuth 回调。
5. 保存用户授权关系。
6. 通过 MCP 协议连接官方服务。
7. 获取运动数据。
8. 转换为系统内部统一数据结构。
9. 保存到数据库。
10. 定期执行数据同步。

优先研究官方 MCP 实际提供的工具和参数，不得自行猜测工具名称。

需要支持：

- 跑步运动记录
- 运动详情
- 心率
- 配速
- 步频
- 分段数据
- GPS 轨迹
- FIT 文件
- VO₂max
- 训练负荷
- 恢复状态
- 睡眠和 HRV（根据授权及实际接口能力）
- 创建训练计划
- 创建训练课程
- 修改训练计划
- 安排训练日程

MCP 接入要求：

- 使用官方 OAuth 2.0。
- Access Token 和 Refresh Token 安全保存。
- 不在浏览器存储第三方 Token。
- 每个用户只能访问自己授权的数据。
- 记录 MCP 请求日志。
- 支持授权失效后的重新授权。
- 支持主动同步。
- 支持增量同步。

注意：MCP 没有 Webhook，采用定时轮询。MCP 的具体数据能力以官方当前工具清单为准。

### COROS Partner API

同时预留 COROS Partner API 适配器。

官方文档：

https://github.com/coroslab/coros-open-api

中文 API 参考：

https://github.com/coroslab/coros-open-api/blob/main/api-reference.zh-CN.md

正式 API 需要向高驰申请授权凭证。

主要能力：

- OAuth 2.0
- 用户信息
- 运动记录
- FIT 详情
- 每日数据
- 运动记录 Webhook
- 训练计划推送
- 训练课程推送
- 路线推送

测试环境：

```text
https://opentest.coros.com
```

生产环境：

```text
https://open.coros.com
```

注意：

Partner API 和 MCP 是不同接入方案，不能混用其授权流程和接口参数。

COROS Partner API 查询运动记录有时间范围限制，必须遵循官方文档规定，不得假设可以无限期回溯历史记录。

## 4.4 Garmin 佳明接入

官方入口：

https://developer.garmin.com/gc-developer-program/

Garmin Connect Developer Program：

https://developerportal.garmin.com/developer-programs/connect-developer-api

需要研究以下 API：

1. Activity API
2. Health API
3. Training API
4. Courses API

主要功能：

- 读取运动记录。
- 获取 FIT 文件。
- 获取运动详细数据。
- 获取心率、睡眠、压力等健康数据。
- 推送结构化训练课程。
- 推送训练计划。
- 推送路线。

必须注意 Garmin 的授权等级：

Personal：主要用于个人数据访问和测试。

Business Starter：面向商业应用，包含基础数据接口，官方页面标注推送模式，历史数据不包含，用户数量有限制。

Business Enterprise：可申请更高级的数据访问、历史数据和 Ping/Pull 等能力。

Training API 的正式商业写入能力需要根据 Garmin 的 Enterprise 授权要求确认。

不能使用非官方模拟登录、抓包或未经授权的 Garmin Connect 私有接口替代正式 API。

## 4.5 其他平台

后续可以接入：

- Strava
- TrainingPeaks
- 其他开放运动数据平台

接入前必须确认：

1. 是否支持 OAuth。
2. 是否允许读取运动记录。
3. 是否支持读取详细数据。
4. 是否支持 FIT 文件。
5. 是否支持写入训练计划。
6. 是否有历史数据限制。
7. 是否需要商业审核。

没有官方 API 支持的功能，必须明确显示暂不支持。

## 4.6 手动数据导入

必须实现手动导入，作为自动同步的补充。

支持：

- FIT
- TCX
- GPX

导入后自动解析并保存。

FIT 是重点格式。

需要提取：

- 时间
- 距离
- 速度
- 配速
- 心率
- 步频
- 海拔
- GPS 坐标
- 运动分段
- 圈数
- 运动类型

同一个文件重复导入不能产生重复运动记录。

---

# 五、运动数据中心

## 5.1 跑步记录列表

设计现代化的跑步记录管理界面。

每条记录展示：

| 字段 | 内容 |
|---|---|
| 日期 | 运动日期 |
| 运动类型 | 户外跑、室内跑、越野跑 |
| 距离 | KM |
| 运动时间 | HH:mm:ss |
| 平均配速 | min/km |
| 平均心率 | BPM |
| 最大心率 | BPM |
| 平均步频 | SPM |
| 累计爬升 | M |
| 数据来源 | COROS / Garmin / 导入 |

支持：

- 日期筛选
- 距离筛选
- 运动类型筛选
- 数据来源筛选
- 配速排序
- 心率排序
- 分页
- 搜索

## 5.2 单次运动详情

这是整个系统需要重点设计的页面。

页面布局：

### 顶部运动摘要

展示：

- 跑步日期
- 总距离
- 总时间
- 平均配速
- 平均心率
- 最大心率
- 平均步频
- 卡路里
- 累计爬升

### 跑步路线

使用地图组件展示 GPS 轨迹。

支持：

- 路线放大缩小
- 起点和终点
- 跑步方向
- 轨迹颜色
- 分段标记

如果没有 GPS 数据，则不显示地图。

### 配速曲线

使用 ECharts 展示：

- 全程配速变化
- 配速稳定程度
- 最快配速
- 最慢配速

### 心率曲线

展示：

- 心率变化
- 平均心率
- 最大心率
- 心率区间分布

### 步频曲线

展示：

- 平均步频
- 步频变化
- 步频稳定程度

### 分段数据

按 1KM 展示：

| KM | 时间 | 配速 | 平均心率 | 步频 |
|---|---|---|---|---|

允许用户切换：

1KM / 500M / 手表原始分段。

### AI 运动点评

对当前运动生成分析：

- 本次运动表现
- 配速控制
- 心率表现
- 是否属于有氧训练
- 是否存在过度疲劳迹象
- 是否达到训练目标
- 下一次训练建议

AI 不能仅凭单次运动数据诊断身体疾病。

---

# 六、数据分析中心

这是平台区别于普通运动记录软件的地方。

## 6.1 总览 Dashboard

首页必须有足够好的视觉效果。

采用现代运动科技风格。

建议使用深色导航栏、浅色或深色主题内容区域，支持主题切换。

首页布局：

### 第一行：核心指标卡片

- 本周跑量
- 本月跑量
- 本周跑步次数
- 平均配速
- 平均心率
- VO₂max

### 第二行：趋势图

- 近 30 天跑量
- 近 30 天训练时长
- 近 30 天平均配速
- 近 30 天心率变化

### 第三行：训练情况

- 每周跑量柱状图
- 训练强度分布
- 心率区间分布
- 训练负荷变化

### 第四行：AI 分析

展示：

- 当前跑步能力
- 当前训练状态
- 近期训练问题
- 训练建议
- 下一次训练安排

### 第五行：最近运动记录

展示最近 5～10 次跑步记录。

## 6.2 跑量分析

提供：

- 日跑量
- 周跑量
- 月跑量
- 年跑量
- 周跑量变化率
- 长距离占比
- 跑步频率
- 连续训练天数

图表支持：

7 天 / 30 天 / 90 天 / 180 天 / 1 年。

## 6.3 配速分析

分析：

- 平均配速
- 最快配速
- 5KM 成绩
- 10KM 成绩
- 半马成绩
- 全马成绩
- 不同训练类型的配速趋势

不能直接将训练配速等同于比赛能力。

## 6.4 心率分析

分析：

- 平均心率
- 最大心率
- 静息心率
- 心率区间分布
- 配速与心率关系
- 心率漂移
- 相同配速下的心率变化

支持不同心率区间配置。

默认提供五区模型，但必须允许用户修改最大心率、静息心率和区间边界。

不能默认所有用户都适用同一套心率区间。

## 6.5 训练负荷

提供：

- 近期训练负荷
- 长期训练负荷
- 周训练量
- 强度训练次数
- 长距离训练次数
- 训练频率
- 恢复情况

可参考 Acute Load、Chronic Load、训练单调度等模型。

注意：不同设备的训练负荷算法不完全相同，不能直接把不同平台的数值当作同一指标。

系统应当保留原始设备指标，同时计算统一口径的内部指标。

## 6.6 VO₂max

展示：

- 当前 VO₂max
- 历史变化
- 最近 30 天变化
- 最近 90 天变化
- 与跑步成绩的关系

数据来源优先使用设备官方数据。

没有设备数据时，可以使用模型估算，但必须明确标注为估算值，不能冒充设备实测值。

## 6.7 恢复与健康

展示：

- 睡眠时长
- 静息心率
- HRV
- 压力水平
- 身体电量
- 恢复状态

只有数据源提供相关数据且用户授权后才展示。

缺少数据时应显示未同步，不得用 AI 编造。

---

# 七、AI 智能教练

这是系统最重要的核心业务。

AI 不应只是把跑步记录交给大模型，然后生成一段文字。

必须建立：

数据统计层 + 训练分析层 + AI 决策层。

## 7.1 AI 运动能力评估

用户填写基础资料：

- 性别（可选）
- 年龄
- 身高
- 体重
- 跑龄
- 每周跑步次数
- 当前目标
- 比赛日期
- 目标成绩

结合历史数据分析：

- 有氧能力
- 速度能力
- 耐力能力
- 阈值能力
- 跑步经济性（仅在数据足够时评估）
- 恢复能力
- 训练稳定性

生成综合跑步能力报告。

## 7.2 AI 训练情况分析

分析最近 7 天、30 天、90 天。

包括：

1. 跑量变化。
2. 配速变化。
3. 心率变化。
4. 训练强度分布。
5. 长距离表现。
6. 高强度训练次数。
7. 训练恢复情况。
8. 近期训练是否合理。
9. 当前主要短板。

必须同时考虑长期趋势与近期训练。

不能仅根据最近一次跑步判断用户状态。

## 7.3 AI 训练计划生成

支持目标：

- 5KM
- 10KM
- 半程马拉松
- 全程马拉松
- 提高 VO₂max
- 基础有氧
- 减脂跑步
- 恢复训练

生成计划时必须考虑：

- 当前跑步水平
- 最近训练量
- 最近比赛成绩
- 最大心率
- 阈值配速
- 可训练天数
- 每周可跑距离
- 力量训练安排
- 休息日
- 长距离训练日
- 比赛日期
- 伤病或疼痛反馈

训练计划应包含：

| 字段 | 说明 |
|---|---|
| 训练日期 | 具体日期 |
| 训练类型 | 轻松跑、节奏跑、间歇、长距离等 |
| 目标距离 | KM |
| 目标时间 | 分钟 |
| 目标配速 | 配速区间 |
| 心率范围 | 辅助控制 |
| 训练结构 | 热身、主训练、放松 |
| 训练目的 | 本次训练作用 |
| 力量训练 | 是否需要 |
| 恢复建议 | 训练后安排 |

例如：

周二：间歇训练

- 热身 2KM
- 4 × 1000M
- 每组目标配速 4:35～4:45
- 组间慢跑恢复 2 分钟
- 放松 2KM

上述数字仅为示例，实际计划必须根据用户数据计算，不能作为所有人的固定标准。

## 7.4 训练计划动态调整

用户完成训练后，AI 自动分析：

- 实际配速与目标配速差异
- 实际心率与预期差异
- 完成情况
- 训练体感
- 腿部疲劳
- 恢复情况

用户可以主动反馈：

- 非常轻松
- 正常
- 比较吃力
- 疲劳明显
- 存在疼痛

AI 根据这些数据调整后续课表。

例如：

原计划周六长距离 18KM。

实际情况：

用户完成 16KM，腿部疲劳明显。

AI 需要结合近期训练量和恢复情况判断是否降低后续强度，而不是机械要求补足剩余 2KM。

训练计划必须具备版本管理，调整前保留旧计划。

## 7.5 AI 比赛预测

支持：

- 5KM
- 10KM
- 半马
- 全马

分析依据：

- 最近比赛成绩
- 近期训练质量
- VO₂max
- 阈值能力
- 长距离表现
- 训练负荷

输出：

- 预计完赛时间
- 合理目标成绩
- 保守目标
- 挑战目标
- 比赛配速策略
- 分段时间

预测结果必须包含可信度或数据充分程度，不能将模型估算包装成确定成绩。

## 7.6 AI 对话

提供独立 AI 教练对话页面。

用户可以提问：

- 今天适合跑多少公里？
- 最近为什么心率偏高？
- 我的有氧能力有没有提高？
- 下周是否需要增加长距离？
- 我现在距离半马 90 分钟还有多远？
- 根据最近训练重新安排一周计划。

AI 必须能够调用系统内部的数据查询工具，而不是只根据对话历史回答。

建议定义工具：

```text
get_user_profile
get_recent_activities
get_activity_detail
get_weekly_mileage
get_monthly_mileage
get_heart_rate_trend
get_pace_trend
get_training_load
get_vo2max_history
get_race_results
get_training_plan
create_training_plan
adjust_training_plan
```

AI 只能通过经过权限校验的内部工具读取数据。

不能让模型直接执行任意 SQL。

训练计划写入数据库、修改计划、推送到设备等操作，必须经过业务层校验。

重要修改和外部推送必须经过用户确认。

---

# 八、训练计划管理

## 8.1 计划列表

支持：

- 当前训练计划
- 历史训练计划
- 草稿计划
- 已完成计划
- 已取消计划

每个计划展示：

- 计划名称
- 目标赛事
- 计划周期
- 开始日期
- 结束日期
- 每周目标跑量
- 训练天数
- 目标成绩
- 执行完成率

## 8.2 周训练视图

以一周为单位展示：

周一至周日。

每一天显示：

- 训练类型
- 训练距离
- 训练配速
- 训练强度
- 训练目的
- 完成状态

支持拖拽调整训练日期，但需要重新进行训练计划合理性校验。

## 8.3 训练日历

采用月视图和周视图。

不同训练类型采用不同颜色：

- 轻松跑：绿色
- 节奏跑：橙色
- 间歇跑：红色
- 长距离：蓝色
- 休息：灰色
- 力量训练：紫色

点击训练项目可以查看详情。

## 8.4 训练执行情况

每次训练完成后自动关联对应运动记录。

展示：

- 计划距离
- 实际距离
- 计划配速
- 实际配速
- 计划心率
- 实际心率
- 训练完成率

如果用户没有完成训练，也允许记录原因。

---

# 九、训练计划推送

这是第三个核心功能。

目标是让用户在系统中创建课表，再同步到手表平台。

## 9.1 设备能力识别

不同平台具有不同的写入能力。

系统必须先查询平台能力：

```text
COROS
  ├── 创建训练课程
  ├── 创建训练计划
  └── 安排训练日程

Garmin
  ├── Training API
  ├── Workouts
  └── Training Plans

其他平台
  └── 根据官方 API 能力决定
```

不能假设所有平台都支持相同的训练结构。

## 9.2 训练结构标准化

建立统一训练数据结构：

```json
{
  "name": "间歇训练",
  "sportType": "RUNNING",
  "steps": [
    {
      "type": "WARMUP",
      "durationType": "DISTANCE",
      "distance": 2000
    },
    {
      "type": "REPEAT",
      "repeatCount": 4,
      "steps": [
        {
          "type": "RUN",
          "durationType": "DISTANCE",
          "distance": 1000,
          "targetType": "PACE",
          "targetMin": 275,
          "targetMax": 285
        },
        {
          "type": "RECOVERY",
          "durationType": "TIME",
          "duration": 120
        }
      ]
    },
    {
      "type": "COOLDOWN",
      "durationType": "DISTANCE",
      "distance": 2000
    }
  ]
}
```

这只是内部示例结构。

每个平台必须有独立的转换器，将内部标准格式转换成对应官方 API 所需的数据结构。

## 9.3 推送流程

```text
AI 生成训练计划
      |
      v
用户查看和确认
      |
      v
系统校验训练结构
      |
      v
选择目标设备平台
      |
      v
转换为平台训练格式
      |
      v
调用官方 API
      |
      v
接收推送结果
      |
      v
保存推送记录
```

## 9.4 推送管理

每次推送记录：

- 用户
- 训练计划 ID
- 目标平台
- 目标设备账号
- 推送时间
- 平台返回 ID
- 推送状态
- 失败原因

支持：

- 单次训练推送
- 整周训练推送
- 整个计划推送
- 失败重试
- 取消或撤回（平台支持时）

严禁在没有收到成功响应时显示推送成功。

---

# 十、数据库设计

数据库必须采用统一运动数据模型。

数据库引擎采用 H2 2.x 文件模式，由单个 Spring Boot 进程通过 JDBC/HikariCP 管理；保持 Entity、Mapper、Service 分层。默认文件为 `F:/project/paochong/data/h2/ai_running_studio.mv.db`，配置中 JDBC 文件基名不包含 `.mv.db` 扩展名。允许通过项目配置改为其他明确的数据目录，必须解析绝对路径并验证可写，禁止使用临时、构建或源码目录，禁止静默降级到内存数据库。

Spring Boot 启动时自动连接 H2，由唯一幂等 SQL 初始化入口执行增量结构；只允许首次在指定目录创建数据库，后续启动不得覆盖已有数据。迁移失败时启动失败，不自动清库重建。schema.sql/data.sql为当前幂等初始化脚本，禁止叠加另一套初始化机制。H2 Console 默认关闭，不启动 H2 TCP Server，不启用 AUTO_SERVER 多进程模式。

主键优先使用 MyBatis-Plus ASSIGN_ID，数据库 BIGINT；通用 SQL 使用标准类型、参数绑定、显式列名和用户权限条件。避免 MySQL 专有引号、ENGINE、CHARSET、UNSIGNED、ON DUPLICATE KEY、DATE_FORMAT 等。必要的数据库差异隔离在迁移和 Mapper 方言适配层，不散落在 Service。H2 使用原生模式，不用 MODE=MySQL 掩盖不兼容。

H2 版本优先遵循 Spring Boot BOM，MyBatis-Plus 使用 spring-boot3-starter；精确版本、分页依赖和 Flyway 支持范围在 Batch 002 完成依赖树及真实文件库测试后锁定。设计、备份恢复及兼容性证据详见 docs/H2_DATABASE_ARCHITECTURE.md。

建议初始设计以下表。

## 10.1 用户和设备

### sys_user

用户信息。

主要字段：

```text
id
username
password
nickname
age
height
weight
gender
create_time
update_time
```

### user_device_binding

设备授权关系。

```text
id
user_id
provider_code
provider_user_id
account_name
access_token_encrypted
refresh_token_encrypted
token_expires_at
authorization_status
last_sync_time
create_time
update_time
```

注意：

Token 必须加密存储，不能明文保存。

### provider_sync_log

同步日志。

```text
id
user_id
provider_code
sync_type
start_time
end_time
sync_status
total_count
success_count
failure_count
error_message
```

## 10.2 运动数据

### running_activity

运动记录主表。

```text
id
user_id
provider_code
external_activity_id
sport_type
activity_name
start_time
end_time
distance
duration
moving_duration
average_pace
best_pace
average_heart_rate
max_heart_rate
average_cadence
max_cadence
total_ascent
total_descent
calories
average_power
vo2max
original_file_path
raw_data
create_time
update_time
```

要求：

`user_id + provider_code + external_activity_id` 建立唯一约束，防止重复导入。

不同来源的空字段允许为空，不允许伪造数据。

### running_activity_lap

运动分段数据。

```text
id
activity_id
lap_number
distance
duration
average_pace
average_heart_rate
max_heart_rate
average_cadence
total_ascent
```

### running_activity_sample

运动轨迹及采样数据。

```text
id
activity_id
sample_time
latitude
longitude
distance
speed
heart_rate
cadence
altitude
```

采样数据量较大，必须考虑批量插入和索引设计。

### daily_health_data

每日健康数据。

```text
id
user_id
provider_code
record_date
resting_heart_rate
hrv
sleep_duration
stress
steps
calories
body_battery
raw_data
```

数据源没有的字段保持 NULL。

## 10.3 训练计划

### training_plan

```text
id
user_id
plan_name
target_type
target_time
start_date
end_date
weekly_target_distance
training_days
plan_status
version
ai_generated
create_time
update_time
```

### training_workout

```text
id
plan_id
user_id
workout_date
workout_type
target_distance
target_duration
target_pace_min
target_pace_max
target_heart_rate_min
target_heart_rate_max
workout_description
workout_structure
execution_status
```

### training_execution

```text
id
user_id
workout_id
activity_id
planned_distance
actual_distance
planned_duration
actual_duration
completion_rate
user_feedback
ai_comment
create_time
```

### device_workout_push

```text
id
user_id
provider_code
training_workout_id
external_workout_id
push_status
push_time
response_data
error_message
```

## 10.4 AI 分析

### ai_analysis_record

```text
id
user_id
analysis_type
analysis_period_start
analysis_period_end
data_snapshot
analysis_result
model_name
prompt_version
create_time
```

保存分析时使用的数据快照，方便后续比较 AI 分析结果。

### ai_conversation

保存 AI 对话。

### ai_conversation_message

保存对话消息。

### ai_model_config

保存模型连接配置。

密钥必须加密。

---

# 十一、AI 训练分析规则

AI 分析不能完全依赖大模型自由发挥。

必须建立基础运动计算服务。

## 11.1 配速计算

统一内部配速单位：

秒 / 公里。

例如：

```text
5:30 /km = 330 秒 /km
```

前端显示时转换为：

```text
5'30"/km
```

## 11.2 训练分类

初步支持：

- Recovery：恢复跑
- Easy：轻松跑
- Aerobic：有氧跑
- Long Run：长距离
- Tempo：节奏跑
- Threshold：阈值跑
- Interval：间歇跑
- Repetition：重复跑
- Race：比赛

分类应结合实际配速、心率、训练结构和用户个人能力。

不能仅凭配速固定分类。

## 11.3 训练负荷计算

可以实现统一内部训练负荷模型。

例如：

- 距离
- 时间
- 心率强度
- 配速强度
- 训练类型
- 用户体感

结合上述信息计算训练负荷。

设备提供的原始训练负荷单独保存，不覆盖。

## 11.4 训练安全

AI 需要遵循：

1. 不能突然大幅提高训练量。
2. 不能连续安排过多高强度训练。
3. 必须安排恢复日。
4. 必须考虑近期长距离训练。
5. 用户反馈疼痛时，优先降低负荷并提示必要的专业评估。
6. 不能仅凭心率判断疾病。
7. 不能将估算数据当作真实设备数据。
8. 数据不足时必须明确说明。
9. 用户修改计划后必须重新校验。
10. 每次生成计划都要说明训练依据。

---

# 十二、系统接口设计

后端采用 REST API。

建议统一前缀：

```text
/api/v1
```

主要接口：

## 12.1 设备管理

```text
GET    /devices
GET    /devices/providers
GET    /devices/bindings
POST   /devices/{provider}/authorize
GET    /devices/{provider}/callback
POST   /devices/{provider}/sync
DELETE /devices/{bindingId}
GET    /devices/{bindingId}/sync-logs
```

## 12.2 运动数据

```text
GET    /activities
GET    /activities/{id}
GET    /activities/{id}/laps
GET    /activities/{id}/samples
POST   /activities/import
DELETE /activities/{id}
```

## 12.3 数据分析

```text
GET /analytics/overview
GET /analytics/mileage
GET /analytics/pace
GET /analytics/heart-rate
GET /analytics/cadence
GET /analytics/training-load
GET /analytics/vo2max
GET /analytics/recovery
```

## 12.4 AI

```text
POST /ai/analyze
POST /ai/analyze/activity
POST /ai/analyze/training
POST /ai/predict/race
POST /ai/training-plan/generate
POST /ai/training-plan/adjust
POST /ai/chat
```

## 12.5 训练计划

```text
GET    /training/plans
POST   /training/plans
GET    /training/plans/{id}
PUT    /training/plans/{id}
DELETE /training/plans/{id}

GET    /training/workouts
POST   /training/workouts
PUT    /training/workouts/{id}

GET    /training/calendar
POST   /training/push
GET    /training/push-logs
```

## 12.6 Webhook

```text
POST /webhook/coros/workout
POST /webhook/coros/daily
POST /webhook/garmin/activity
POST /webhook/garmin/health
```

Webhook 只有在平台实际提供对应能力并完成正式配置后才能启用。

必须校验签名或官方提供的身份认证机制，做好重复消息处理和幂等。

以上是本系统内部 API 路由建议，不代表第三方平台的实际 URL。

---

# 十三、数据同步机制

数据同步分为：

1. 首次同步。
2. 增量同步。
3. 定时同步。
4. 手动同步。
5. Webhook 同步。
6. 失败补偿。

首次绑定：

优先获取平台允许访问的历史运动数据。

增量同步：

以最后同步时间为依据，并保留一定重叠时间窗口，防止漏掉延迟上传的数据。

同步过程中：

- 不允许重复插入。
- 不允许覆盖已有完整数据为不完整数据。
- 不允许因单条记录失败而中断全部同步。
- 必须保存失败日志。
- 必须支持重新同步。
- 必须考虑平台接口频率限制。
- 必须处理 Token 过期。
- 必须处理第三方授权撤销。

对于没有 Webhook 的平台，使用 Spring Scheduler 定时查询。

同步间隔应该允许配置。

---

# 十四、UI / UX 设计规范

本项目非常重视界面质量。

不能只完成能用的后台管理系统。

需要达到现代化运动数据产品的视觉水平。

## 14.1 整体风格

设计方向：

- 现代运动科技风。
- 专业数据分析平台。
- 简洁。
- 高信息密度。
- 图表优先。
- 卡片化布局。
- 合理留白。
- 清晰的视觉层级。

参考方向：

Garmin Connect、COROS、Strava、现代 SaaS Analytics Dashboard。

但只借鉴布局和设计理念，不复制品牌 UI。

## 14.2 布局

桌面端优先。

建议：

- 左侧固定导航栏。
- 顶部标题与快捷操作。
- 主体内容区域。
- 卡片网格。
- 响应式图表。
- 支持 1440px、1920px 屏幕。

## 14.3 颜色

提供两种主题：

Light：

- 浅灰背景。
- 白色卡片。
- 深色文字。
- 蓝色或橙色强调色。

Dark：

- 深色背景。
- 深色卡片。
- 高对比文字。
- 运动科技风强调色。

不要滥用渐变、发光、阴影。

## 14.4 图表

使用 ECharts。

必须做到：

- Tooltip 清晰。
- 坐标轴单位正确。
- 图例可切换。
- 时间范围可选。
- 数据点可交互。
- 支持空数据。
- 支持加载状态。
- 支持移动端适配。

## 14.5 交互

所有按钮必须有真实功能。

所有表格必须有真实数据。

所有图表必须连接实际接口。

不能为了视觉效果使用大量虚构数据。

开发阶段可以使用 Mock 数据，但必须明确标记，并且支持切换真实数据。

---

# 十五、系统安全与本地部署

## 15.1 Token 安全

- OAuth Token 只能在后端保存。
- 数据库加密保存。
- 日志禁止输出完整 Token。
- 前端不能直接获取 Client Secret。
- 支持授权撤销。
- 支持 Token 刷新。
- 支持重新授权。

## 15.2 本地访问

默认：

```text
http://localhost:5173
```

后端：

```text
http://localhost:8080
```

H2 文件数据库（不需要独立服务或数据库端口）：

```text
F:/project/paochong/data/h2/ai_running_studio.mv.db
```

Redis：当前不启用，不安装、启动或连接现有服务，也不要求密码。

默认仅监听本机地址。

现有 MySQL 5.7 服务仅属于用户原环境，不作为本项目依赖，不修改其配置或数据。H2 数据库连接由后端独占，不向浏览器暴露文件路径访问、数据库账号或任意 SQL 执行能力。

如果第三方 OAuth 不接受 localhost 回调地址，需要研究官方对回调域名和 HTTPS 的要求，开发阶段使用符合要求的安全回调方案，不能擅自假设所有 OAuth 服务都允许本地 HTTP 回调。

## 15.3 数据备份

支持：

- 数据库备份。
- 运动原始文件备份。
- 数据恢复。
- 导出运动记录。
- 删除用户数据。
- 解除设备授权。

H2 文件模式备份恢复要求：

- 每日及重大导入后按配置备份，迁移/引擎升级前强制备份；默认保留最近 7 份日备份、4 份周备份、6 份月备份，清理前确认存在已验证可恢复副本。
- 在线数据库使用 H2 `BACKUP TO` 生成一致性 ZIP，禁止在数据库运行中直接复制 `.mv.db` 作为有效备份。仅在后端完全关闭后允许冷备。
- 原始 FIT/TCX/GPX、导出和引用文件与数据库快照一同形成备份清单，记录文件哈希、数据库/迁移版本、时间及状态；暂停相关写入并等待事务完成后建立一致快照。
- 恢复先校验清单和哈希，在独立恢复目录使用匹配的 H2 版本验证结构、关键记录和引用文件；停止后端并保留现有数据副本后才替换，失败可回滚。
- H2 引擎升级及跨数据库迁移优先采用逻辑导出/受控导入，不能假定不同引擎版本直接读取旧 `.mv.db` 一定兼容。
- 数据库密码、Token 主密钥单独安全保管；备份含个人健康信息和凭证密文，备份访问受限，并支持配置第二存储位置。

## 15.4 AI 配置

允许用户配置：

- API Base URL
- API Key
- Model Name
- Temperature
- 超时时间

兼容 OpenAI API 格式。

模型调用失败时不能影响运动数据同步和基础分析。

---

# 十六、开发阶段规划

必须按阶段开发，不允许一次性生成所有模块。

每个阶段完成后，先测试、修复，再进入下一阶段。

## Phase 1：项目基础框架

目标：搭建完整的前后端项目。

任务：

- 初始化 Vue3 项目。
- 初始化 Spring Boot。
- 配置 H2 文件持久化、固定数据目录和唯一幂等 SQL 增量初始化。
- 暂不启用 Redis，不安装、不启动、不连接、不引入 Starter 或 Redisson。
- 配置 MyBatis-Plus。
- 配置前后端通信。
- 建立数据库基础表。
- 建立系统布局。
- 建立左侧菜单。
- 建立用户基础设置。
- 建立 AI 配置页面。

验收：

前后端能正常运行，页面能够访问，数据库连接成功。

## Phase 2：运动数据管理

任务：

- 跑步记录列表。
- 跑步详情页面。
- FIT 文件上传。
- FIT 文件解析。
- TCX / GPX 导入。
- 数据去重。
- 运动分段。
- GPS 轨迹。
- 数据筛选。

验收：

能够完整导入一份真实 FIT 文件，并正确显示运动数据。

## Phase 3：设备接入

优先顺序：

1. COROS MCP OAuth。
2. COROS 运动记录读取。
3. COROS 训练计划写入。
4. Garmin 官方接入方案调研和授权。
5. Garmin 数据读取。
6. Garmin 训练推送。
7. Strava 等扩展。

验收：

真实用户完成授权，能够读取实际运动记录，能够正确保存和去重。

无法获得官方开发权限的功能，先完成接口适配层和 Mock 测试，不允许伪装成已经接通。

## Phase 4：数据分析 Dashboard

任务：

- 首页统计卡片。
- 周月跑量。
- 配速趋势。
- 心率趋势。
- 步频趋势。
- VO₂max 趋势。
- 训练负荷。
- 恢复情况。
- 运动详情图表。

验收：

所有指标来自真实数据库，统计口径明确，数据正确。

## Phase 5：AI 智能分析

任务：

- AI 模型接入。
- 用户运动资料。
- 运动能力评估。
- 近期训练分析。
- 心率分析。
- 配速分析。
- 训练负荷分析。
- 比赛成绩预测。
- AI 对话。
- AI 训练建议。

验收：

AI 能读取真实历史数据，并且给出可以追溯的数据依据。

## Phase 6：训练计划管理

任务：

- AI 生成训练计划。
- 手动创建训练计划。
- 周训练视图。
- 训练日历。
- 单次训练编辑。
- 训练执行记录。
- 用户体感反馈。
- AI 动态调整。

验收：

能够生成一套完整的训练计划，并且支持实际执行记录关联。

## Phase 7：设备训练推送

任务：

- 统一训练数据模型。
- COROS 训练课程转换。
- COROS 训练计划推送。
- Garmin Training API 适配。
- 推送日志。
- 失败重试。
- 推送状态管理。

验收：

用户能够选择目标平台，将确认后的训练课程推送成功，并在平台端验证。

## Phase 8：整体优化

任务：

- UI 美化。
- 图表交互优化。
- 页面性能优化。
- 大量运动数据查询优化。
- 数据备份。
- 错误日志。
- 部署脚本。
- README。
- 使用说明。

验收：

本地可以稳定运行，支持真实运动数据的完整导入、分析、计划生成和设备推送流程。

---

# 十七、测试要求

必须覆盖以下测试：

### 运动数据

- 正常 FIT 文件。
- 文件损坏。
- 文件重复导入。
- 不同运动类型。
- 缺失心率数据。
- 缺失 GPS 数据。
- 多分段运动。
- 超长距离运动。

### 设备接入

- 正常 OAuth。
- 用户取消授权。
- Token 过期。
- Token 刷新。
- 授权撤销。
- API 超时。
- API 限流。
- 数据重复推送。
- 网络中断。

### AI

- 数据不足。
- 数据完整。
- 近期训练异常。
- 用户反馈疲劳。
- 用户反馈疼痛。
- 计划生成。
- 计划调整。
- 模型不可用。

### 训练推送

- 正常推送。
- 平台不支持的训练类型。
- 训练结构不合法。
- 推送失败。
- 重复推送。
- 用户取消。

---

# 十八、GPT 开发执行规范

本章节非常重要。

后续将把本文件交给 GPT、Codex 或 Claude Code 进行开发。

必须遵循以下要求。

## 18.1 开发原则

1. 必须先阅读整个开发文档。
2. 必须先分析现有项目文件。
3. 不允许未经分析就覆盖已有代码。
4. 不允许随意更换技术栈。
5. 不允许随意删除功能。
6. 不允许仅输出示例代码而不落实到项目文件。
7. 所有代码必须能正常编译运行。
8. 所有数据库变更必须提供 SQL 或迁移脚本。
9. 所有第三方接口必须依据官方文档实现。
10. 所有页面必须尽可能连接真实接口。
11. 不能使用虚构数据冒充真实同步结果。
12. 不确定的接口能力必须先研究，不允许自行编造。
13. 优先保证功能正确，再进行视觉优化。
14. 每个阶段必须完成验收后再进入下一阶段。

## 18.2 官方 API 研究要求

开发任何设备接入功能之前，必须：

1. 阅读官方 API 文档。
2. 确认授权方式。
3. 确认接口地址。
4. 确认请求参数。
5. 确认返回字段。
6. 确认授权范围。
7. 确认调用频率限制。
8. 确认历史数据范围。
9. 确认数据写入能力。
10. 确认是否需要商业审核。

不能根据其他平台的接口格式猜测当前平台的接口。

如果接口需要申请资质，必须明确说明需要申请什么。

## 18.3 代码质量

- Controller 只处理 HTTP 请求。
- Service 负责业务逻辑。
- Mapper 负责数据库操作。
- Provider 负责第三方平台接入。
- DTO 负责接口数据传输。
- Entity 负责数据库实体。
- VO 负责前端展示。
- 不允许将所有逻辑写入一个类。
- 不允许在 Controller 中直接调用第三方 API。
- 不允许将 AI Prompt 散落在各个业务类中。
- 统一异常处理。
- 统一返回结构。
- 重要操作记录日志。
- 外部接口调用必须有超时和异常处理。
- 运动数据同步必须具备幂等性。

## 18.4 进度管理

在 docs/DEVELOPMENT_PROGRESS.md 中维护：

```text
当前阶段：
已完成：
开发中：
待完成：
已知问题：
需要用户提供的资料：
下一步任务：
```

每完成一个阶段：

1. 更新开发进度。
2. 检查代码。
3. 执行编译。
4. 执行测试。
5. 修复问题。
6. 记录未完成事项。

不要为了追求开发速度而跳过验收。

## 18.5 视觉验收

每完成一个主要页面：

- 检查整体布局。
- 检查间距。
- 检查颜色。
- 检查字体。
- 检查图表。
- 检查响应式。
- 检查空状态。
- 检查加载状态。
- 检查错误状态。

不能只使用默认后台模板完成全部页面。

最终目标是一个具有专业运动科技产品质感的完整 Web 应用。

---

# 十九、第一阶段实际开发任务

拿到本文件后，不要立即开发全部功能。

首先完成项目初始化和基础框架。

具体顺序：

**任务 1：项目分析**

检查当前工作目录，判断是否已有项目。

如果是空目录，创建项目。

如果已经有项目，先分析现有代码和技术栈，不要覆盖。

**任务 2：搭建前后端**

完成：

- Vue3 + TypeScript + Vite。
- Spring Boot 3 + Java 17。
- H2 Database 2.x 文件持久化（不使用纯内存模式，不要求安装 MySQL）。
- 暂不使用 Redis；普通业务直接访问 H2。
- MyBatis-Plus。
- 前后端联调。

**任务 3：设计基础 UI**

先实现：

- 整体布局。
- 左侧导航。
- 顶部导航。
- Dashboard 首页。
- 设备管理页面。
- 跑步记录页面。
- AI 教练页面。
- 训练计划页面。

先完成页面框架与视觉设计，不要急于接入所有 API。

**任务 4：数据库设计**

建立基础数据库表。

完成实体类、Mapper、Service。

**任务 5：提供阶段性成果**

输出：

- 项目目录结构。
- 技术选型说明。
- 数据库 SQL。
- 本地启动说明。
- 已完成页面。
- 未完成事项。
- 下一阶段计划。

等待第一阶段验收后，再进入运动数据导入和设备授权开发。

---

# 二十、最终验收目标

项目最终必须完成以下完整流程：

```text
用户打开本地 Web 系统
        |
        v
进入设备管理
        |
        v
绑定 COROS / Garmin
        |
        v
完成官方 OAuth 授权
        |
        v
读取历史运动记录
        |
        v
运动数据保存到本地数据库
        |
        v
展示跑步记录及详细图表
        |
        v
AI 分析用户跑步能力
        |
        v
分析心率、配速、跑量、训练负荷
        |
        v
生成个性化训练计划
        |
        v
用户确认计划
        |
        v
推送到支持的设备平台
        |
        v
用户使用手表完成训练
        |
        v
运动数据再次同步
        |
        v
AI 根据实际训练结果调整后续计划
```

**最终目标：形成一个真正的数据闭环，而不是一个只会展示跑步记录的后台系统。**

项目需要支持长期积累用户数据，并随着训练记录增加，不断提高训练分析的准确性。

---

# 附录：官方开发资源

## COROS 高驰

- MCP 服务：https://mcp.coros.com/mcp
- MCP 官方仓库：https://github.com/coroslab/COROS-MCP
- MCP 开发文档：https://support.coros.com/hc/en-us/articles/53181619102996-Build-on-COROS-MCP
- Partner API：https://github.com/coroslab/coros-open-api
- API 申请：https://support.coros.com/hc/en-us/articles/17085887816340-Submit-an-API-Application

## Garmin 佳明

- Developer Program：https://developer.garmin.com/gc-developer-program/
- Business API：https://developerportal.garmin.com/developer-programs/connect-developer-api
- Activity API：https://developer.garmin.com/gc-developer-program/enterprise/activity-api/
- Health API：https://developer.garmin.com/gc-developer-program/enterprise/health-api/
- Training API：https://developer.garmin.com/gc-developer-program/enterprise/training-api/

## 数据解析

- FIT SDK：https://developer.garmin.com/fit/
- Strava API：https://developers.strava.com/

---

**文档版本：V1.4**

本文件作为 AI Running Studio 的项目总需求文档。后续新增功能应当在不破坏现有架构的前提下进行扩展，并同步更新项目开发文档。
