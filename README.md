# AI Running Studio

最新（mysql_update 分支）：数据库已从 H2 全面迁移到 MySQL 8（utf8mb4），不保留 H2。
建库执行一次 `backend/src/main/resources/sql/mysql_master.sql`，后续增量 SQL 放同目录
`V002__*.sql` 起、后端启动自动执行未登记的；H2 旧数据全量迁移见
`scripts/migrate-h2-to-mysql/`。本地步骤详见 [MySQL 迁移说明](docs/mysql-migration.md)。

最新：已合入远程 muse/general 的 4 个相关回滚提交，修复佳明后端参数不匹配、前端重复同步请求及教程遗漏，保留之前的数据补齐功能。最终前后端编译通过；IDEA Rebuild Project 后启动后端、刷新前端即可测试。详见 [合并修复记录](docs/MERGE_REPAIR_20261218.md)。

最新：修复佳明详情未加载轨迹/采样、已有记录不能补齐的问题，增加功率/步幅/下降/训练效果与标准 FIT 汇总、原始 JSON/FIT 导出。后端隔离编译及前端类型/Vite 构建通过；在 IDEA 重新编译重启后端后，进入佳明连接再次同步即可补齐旧记录。真实同步结果待用户验收，详见 [佳明数据补齐](docs/GARMIN_SYNC.md)。

最新：单次运动详情主体升级，156px男女跑者横幅、六个详情TAB、真实GPS地图及FIT趋势、补充指标与规则总结，旧完整数据/分圈/FIT导出兼容。使用用户提供图片、绿色训练标签与紧凑指标，未改记录列表或导航路由。前端类型/Vite和Java编译通过，按用户要求功能/页面交本人验收；IDEA重新编译重启一次可启用采样缓存回填和资料性别字段。详见[运动概览改造说明](docs/ACTIVITY_OVERVIEW_GUIDE.md)。

最新：新增个人信息弹窗（头像/昵称/年龄/体重/签名）、设备资料自动补齐与按账号每日一次的登录完善提醒。顶栏最右侧头像下拉提供个人信息和退出登录，外观设置移至右侧悬浮入口。前端构建及10项定向隔离测试通过；新接口/schema8/后台任务需IDEA重新编译重启一次，原账号、授权与运动记录保留。详见[个人信息说明](docs/PERSONAL_PROFILE.md)。

最新：高驰运动记录、官方详情、训练标签和 FIT 轨迹已接入后台同步；列表与详情刷新只读取本地结果。新版 IDEA 后端启动会先备份，再关联同一用户的老记录、官方来源和已有详情/轨迹缓存；缺失数据由后台续取。前端类型/Vite 构建和 9 项定向隔离测试通过。当前运行的旧后端尚未重启，正式老数据关联结果待迁移日志确认。详见 [后台同步与老数据关联](docs/COROS_BACKGROUND_SUPPLEMENTS.md)。以下旧阶段说明保留为历史。

最新：管理端新增 [系统配置](http://localhost:5173/admin/settings)，统一维护高德地图启用、Web Key、安全密钥与连接检查。列表小地图已改为官方在线高德 JS API，通过后端安全代理读取后台配置；默认凭证在 ignored 本地文件加密待首次启动导入，后续配置不覆盖。最终编译/构建与隔离配置检查通过，真实高德 JS API 样式接口返回 OK；未启动浏览器或重启正式后端。请 IDEA 重启后端后查看默认配置，今后后台保存直接生效，换 Key 刷新用户页面。详见 [系统配置指南](docs/SYSTEM_SETTINGS_GUIDE.md)。

最新：运动记录列表已接入 Leaflet + OpenStreetMap 免费免 Key 轨迹小地图，高驰官方 FIT 下载/GPS 解析和用户隔离文件缓存已开发。无 GPS/下载失败/受限显示真实状态；不恢复页头/统计卡、不改 Dashboard 或数据库结构。旧步频乐跑项目中的 Key 是 Android SDK Key，未用于网页。最终 Java 编译及前端类型/构建通过；按用户要求未启动浏览器或真实账号下载。请在 IDEA 重启后端后刷新 /activities 实测。免费底图政策、可选配置及下载额度见 [轨迹地图说明](docs/ACTIVITY_ROUTE_MAP.md)。

最新同步修复：系统自行处理高驰数据，不需要用户映射/手动导入。已查清46空日与4个1秒精度差误报，修复后确认45运动记录/0待重试。IDEA重启后在http://localhost:5173/devices查看自动同步，http://localhost:5173/activities看记录；原授权数据保留。

最新008-D已开发自动近90日同步/15分钟增量补停机/每日历史校对、持久进度/暂停/日期选择、完整MCP详情/分圈/FIT链接/原始数据导出。后端当前未运行，请IDEA重启main触发schema5和自动任务；原绑定/数据保留。设备管理http://localhost:5173/devices，记录http://localhost:5173/activities，分析默认90天http://localhost:5173/analytics。仅编译/类型/SQL检查，实际功能用户验收，未宣称90天已完成。逐秒采样/FIT解析仍未实现。

最新功能：[跑步数据分析](http://localhost:5173/analytics)，支持近7/30天、本月/今年/全部与来源筛选，真实跑量/配速/平均心率ECharts趋势及近期记录。后端已按要求关闭，用IDEA启动RunningStudioApplication后查看；前端保留5173。功能和视觉测试交用户，后续开发仅必要编译/类型检查。003仍暂缓，完整采样/VO2max/负荷后续。

用户已确认高驰只使用官方MCP，且本人授权/读取已通过。Batch008-C新增快照预览/导入、真实COROS记录与去重，正式4条合计31.96km/3:06:11已入H2，重复/重启验证通过。设备页点击“预览入库→导入运动记录”，在http://localhost:5173/activities查看；未知格式/类型保留提示，自动增量/详情/FIT未实施。用户允许测试按需启停后端，结束关闭，通常仍IDEA自行启动。详见[高驰连接指南](docs/COROS_CONNECT_GUIDE.md)。

后端现由用户在IDEA自行启动/重启；打开backend/pom.xml、Reload Maven、使用Java17运行RunningStudioApplication，dev自动只读原本地凭证，无需填写数据库密码。详情见[IDEA启动指南](docs/IDEA_BACKEND_START.md)。测试后不保留后台后端，8080留给IDEA；前端5173保持运行，单独启动命令`node scripts/services.mjs start frontend`。

当前版本0.8.0/schema4：Batch008提前完成高驰官方授权与原始读取的本地实现、回归及部署，真实联网/本人授权待验收。设备页：http://localhost:5173/devices。沿用原本地密码，COROS行点击“绑定 / 高驰数据”，在高驰官方页面授权后返回验证。操作与限制见[高驰连接验收指南](docs/COROS_CONNECT_GUIDE.md)。

后端：http://localhost:8080；健康：http://localhost:8080/api/health。38项Maven测试、前端构建、实际Axios/HTTP通过；官方连接当前503，公开网络探测EACCES，不能宣称真实绑定成功。原始读取存H2快照，字段未核实不转写规范运动记录。主密钥/数据库密码单独安全保管，不入Git；现有账号/配置数据保留，无MySQL/Redis。总规范正文V1.5；003仍实施暂缓，未推进其他批次。以下为历史成果及通用运行说明，当前状态以本段和开发进度为准。

智能跑步训练管理平台，Windows本地部署，分批迭代。Batch005已实现0.5.0运动记录管理，等待用户验收；设备/登录修复保留，003实施暂缓，006未开始。

运动记录：http://localhost:5173/activities。登录后手工添加真实记录，查看筛选摘要/详情/编辑/删除；来源固定“用户手工录入”，字段缺失不虚构。H2schema3保留原账号/设备数据，备份恢复支持1/2/3。

Batch005 Maven29、Vuebuild、AntD提交7、真实Axios11、正式HTTP16通过，旧schema2备份恢复通过；Chrome/Edge自动目标崩溃，视觉需用户验收。以下为设备及基础运行说明，数据结构以schema3为准。

新增设备页 http://localhost:5173/devices，首次需设置本地访问密码（至少8字符），以后用它登录；不是COROS/Garmin密码。支持四来源配置增删改查、筛选/详情、检查条件与日志。实际平台授权/同步和FIT导入尚未实现，不引入MySQL/Redis，不显示虚假的授权或连接成功。

总规范正文V1.2：[开发总规范](AI_Running_Studio_开发总规范_V1.0.md)。Batch001已验收的辅助页和脚本保留；新后台使用Vue3/TypeScript/Vite/AntDesignVue/Pinia/Router/Axios，沿用蓝白SaaS与亮暗主题。

## 实际访问地址

- 前端：http://localhost:5173
- 运动记录：http://localhost:5173/activities
- 设备与来源：http://localhost:5173/devices
- 本地登录：http://localhost:5173/login
- 后端系统信息：http://localhost:8080/api/system/info
- 健康检查：http://localhost:8080/api/health
- 原环境验收页：http://localhost:5180

三个基础API仍公开只读，Dashboard指标未知为NULL、活动为空；设备配置和日志要求本地登录，写操作有CSRF、用户隔离、版本保护。COROS/Garmin未接入/未授权，FIT/本地无需授权但导入未开放；没有运动/AI/计划数据。

## 启动、停止、构建

```text
node scripts/services.mjs start
node scripts/services.mjs status
node scripts/services.mjs stop
node scripts/maven.mjs package
```

前端构建在frontend目录执行npm run build。工具不修改系统PATH或PowerShell执行策略；服务启动前检查端口和身份，重复启动复用。后端正常关闭Spring及Hikari，前端停止先核对PID。完整说明：[运行与恢复](docs/RUNNING_GUIDE.md)。

## 数据库与备份

H2正式文件data/h2/ai_running_studio.mv.db；schema2保留用户/系统设置，新增设备配置/授权元数据/同步日志三表和本地密码哈希；SpringSQL幂等增量，不删除原数据。数据库密码由环境或ignored .runtime/backend-secret.json注入；本地登录密码由用户自己设置。数据库/凭证文件不入Git。

不安装或连接Redis/MySQL，不修改原服务。H2控制台全环境关闭。文件写入、完整重启读回及一致ZIP/隔离恢复验证通过；备份data/backups，隔离恢复data/restore。当前备份只追加，原地恢复采用停机保留旧副本流程，不提供危险的公开恢复接口。

## 测试与已知限制

Batch004 Mavenpackage含21测试通过，Vue类型/Vite构建通过，真实Axios+隔离H2 HTTP会话/CRUD/日志9项、Pinia/HTML/公共API/14组设计色10项通过；H2配置/日志重启、新旧schema备份恢复通过。未重装依赖或引入额外平台库。

Chrome/软件渲染目标崩溃，Edge启动超时，无截图；源码主题检查不替代真实浏览器视觉/刷新/控制台验收。请用户访问新设备页完成验收。测试证据见[测试报告](docs/TEST_REPORT.md)。

原.git只读导致无法写index.lock，真实阶段提交保存在可写.runtime/git-snapshot，Gitbundle和提交清单位于git-snapshots；没有覆盖原仓库。当前Maven/npm使用只读本机缓存解决外网限制，运行不需要安装缓存源。

## 项目目录与恢复

frontend、backend为业务工程；database为幂等SQL及后续迁移设计；data为本地库/备份/恢复/隔离测试；storage为未来运动文件；docs与logs保存进度、决策和各批次证据；scripts为构建/服务/维护/验收工具。

继续开发先读取规范、进度、日志、任务及最新004记录。Batch003仍暂缓，未经用户确认不开始005，不重新初始化或删除现有数据库。
