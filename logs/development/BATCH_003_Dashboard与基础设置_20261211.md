# Batch003 Dashboard数据总览与基础设置

开始时间：2026-12-11 16:44:13 +08:00（首次记录时间，规范读取在此前已开始）。
本阶段结束时间：设计归档时补记。
批次状态：设计已完成，实施暂缓；用户后续调整计划进入Batch004设计，本批次未开发完成、未验收。

用户确认：Batch002页面及基础框架验收通过，授权进入Batch003；明确要求“开发前请先给出Dashboard页面布局和基础设置的数据结构设计，确认设计合理后再实施”。因此先落盘可评审方案，等待确认后继续。

目标：真实H2统计/范围/趋势/近期记录及基础设置持久化，保留蓝白亮暗风格、技术栈和文件数据库。
当前任务：完整规范与进度/决策/日志读取，代码/表结构/服务/Git检查，设计与日志归档。

检查：总规范V1.2共2362行完整分段读取；读取DEVELOPMENT_PROGRESS、TECH_DECISIONS、DEVELOPMENT_LOG、TASK_LIST、TEST_REPORT和Batch002日志；检查Dashboard、Security、sys_user、schema/data SQL、Router、App和依赖。现有只有用户/系统设置表，Dashboard占位，个人写API未开放。
实际服务状态：node scripts/services.mjs status显示frontend正常、backend/database UP（PID12644）。没有重启/停止其他服务或直接打开H2文件，没有连接MySQL/Redis。
Git状态：复用.runtime/git-snapshot，当前397d78a/5c03b69/d4f2426。原.git只读方案沿用，不重新初始化仓库。

设计：新增最小running_activity摘要与user_profile，规范加权配速/心率及NULL/来源/范围；真实累计与六卡、两趋势、最近8条、近期训练；设置含身高/体重/年龄/目标/单位/时区及可选心率；为新增个人数据提出本地会话/CSRF/密码哈希保护，明确待确认。
新增文件：docs/BATCH_003_DESIGN.md、本日志；设计检查证据和Git设计bundle后补。
修改文件：DEVELOPMENT_PROGRESS、TASK_LIST、TECH_DECISIONS（待确认草案）、DEVELOPMENT_LOG、TEST_REPORT、CHANGELOG。
删除文件：无。
数据库变化：无；只设计新增结构，不执行SQL，不插入演示记录。

执行命令：Get-Content（规范分段/管理文档/日志/源码）；rg --files；Git log/status；node scripts/services.mjs status；Get-FileHash；设计归档Git commit/bundle。
当前检查结果：原服务健康，现有代码与数据库脚本保持不变。构建/数据库写入/图表/保存/浏览器测试未执行，原因：本阶段只有设计，须用户确认后实施。
问题：个人数据不能沿用原公开只读权限，需确认轻量本地账号保护；统计所需摘要表目前不存在。上批次浏览器自动目标崩溃历史保留，用户已人工验收Batch002；本批次实施后再尝试自动验收，不冒充通过。
Web地址：http://localhost:5173，仍为已验收Batch002页面；健康http://localhost:8080/api/health。未宣称有Batch003新页面。
下一步：向用户给出布局/字段/统计口径并请求确认；确认后003-B开始增量升级与设置保存，不进入Batch004。

计划调整记录：用户明确暂时跳过Batch003实施，正式转入Batch004。上述原始设计阶段流程保留为历史；BATCH_003_DESIGN.md不删除、不覆盖，后续恢复时依据届时结构重新安排。当前不执行003-B/C/D。

003-A阶段结束时间：2026-12-11 17:00:07 +08:00。7项设计/未实施/健康检查通过，5个已验收应用/SQL哈希一致。设计快照见git-snapshots/BATCH_003_design.bundle及同名提交清单，当前等待用户确认，不开始代码/DDL。
