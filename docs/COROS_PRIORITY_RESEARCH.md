# COROS绑定与首次读取优先接入

更新：用户提供本地完整COROS-MCP-main，中文README/接入/工具/FAQ和登录客户端已实际读取；资料阻塞解除。来源分类/协议已核实，详情COROS_SOURCE_ANALYSIS.md。大陆OIDC/MCP重测仍EACCES，真实联网授权阻塞保持，不再要求用户重复粘贴README。

2026-12-14：用户已有高驰运动记录，要求先绑定以获取真实测试数据。原Batch008提前，不等待006/007；003仍暂缓。004本地配置不等于实际授权。

最小目标：设备页发起官方OAuth→用户在官方网页同意→后端校验回调并加密保存授权关系→发现实际MCP工具→读取记录→H2去重保存→/activities显示COROS真实来源。先只读，不提前推送训练。

首选总规范指定COROS官方MCP，不混用Partner API。是否需要client注册/凭证、本地回调是否允许，必须从官方元数据核实；不能向用户索要高驰密码或浏览器Token。

官方来源：

- https://mcp.coros.com/mcp
- https://github.com/coroslab/COROS-MCP
- https://github.com/coroslab/COROS-MCP/blob/main/README.zh.md （用户提供的中文说明，优先读取）
- https://support.coros.com/hc/en-us/articles/53181619102996-Build-on-COROS-MCP

当前真实探测：PowerShell三份官方资源均无法连接；Node连接mcp.coros.com:443报EACCES，官方GitHub同样EACCES。证据logs/test/COROS_RESEARCH_20261214.json。没有拿到OAuth元数据或工具清单，不标绑定完成。

用户提供README.zh.md后，再尝试GitHub页面、raw.githubusercontent中文原文、api.github.com文件接口，均无法连接，没有取得正文。若用户将正文保存到docs/COROS_README.zh.md或直接粘贴，能完成文档核实；这只解决资料读取，真实授权/同步仍需后端能连接官方服务。不创建空的“已读取README”来冒充结果。

需要核实：授权服务器发现、client注册要求、PKCE/state/scope、回调HTTP/HTTPS；token兑换/刷新/撤销；initialize/tools/list实际工具与参数；列表/详情/历史窗口/分页/限流/增量；真实用户授权后实际读回数据。凭证只在后端加密，日志脱敏、账号隔离。

阶段：008-A官方资料与网络可用→008-B真实OAuth→008-C真实列表/详情+H2→008-D首次同步展示和回归。失败不模拟已连接/授权/同步成功。

阻塞条件：当前执行环境对官方外网443连接权限拒绝，不是已证实的COROS服务故障。必须先取得非敏感官方说明/元数据并使运行后端可连接官方服务；普通浏览器能打开不等于当前受限进程可联网。

用户可在普通终端用curl.exe -I https://mcp.coros.com/mcp测试网络，只需提供响应状态/错误及非敏感文档，不提供密码、Token或授权回调code。此项用于定位环境，不要求安装软件或改系统配置。

本次只调整优先级和做真实调研，未写猜测OAuth或伪造绑定代码。FIT导入仅为可选补充，不替代用户当前优先设备绑定目标，未擅自开始006。
