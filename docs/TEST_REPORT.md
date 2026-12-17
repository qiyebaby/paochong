# 测试报告

## 紧凑布局与详情标签（2026-12-15 15:24:37 +08:00）

- 前端npm.cmd --prefix frontend run build：vue-tsc/Vite通过，末轮列宽调整再构建结果随后追加；证据logs/development/跑虫_紧凑布局_frontend_20261215.log。没有通过提高阈值规避告警。
- 静态：工作台始终overview('ALL')、无页头/范围/按钮；快捷入口与趋势同卡；size=10/ResizeObserver高度/动态行高/分页外置、排序背景及列对齐；详情摘要slot在详细指标之前，手工同样Tab，全部数据原样保留，定高面板内部滚动。
- 差异：首次diff发现详情生成块空行尾空格，已清理。代码工具连接中断后Test-Path与源码确认脚本完成，没有重复初始化。
- 后端：没有修改/重编/启停，当前健康UP（最近PID22256），原业务及H2不变。前端HTTP结果与Git随后追加。
- 视觉/功能待用户：常用窗口默认10条是否完整/分页可见、日期背景/类型对齐、宽屏边距、全部数据更新、快捷位置、第一摘要Tab及内部滚动、亮暗/自定义外观。未自动浏览器或登录验收，不把类型/构建当视觉通过。小高度与大页数允许表格/Tab内部滚动，不承诺所有屏幕完全不滚动。

## Vben视觉与主题优化（2026-12-15 14:51:20 +08:00）

- npm.cmd --prefix frontend run build：vue-tsc/Vite通过，最大主块470.48KB，无大块警告；证据logs/development/跑虫_Vben_frontend_20261215.log。
- 静态：单行查询/重置、无更多条件；来源标识与名称；Vben组件欢迎/指标/快捷入口只用真实API值；外观Hex验证/模式分存/恢复默认/主题tokens与图表同步。不填天气数值。
- 参考证据：公开GitHub/厂商fetch及SVG请求失败；读取本机Vben5.5.7公共WorkbenchHeader/AnalysisOverview/QuickNav/主题源码与MIT，工作台组件适配，完整Monorepo未迁移。Garmin为Iconify Simple Icons本地SVG，COROS字标不是获取成功的官方Logo。
- 后端：源码/依赖/数据库未改，本次不重编/不跑后端测试；只健康检查当前用户后端UP，PID32564，未重启。前端HTTP和最后Git结果随后追加。
- 普通功能/视觉：按用户要求本人检查单行搜索、来源图标、亮暗、主色/背景/卡片/圆角/淡彩开关及刷新持久化。未执行自动浏览器/登录/接口业务测试，不宣称已验收。

## 多标签与运动记录/详情优化（2026-12-15 13:01:24 +08:00）

- 工程：npm.cmd --prefix frontend run build，vue-tsc/Vite通过；node scripts/maven.mjs package --skip-tests，主/测试源码编译及打包通过，测试执行跳过。日志logs/development/跑虫_多标签_frontend_20261215.log、跑虫_多标签_backend_20261215.log。
- 问题修复：AntD sorter数组/数字key导致初轮类型失败，已用unknown安全解析及白名单修复；新增全局中文和菜单使初轮主块565KB告警，Vue核心分包，不提高阈值。最后版本验证记录随后追加。
- 实际数据诊断：后端关闭时H2只读query两份本人已存高驰详情，未取Token/未更新数据库。私有诊断.runtime/activity-detail-diagnosis.json不Git。确认运动负荷/功率/步幅/升降/移动配速已有原文，VO2 Max仅训练重点。
- 纯解析规则：node .runtime/check-activity-summary.mjs，通过两份真实缓存时长/距离/训练负荷/功率/步幅/升降/移动配速校验；结构化明确单位换算、分圈不混入整场、未知距离尺度保持空、训练重点不冒充VO2max。此项不连接数据库/网络，是定向解析检查，不当作浏览器验收。
- 静态：路径隔离Tab缓存，活动详情id props与请求序号，关闭include清理，停用轮询停止；查询草稿分离与中文locale/dayjs/分页；实体归一仅成功缓存/当前用户/未删除COROS，版本条件写入，原始内容保留，启动错误记日志不阻断应用。无DDL/新依赖，真实库本次未执行归一。
- 用户待验收：多Tab切换/固定/关闭/多活动无串页/列表条件页码保留、日历分页中文、查询排序删除末页、已有详情归一与新字段、亮暗响应式。按用户要求未自动运行功能/视觉/浏览器；服务和HTTP结果随后追加。

## 高驰历史范围扩展（2026-12-15 11:59:10 +08:00）

依据：MCP_API/COROS-MCP-main/docs/zh/tools.md/querySportRecords允许指定更早日期，未写90天保留上限；不将Partner API规则混用。现仅代码实现，不等同真机历史全部可读取。
前端npm.cmd --prefix frontend run build：类型/Vite成功，logs/development/BATCH_008_历史范围_frontend_20261215.log。后端node scripts/maven.mjs package --skip-tests：主/测试源码编译和打包成功，logs/development/BATCH_008_历史范围_backend_20261215.log；最后默认90校对条件调整后再构建结果随后追加。测试执行跳过，不跑自动登录/历史读取/视觉。
静态检查：0=全部/180/365允许，日期合法且不未来；长窗口数量上限/解析问题细分，单日问题仍失败，多日异常重试后降粒度；恢复跳过不能验证宽窗口的单日缓存；没有空日提前停止，也没有清库/删除授权。无DDL，原H2整数/JSON容纳新配置。
功能待用户：IDEA启动新代码→设备高驰同步范围→半年/1年/全部，检查状态/更早记录/暂停恢复/工作台更新。未实测全历史或平台最早可访问日期。

## 跑虫界面优化：必要工程检查（2026-12-15 11:25:10 +08:00）

- 前端：npm.cmd --prefix frontend run build，vue-tsc与Vite成功；日志logs/development/跑虫界面_frontend_20261215.log。
- 后端：node scripts/maven.mjs package --skip-tests，Java17主源码与测试源码编译、打包成功；日志logs/development/跑虫界面_backend_20261215.log。第一次因旧集成用例引入未安装的security-test失败，改为既有MockHttpSession/SecurityContext，未增加依赖，第二次通过。未运行测试，不称单元测试通过。
- 静态检查：业务布局仅认证后渲染，dashboard路由认证；工作台/系统信息API认证并返回401；统计复用当前用户H2跑步数据，未删除过滤/北京时间/有效样本加权；更新旧ApiIntegrationTest的认证和空统计契约。
- 数据库：无DDL、无真实数据写入、无密码/授权改动，H2原配置保持。
- 功能/视觉：按用户最新要求交本人测试；本次未执行自动浏览器/登录/真实API数据联调，不将源检查或构建当成验收。用户需IDEA启动后端；前端访问状态另外记录于独立日志。

## 2026-12-15 真实同步故障修复

用户实际同步输出：90/90日期、14新增27已有、50异常。正常只读H2核实90份最新日快照：46个明确无记录日因日期后缀误判，4条运动的记录时长比秒级窗口大1秒被拒；源总45/旧接受41。
修复后Maven package --skip-tests和前端vue-tsc/Vite成功。普通UI不显示内部映射/预览导入。真实数据维护核实45条、0待重试、SUCCEEDED；新版本后台在用户重启期间已补回4，维护恢复实际新增0（当前已有45），不能说维护脚本新增4。备份1797301092870-e77d4cb1-18e2-4e47-b019-c9636db43eb4，私有诊断/结果.runtime不提交。
最初H2锁导致维护失败、CIM无权读进程，未强制结束。改用项目自身PID/数据目录保护的停止信号后端口释放，维护完成并关闭。早期失败不记成功；日志更正已追加。仅本次故障诊断/数据核实，不执行整套功能/浏览器测试。

## Batch008-D 必要工程检查（功能由用户测试）

后端Maven package --skip-tests成功，源及测试源编译通过，测试执行明确跳过；前端vue-tsc/Vite build成功。证据logs/development/BATCH_008_D_package_final.log/BATCH_008_D_frontend_final.log。
schema5 schema/data在隔离data/tests文件库重复执行两次，版本5及初始化语法通过（BATCH_008_D_sql_check.log）；不等同生产迁移/功能测试。旧schema4备份1797237996052-c1d696ee-c199-477f-8df2-a622986f8e05在data/backups，原数据/凭证保持。
未启动新后端、未实际执行90天拉取、未做单元运行/HTTP联调/浏览器/视觉验收。源码已完成自动队列/详情等，实际平台字段、数据完整性和网络由用户IDEA运行后确认。不能把编译通过说成90天已同步成功。
当前未自动下载/解析FIT，GPS/逐秒采样尚未展示；分圈图原始值无未知比例转换。之前69项测试为007旧记录，不作为008-D证据。

## Batch007-A：已做检查与用户接管实测

在用户最新简化测试要求前，Maven69项全通过（原61+8统计测试），前端vue-tsc/Vite通过；图表554KB初始告警通过核心367.96KB/渲染178.82KB拆分解决。安装ECharts等3包offline成功。
实际Axios/隔离H2 HTTP9、六份ECharts亮暗SVG渲染、主题源码10/14组色对比及正式HTTP11通过。正式COROS4条：31960m/11171s、加权配速349.531s/km、时长加权心率142.8，经服务查询核实，无数据改写。证据BATCH_007_maven/frontend_split/client/real_data/theme/live相关文件，私有结果.runtime不提交。
Chrome/软件/Edge三次Target crashed，没有真实截图/控制台/刷新视觉通过，SSR不是视觉验收。正式后端及隔离8081/5174已按PID关闭，前端5173保留。用户IDEA启动后访问/analytics执行实测。
从用户本条要求起，不再自动继续测试；后续功能联调/浏览器/视觉由用户负责，开发仅保留必要编译/类型检查。未执行项不标通过，既有结果不删除。

## Batch008-C 真实运动入库 / 2026-12-14

- 真实证据：本人停后端后正常只读H2连接，确认AUTHORIZED和1份4条运动原始快照。私有检查结果保存在.runtime，未查询Token列/关闭文件锁/提交原始数据。
- 正式库一致备份后，通过新服务导入4条COROS，31960m/11171s；再导入新增0已有4；第二独立进程读回4，真实持久化通过。BATCH_008_C2_real_import/real_restart.log和.runtime/coros-real-import-*.json记录结果。数据来自已取得官方快照，不冒充本次重新云端拉取。
- Maven package61项失败0/错误0/跳过0，BUILD SUCCESS；相对原45项新增writer6/parser5/import5。覆盖JSON编码文本、真实稳定ID/UTC/单位、未知/不完整格式、不猜缺失字段、跨用户/CSRF、重复/删除、DB失败事务回滚、文件持久化。测试夹具匿名化，非本人授权模拟成功。BATCH_008_C2_maven.log。
- 前端最终vue-tsc/Vite构建通过，BATCH_008_C2_frontend_final.log。实际Axios/cookies/CSRF/隔离H2 HTTP9项通过，使用本人真实快照布局验证preview4/import4/repeat0/COROS只读/31960m11171s/NULL/状态/权限，不使用假HTTP响应。BATCH_008_C2_client.json。
- 实际主题源码10项/14组亮暗色对比通过（BATCH_008_C2_theme.log），不是浏览器视觉；Chrome/软件Target crashed、Edge启动超时，无截图或真实控制台通过，BATCH_008_C2_browser_*.log。
- 项目后端实际启动健康UP、前端路由/新Vue模块及代理检查；最终按用户要求关闭测试后端，隔离8081/5174也按PID关闭。前端5173保留，完整页面视觉待用户IDEA启动后验收。

## MCP路线最终确认 / 2026-12-14

再次核实下载的官方README/接入指南/工具参考及public client动态注册示例：有querySportRecords/getActivityDetail/FIT/用户设备等真实数据能力，不要求合作伙伴Open API clientSecret；仍需OAuth用户授权及网络。当前Java已实现授权和三个只读工具的原始快照，并未实现完整运动规范化或本人真机验收。

本次仅更新路线文档，未修改源码/SQL/凭证或启停服务；只读检查前端运行、后端未启动（仍由用户IDEA管理）。不重复编译/构建或将历史45项测试称为本次真人读取成功。代码目录diff与文档格式检查结果记录独立日志。

## COROS Open API资料评估 / 2026-12-14

读取用户下载的V2.1.1中英文README、中文授权/数据/FIT/推送/限流/运动类型说明及英文对应关键条款；核实合作伙伴申请、30天/前三个月查询限制、独立授权/刷新流程。分析文档包含来源章节和具体端点。尚无已确认应用凭证，未调用Open API、未做真人授权或运行测试；现有45项测试为之前工程回归，不作为Open API已可用的证据。

本次只改管理/分析文档；应用源码、SQL、数据和用户IDEA服务均保持不动。Git diff核对代码目录无变更，文档格式检查另记录批次日志。

## IDEA启动修复 / 2026-12-14

- 真实复现：backend工作目录直接Java运行旧Jar，无STUDIO_DB_PASSWORD注入，出现用户所述Mapper/sqlSessionTemplate依赖链；底层H2 Wrong user name or password [28000-224]。证据IDEA_start_before.log。
- 新增dev-only本地凭证加载及7项回归：原文件只读、环境/显式配置优先、默认dev生效、prod/test及混合profile不加载、丢失/损坏密钥明确失败不泄密、不新建数据库。Maven package45项全通过，BUILD SUCCESS，IDEA_start_maven.log。
- 实际compiled main+依赖class路径、backend工作目录、无密码/主密钥环境注入：首次启动/重启均H2/schema4和前端代理UP，正常停止释放文件；原凭证SHA256不变，共6项通过（IDEA_start.json及first/restart日志）。不是IntelliJ GUI自动验收。
- 测试后后端停止，8080交还IDEA；前端5173仍运行。没有清库/改密码/改主密钥/业务表迁移/MySQL/Redis操作。前端源码未改，本修复不重复执行无关前端构建或视觉测试。

## Batch008-B：2026-12-14

- 后端最终Maven package：38项，失败0/错误0/跳过0，BUILD SUCCESS（原29项+新9项COROS测试）。证据BATCH_008_maven_final.log；隔离协议覆盖待授权/密文/PKCE/state/验证失败可重试/缺工具不授权/过期清理/刷新失败/用户隔离/只读限制/快照重启。
- 前端最终vue-tsc/Vite build通过，BATCH_008_frontend_final.log。首次设备按钮模板引号语法错误已修复，不降低TS检查。
- 实际Axios/CSRF/cookies+隔离H2 HTTP10项通过（BATCH_008_client.json）；Vue/AntD初态SSR渲染与禁用读取通过。官方真实请求503且授权状态仍未授权，计为错误处理通过，不计为官方授权成功。
- 原AntD表单7项通过；主题源码10项和14组亮暗对比度通过，证据BATCH_008_forms_run.log、BATCH_008_theme_run.log；这些不是浏览器视觉/刷新通过。
- 正式0.8.0/schema4健康、前端四路由/实时Vue模块、代理、未登录401、H2文件和无MySQL/Redis依赖13项通过（BATCH_008_live.json）。正式库没有预设测试密码或假设备。
- 官方大陆/全球公开OIDC探测均EACCES（BATCH_008_network.json）；没有真人loginUrl/Token/运动数据，真实端到端授权与映射尚未验收。
- Chrome禁用GPU、软件渲染、Edge三个实际尝试均Target crashed，无截图/布局/真实控制台/刷新验收。BATCH_008_browser_*.json如实pass=false；未关闭安全检查，未终止用户浏览器。
- 正式schema4 BACKUP成功、schema4及升级前旧schema3隔离恢复均RESTORE_VERIFIED，证据BATCH_008_backup/restore_schema4/restore_schema3.log；原六表计数一致。前后端按启动器记录PID核对停止/重启后，BATCH_008_live_final_run.log再次13项通过，健康0.8.0/H2 UP。未清库或重置用户密码。

## Batch005最终测试 / 0.5.0 / 2026-12-14

| 检查 | 实际结果 |
|---|---|
| Maven编译/测试/打包 | 29通过、0失败/错误/跳过，保留21旧回归 |
| 新活动API | 空摘要0/未知NULL、来源固定/伪造拒绝、距离/日期/类型/名称筛选、缺值/配速/心率排序通过 |
| 写/安全 | CSRF/未登录、跨用户404、版本409、可选清空、逻辑删除、非手工只读通过 |
| H2/备份 | 活动完整关闭重启、schema3备份恢复、旧schema2真实备份隔离校验通过，未重置账号/配置 |
| 前端构建 | Vue类型/Vitebuild通过，活动/详情/编辑路由分块，未放宽检查 |
| 表单 | 真实AntD Form/FormItem处理器7项通过，含登录/设备/活动，非真实浏览器点击 |
| 实际客户端 | 真实Axios+隔离H2 HTTP11项通过，Cookie/CSRF、CRUD/筛选/NULL/格式/回跳/退出权限，无模拟HTTP响应 |
| 正式服务 | 0.5/H2schema3健康，16项HTTP/路由/模块/文件/003文档保护通过 |
| 浏览器 | Chrome/Edge目标崩溃，无截图/真实视觉通过；失败如实记录 |

证据：logs/backend/BATCH_005_compile/test/package/legacy_restore/pre_upgrade_backup.log、Surefire报告、frontend/BATCH_005_build.log；test/BATCH_005_client/forms/live及browser记录。没有在正式库插入测试记录或预设新密码；隔离测试服务完成后停止。

限制：详情仅现有摘要，GPS/采样/分段/AI未实现；6导入、实际设备授权同步未开始。Dashboard003仍暂缓，只给真实活动入口。自动视觉未验收，待用户访问/activities审核。

## 2026-12-14登录点击修复

根因：LoginView与设备编辑Form没有model，AntD4.2.6 handleSubmit不进入validate/finish分支，按钮不发请求。此前接口测试未覆盖表单组件提交。

修复：绑定reactive模型、注册字段name、必填及finishFailed反馈；提交中防重复。保留CSRF/会话/密码/数据库。

- 真实AntD Form/FormItem SSR提交处理器5项通过：复现无model的静默提交，登录/设备绑定后finish携带字段，空字段触发失败事件。
- vue-tsc/Vite构建通过；实际Axios+隔离H2 HTTP9项通过，含setup/login会话/CSRF及CRUD。
- Chrome/Edge真实浏览器仍Target crashed，没有自动点击/视觉通过，明确与上述处理器测试分开。
- 测试8081/5174已停止，正式前端重启、/login和新模块HTTP200，后端UP。没有改用户密码、没有重启后端或修改库。

证据：BATCH_004_login_form_20261214.json/log、BATCH_004_login_build_20261214.log、login_client/browser日志；独立修复开发日志。等待用户刷新实际页面验收。

## Batch004最终验收 / 0.4.0

| 项目 | 实际结果 |
|---|---|
| Maven compile/package | 通过，21测试，0失败/错误/跳过；含旧9回归与新增设备/权限/加密/持久化 |
| 本地账号/CSRF | 首次设置/哈希/会话轮换/退出、无CSRF拒绝、旧token拒绝、错误密码/重复设置不覆盖通过 |
| 设备状态与CRUD | 四来源/筛选/版本冲突/客户端伪造状态拒绝、跨用户404、逻辑删除留日志、密文不出DTO通过 |
| 同步基础 | 真实条件检查/重复请求幂等、直接sync409、BLOCKED/NULL计数、删除后日志可见通过，无平台调用 |
| H2与备份 | schema2幂等增量，配置/日志重启读回与新增表备份隔离恢复通过；旧schema1正式备份隔离恢复通过 |
| 前端 | Vue类型与Vite构建通过，按需加载设备页435KB；全程沿用既有依赖和蓝白亮暗主题 |
| 真实Axios/H2 HTTP | 9项通过：真实Cookie/CSRF/session、目录、CRUD/version、幂等/409、NULL日志、删除、退出401；无假HTTP响应 |
| 主题源码 | 10项通过，实际Pinia/HTML偏好恢复/公共API与14组设计色对比度；不替代真实浏览器 |
| 浏览器 | Chrome、软件渲染Target crashed，Edge启动超时；无截图，真实视觉/刷新/控制台/网络面板未自动验收 |
| 服务更新 | 正式5173/8080已重启0.4.0、H2 UP/schema2；/devices、/login及其Vue模块HTTP200，首次密码用户自设 |
| 测试服务 | 8081/5174为隔离data/tests，不是正式数据；核对归属后已停止，原正式服务保留 |

证据：logs/backend/BATCH_004_compile.log、package.log、test.log、pre_upgrade_backup.log、legacy_restore.log；frontend/BATCH_004_build.log；test/BATCH_004_client.json、theme.json、browser_<variant>.json及stderr；Surefire reports。正式新API未登录返回401是正常保护，前端会跳转本地设置/登录。

保留限制：未实现真实COROS/Garmin授权/同步、FIT导入/解析，未种演示状态或成功日志；备份仅追加不自动清理，原地替换仍采用停机手工确认流程；自动视觉受限，等待用户实际浏览器验收。Batch003仍暂缓，005未开始。

最终归档11项检查通过，BATCH_004_final.json记录21测试汇总、客户端9/主题10/正式15、构建、旧备份恢复、003设计保护、无Redis/MySQL依赖、脚本/数据不入Git和正式服务。实现Git c7adf19，最终bundle另记；不表示自动视觉通过。

以下为之前设计和批次历史记录。

## Batch004设计阶段 / 批次状态调整

Batch003仅设计完成，实施暂缓，未开发完成或验收通过。原设计保留；先设计Batch004，用户确认前无代码/DDL。

当前只读检查：H2文件存在，现有schema只有sys_user/sys_setting；Git快照f96c23d，Node服务状态显示frontend正常、backend/database UP。未连接MySQL/Redis或平台API，未插入同步/授权记录。构建、CRUD/加密/权限/同步/浏览器测试待实施后执行，不标通过。

确认后覆盖：四来源CRUD/H2重启/越权/CSRF/并发版本/删除保留日志；状态不可伪造、条件检查与sync拒绝幂等、NULL计数/成功时间；隔离加密/AAD/缺密钥/DTO保护；新旧备份、既有接口、主题和浏览器。当前只做设计文档与既有文件保护检查。

## Batch003 / 003-A设计阶段

用户已人工验收Batch002，历史自动浏览器失败记录保留。当前完整读取规范/进度/决策/批次日志，并检查源码、SQL及服务；node services status显示前端正常、后端与H2 UP，未停止或重启服务。

本阶段只保存设计，未执行DDL、未写入个人/运动数据、未更改已验收应用。构建、统计/设置保存/持久化和浏览器测试尚未执行，不声称Batch003功能已完成。代码/SQL哈希保留检查与设计Git快照归档见最新批次日志。

确认后需验证：真实聚合与加权/NULL/来源、范围边界/单位/时区、跨账号隔离、个人设置保存/重启/版本冲突、CSRF/认证、ECharts空/错/加载/主题、前后端回归/浏览器及增量备份恢复。

## Batch002最终测试 / 2026-12-11

| 检查 | 实际结果 |
|---|---|
| 工具 | JDK17.0.12，Maven3.9.9，Node22.16.0/npm10.9.2；使用现有工具，不改系统配置 |
| Maven编译/打包/测试 | node scripts/maven.mjs package通过；9测试，0失败/错误/跳过；含2单元测试与7集成测试 |
| H2真实文件与ORM | 正式data/h2/ai_running_studio.mv.db；Java17/Boot3.5.7/MP3.5.14/MyBatis3.5.16/H22.2.224实际CRUD与唯一约束通过 |
| 幂等SQL/重启 | 测试上下文完整关闭再打开，设置保留、初始行不重复；正式服务独立进程写入→Boot启动/停止→另进程读回相同验证键通过 |
| 备份/恢复 | 测试在线BACKUP TO及隔离恢复通过；正式库ZIP及独立恢复验证通过，哈希/版本/记录数校验；损坏包和非受控路径拒绝通过 |
| 安全/校验 | days=0/abc返回400，POST和H2 Console返回403；CSRF和SpringSecurity检查保留，无公开SQL/恢复/停止HTTP接口 |
| npm安装 | 真正安装103包通过；网络拒绝后使用只读本机缓存源，锁文件恢复原始URL、SRI未改 |
| 前端构建 | vue-tsc --noEmit && vite build通过，3227模块，主JS约287KB |
| 前后端联调 | 15项HTTP/API代理/模块资源/正式库文件检查通过；5173代理三个真实API至8080 |
| 前端源码集成 | 10项实际Pinia/HTML/Axios检查通过：切换/偏好恢复/存储失败、真实后端调用及异常、12组亮暗设计色对比度 |
| 浏览器自动验收 | Chrome、软件渲染、Edge均Target crashed；没有截图，布局/真实刷新/控制台/网络面板未自动验收 |
| 服务启动/停止/复用 | 同时启动通过，后端文件控制信号正常关闭/Hikari释放；前端停止重启通过；重复启动复用，不结束其他程序 |
| MySQL/Redis依赖 | 无Starter/驱动/Redisson、无配置或连接请求；未修改原服务 |
| Git | 原.git的index.lock写入权限拒绝；可写.runtime/git-snapshot保存真实基线d4f2426与实施5c03b69，最终文档提交及bundle后补；未覆盖原.git |

证据：logs/backend/BATCH_002_final_package.log、backend/target/surefire-reports；logs/frontend/BATCH_002_install.log和build.log；logs/test/BATCH_002_live.json、frontend.json、browser_<variant>.json及stderr。正式库进程级操作见独立批次日志，验证键已清理；未删除数据库。

边界：基础只读Dashboard还未接入运动模块，NULL/空是后端真实初始状态；登录/设备/跑步/AI/计划未实现。备份仅基础数据库，当前只追加、未自动清理；恢复工具验证隔离副本，原地替换为停机文档流程。没有Swagger服务，API设计文档记录现有三个接口。

本批次开发、构建和运行验证完成；真实浏览器视觉及原Git目录导入仍待环境/用户验收，不宣称全部自动检查通过。

以下保留前期历史报告。

## 最新：H2数据库技术选型与设计修订 / 2026-12-11

范围：只改规范与架构设计，未开始Batch002，未改Batch001页面或服务脚本。数据库由MySQL8改为H2 2.x文件模式，不要求安装MySQL8，不操作既有MySQL5.7。

| 检查 | 结果与边界 |
|---|---|
| 当前版本检查 | backend无pom.xml，未锁Spring Boot/MP/H2精确版本；不能声称已有运行组合 |
| 缓存Boot BOM静态检查 | 3.5.7管理H2 2.3.232/Flyway11.7.2；本地POM属性与SHA256已记录 |
| 缓存MP starter静态检查 | 3.5.14 Boot3 starter依赖mybatis-spring3.0.5，发布POM引用Boot3.4.1 BOM；后者同样管理H2 2.3.232 |
| 外部文档/元数据 | 官方H2、Spring、MP及Maven请求连接失败，未核实时点最新版 |
| DbType静态检查尝试 | javap输出包含H2枚举但伴随AccessDeniedException，不标为成功编译或完整兼容性测试 |
| 分层与方言审查 | 保留Entity/Mapper/Service；H2原生文件模式、MP H2分页、标准SQL、方言差异隔离；待实际集成验证 |
| H2创建/持久化/重启/迁移 | 未执行，只写设计，不创建文件或应用配置 |
| H2备份/恢复 | 未执行，设计包含一致ZIP、文件哈希/版本、隔离校验、停机替换与回滚，Batch002必须演练 |
| 前端构建/后端编译 | 未执行，本次无代码修改，无业务框架 |
| MySQL57 | 只读Get-Service显示Running，无配置/数据/服务更改 |

本地POM静态证据：logs/test/BATCH_001_H2_compatibility.json；设计及文档校验：BATCH_001_H2_design_checks.json。旧UI/脚本SHA256对照和无pom/application/数据库文件检查另记录；不重跑UI测试，不以文档通过替代运行测试。

实际最终校验：16项通过；5个受保护页面/脚本SHA256保持不变；未创建.mv.db/pom.xml/application.yml；现有MySQL57仍Running，原5180服务健康为UP，无重启。仅证明设计一致和原成果保留，不证明H2运行性能。

结论：文件模式H2适合个人单机单后端进程，设计可行；具体运行依赖版本、文件库行为及完整恢复演练仍需用户确认后在Batch002验收。历史UI自动视觉限制仍保留。

以下保留之前批次的真实测试记录。

## 最新：Batch 001 UI 优化 / 2026-12-11

开发范围已完成，实际服务 http://localhost:5180 。原环境探测、健康JSON和启动器保持原有逻辑；业务前后端及数据库测试不适用，未进入Batch002。

| 检查 | 结果 | 实际范围 |
|---|---|---|
| 原HTTP回归 | 7项通过 | GET页面/health、HEAD、404、405、私有路径不暴露；原verify-preview未改 |
| 新主题资源 | HTTP200 | /theme.js文本与磁盘源码一致；脚本同源CSP，健康请求同源CSP |
| 主题与健康逻辑 | 9项通过 | Node VM运行实际服务返回的JS；亮暗切换、标签、存储恢复、无效/禁用存储、成功/失败及重试 |
| 模拟刷新恢复偏好 | 通过 | 重建VM页面上下文并共用存储；不是实际浏览器刷新 |
| 设计颜色对比度 | 18组通过 | 亮/暗正文、辅助文、强调色、成功/警告标签；最低4.67:1；不是浏览器computedStyle |
| 脚本语法 | 9个通过 | scripts内8个.mjs与theme.js |
| 服务复用 | 通过 | 原start-preview输出Existing preview healthy |
| Chrome禁用GPU与独立实例 | 失败 | 可建立调试连接，Page.enable超时，首次日志有图形上下文错误 |
| Edge独立实例 | 失败 | 调试连接可用，Page.enable超时；保留edge_gpu证据 |
| Chrome软件渲染 | 失败 | SwiftShader/禁用GPU合成仍Page.enable超时，无截图 |
| 实际亮暗视觉、刷新、响应式、控制台、网络面板 | 未完成 | 三种浏览器尝试未进入页面；未使用空错误列表冒充控制台验收通过 |

发现并修复：初始亮色辅助文字在内容背景/表头上对比度4.36/4.48不足4.5，调整--muted为#627087后18组全部通过。首次失败报告保留BATCH_001_UI_style_initial.json。

证据：logs/test/BATCH_001_UI_logic.json、UI_style.json、UI_browser.json及stderr.log、UI_edge_gpu.json及stderr.log；HTTP证据BATCH_001_http.json。自动浏览器脚本已准备亮暗截图、持久化、1440/1920/390布局、健康离线恢复和控制台检查，但本次未成功执行这些浏览器断言。

人工待验收：访问页面，右上角切亮/暗；分别刷新确认选择保留；点击重新检查与HTTP健康接口；查看间距、表格、卡片和窄屏布局。本项需用户实际查看，不标为已通过。

以下保留初始化阶段历史结果。

Batch 001 / 2026-12-11，最终报告。开发范围完成，HTTP 通过，自动视觉验收未完成。

已执行：工具版本检查、目录分析、服务状态和端口监听检查。默认 Java 8 不符要求；已有 JDK 17.0.12 可用；Node/npm/Git 可用；Maven 未发现；MySQL 5.7.44 不符规范；Redis 3.2.100 服务响应 NOAUTH，认证后健康未验证。

已执行：脚本语法、环境探测 JSON、辅助服务 HTTP 检查及浏览器渲染尝试。

前端构建：未执行，本批次没有 package.json 或 Vue 业务源码。
后端编译与测试：未执行，本批次没有 pom.xml 或 Spring Boot 业务源码。
数据库迁移/连接：未执行，不读取既有业务数据、不猜测账号、不改库。
设备/AI：未实施、未测试，不显示任何真实接入成功。

测试证据写入 logs/test；辅助页通过不能代表业务系统通过验收。

## 实际结果

| 检查 | 结果 | 证据或限制 |
|---|---|---|
| 5 个 .mjs 辅助脚本语法 | 通过 | node --check，最终检查日志 |
| Java 与 javac 17.0.12 | 版本命令通过 | BATCH_001_environment.json；不是后端编译测试 |
| Node / npm / Git | 22.16.0 / 10.9.2 / 2.40.0 | Git 初始化，无提交；单次 safe.directory 参数，不改全局配置 |
| Maven | 未发现 | spawnSync mvn ENOENT；不安装 |
| MySQL | 3306 可连接，握手 5.7.44-log | 版本不符合 MySQL8；没有认证或 SQL 测试 |
| Redis | 6379 响应 NOAUTH | 服务版本命令 3.2.100；未认证，健康未验证 |
| 辅助页和健康接口 | GET 200 | BATCH_001_http.json；localhost 地址另用 Invoke-WebRequest 验证 |
| HEAD、404、405、安全路径 | 通过 | 总计 7 项 HTTP 检查；源码和 .git 不对外提供 |
| 重复启动 | 通过 | start-preview 输出 Existing preview healthy；未启动重复服务 |
| 浏览器自动渲染 | 失败 | Chrome 退出码 2147483651，GPU 子进程不可用；BATCH_001_browser.json/stderr.log |
| 视觉、响应式、控制台、网络面板 | 未完成 | 无截图、无浏览器工具；静态页无 JS、无业务接口，不宣称浏览器通过 |
| 前端构建 / 后端编译测试 | 未执行 | Batch002 才建立 package.json / pom.xml |

服务：辅助页 http://localhost:5180，健康 http://localhost:5180/health；仅监听 127.0.0.1。5173 与 8080 无业务服务，Swagger/OpenAPI 未实现。现有 MySQL/Redis 不重启、不改配置。

## COROS官方探测（2026-12-14）
PowerShell官方MCP/GitHub/说明均失败；Node报connect EACCES外网443，COROS_RESEARCH_20261214.json为真实证据。没有取得OAuth元数据/tools清单，绑定和数据读取测试未执行；现有0.5/H2正常。
2026-12-14 COROS中文README GitHub页面/raw/API均无法连接，contentRead=false；证据COROS_README_ZH_20261214.json，不将链接存在当成正文已读。
2026-12-14 COROS本地资料已实际读取，COROS_LOCAL_SOURCE_20261214.json记录依据；CN OIDC/MCP重测EACCES，真实OAuth/工具调用未测试，不能宣称数据已拉取。

2026-12-15 11:32:07 +08:00 最终检查：前端最终类型/Vite构建通过、后端package(skip-tests)通过，diff --check通过。Node UTF8 HTTP核实/login与/dashboard均200、标题跑虫；Vite真实Dashboard模块200且含工作台。PowerShell HTTP默认解码曾导致中文标题判断false，Node UTF8复核已确认。仅访问核实，不冒充登录/视觉验收。前端保持运行，后端未启动，用户IDEA自行启动后验收数据。

2026-12-15 12:00:38 +08:00 最终：前端类型/Vite构建通过，后端最终package --skip-tests通过（19.910秒），diff检查通过，前端/devices HTTP200，后端未启动。没有功能/视觉/真实历史联网验收，不宣称平台全部历史已拉完。默认90日校对保留；长历史完整补齐后近期增量，不删记录。用户IDEA重启后无需重新绑定，选择半年/1年/全部，观察真实数据。

2026-12-15 13:04:38 +08:00 最终检查：前端vue-tsc/Vite通过，Vue核心105.80KB、最大应用块460.21KB，无大块警告；后端package --skip-tests通过（16.708秒），测试运行跳过；diff检查通过。/activities、/dashboard及实际WorkspaceTabs模块均HTTP200。原前端继续运行，后端未启动。真实缓存定向纯规则已通过；正式缓存归一、浏览器Tab/中文查询分页/详情视觉等交用户IDEA启动验收，不宣称已通过。

2026-12-15 14:52:31 +08:00 最终：vue-tsc/Vite build成功，无大块警告（最大470.48KB）；diff检查成功；/dashboard、/activities及实际VbenWorkbenchHeader/AppearancePanel模块均HTTP200。前端正常，用户IDEA后端PID32564/H2 UP保持，未重启；本次没有后端/数据改动。完整Vben框架未迁移，工作台组件结构已适配；COROS为识别字标不是下载官方图形Logo，当前无天气API不填模拟天气。功能/视觉仍用户验收。

2026-12-15 15:25:49 +08:00 最终：末轮vue-tsc/Vite构建通过（23.27秒，最大389.21KB，无大块警告），diff检查通过；/dashboard、/activities及新ActivitySummary模块HTTP200。前后端运行保持，后端未改未重启。桌面10条/内部滚动/首摘要Tab的功能和视觉仍交用户，未自动浏览器验收。
