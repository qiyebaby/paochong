
2026-12-14 11:56:42 +08:00 008独立调研：读取用户提供coros-open-api-main中英文README及中文授权/数据/FIT/推送/限流/运动类型章节，交叉核对英文。确认为合作伙伴Open API V2.1.1，需申请审核clientId/clientSecret，个人资格与localhost回调未承诺；查询30天/前三个月、刷新仅延长当前Token等与MCP不同。COROS_OPEN_API_ANALYSIS落盘，推荐按凭证条件评估直连REST，不删MCP、不改数据、不管理IDEA后端。已询问用户凭证状态（无需提供秘密），未确认。

# Batch008 Open API评估归档
开始时间：2026-12-14本轮用户资料核实；首次显式取时为11:55:20+08:00，不作为用户整个任务最早开始时间。
批次：008现有接入路线评估，不开新批次，不宣称实施完成。
执行：检查原进度/决策/日志/代码快照；读取coros-open-api-main中英文README、中文授权/数据/FIT/推送/限流/运动类型章节，交叉核对英文对应条款；分析与MCP的授权、凭证、数据和刷新差异。
新增：docs/COROS_OPEN_API_ANALYSIS.md；logs/development/BATCH_008_OpenAPI评估_20261214.md。
修改：总规范当前评估状态、docs/DEVELOPMENT_PROGRESS/DEVELOPMENT_LOG/TASK_LIST/TECH_DECISIONS/TEST_REPORT/CHANGELOG/COROS_CONNECT_GUIDE/BATCH_008_DESIGN。
删除：无。数据库：无变更。后端/前端源码及SQL/脚本：Git diff为空。用户下载的原文未修改/未提交。
执行命令：Get-ChildItem/rg --files/Get-Content UTF8/rg针对官方目录；git可写快照status/diff --name-only/diff --check；services status只读检查，无start/stop；Git文档提交及bundle。
结论：Open API是合作伙伴REST/FIT/推送文档V2.1.1，更符合正式同步；必须审核取得clientId/clientSecret，个人资格及localhost回调未承诺。查询每次最多30天、最早前三个月；刷新文档仅延长当前Token有效期，不能照搬MCP换新Token。MCP也可读取真实数据，不将其误称无效或将旧Token混用。
下一步设计：确认凭证/个人申请/回调获批后独立Provider，真实授权/用户信息验证，结构化运动列表规范化/H2去重；FIT、自动增量、Webhook和训练写入分开验收。没有自行切换页面、删MCP、启用未申请API。
测试：本轮为资料核实，不执行编译/前端构建/真人授权。文档diff --check通过；代码目录diff为空。之前45项回归不作为Open API运行可用的证据。
问题：应用凭证状态未确认，已发仅询问状态的问题，不要求聊天发送密钥；个人自用能否申请、回调是否可用及实际部署权限须COROS确认。没有联系外部人员或自行部署回调。
服务：只读检查frontend5173运行、backend未运行；后端仍用户IDEA管理，无服务重启。当前页面没有新的Open API成果，原http://localhost:5173/devices还是MCP实现。
Git：文档快照和bundle见git-snapshots/BATCH_008_OPEN_API_COMMITS.txt及BATCH_008_OPEN_API.bundle；原.git不覆盖。完成后待用户凭证状态/路线反馈，不进其他批次。
结束时间：2026-12-14 11:58:41 +08:00
