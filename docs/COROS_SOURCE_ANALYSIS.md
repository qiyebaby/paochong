# 下载的COROS-MCP包分析（2026-12-14）

本地来源MCP_API/COROS-MCP-main，用户从官方仓库下载；目录保持原样。本次实际读取中文README、接入/FAQ/工具相关章节、更新日志、skill说明与915行Python登录客户端的授权/MCP实现。

## 目录性质

| 路径 | 内容/用途 |
|---|---|
| README.zh.md | 功能总览、官方连接器入口、令牌寿命 |
| docs/zh/getting-started.md | 全球/大陆/EU/US地址及连接方式 |
| docs/zh/tools.md | 实际工具名称、参数、限制和返回示例 |
| docs/zh/faq.md | 区域重定向、无状态流程、FIT额度 |
| changelog | 部署能力版本变化；不能沿用已移除工具 |
| skill/coros_mcp_login_gateway | 官方客户端登录帮助脚本/Skill和测试，主要面向OpenClaw等客户端 |

它是文档加客户端示例，不是完整COROS服务端源码，也不包含用户运动记录。运动数据仍须先上传COROS App/云端，再由账号OAuth授权读取。queryDevices查询COROS账号已有设备，不是新的设备配对/授权命令。

## 已有文档依据

- 全球入口https://mcp.coros.com/mcp，大陆https://mcpcn.coros.com/mcp，EU/US地址由接入指南给出；选择账号地区而不是随意按本机位置猜。
- 脚本先读取/.well-known/openid-configuration并固定区域issuer；POST /connect/register动态注册public client，scope为openid offline_access mcp.tools，token_endpoint_auth_method=none。
- PKCE S256和state；示例redirect_uri=http://127.0.0.1:43123/callback。POST /api/v1/cli/login-sessions取得loginUrl/sessionId/pollToken；用户在官方网页授权；POST .../{sessionId}/claim携带X-Poll-Token取得loginTicket。
- GET /oauth2/authorize携带login_ticket，客户端不自动追重定向；检查返回Location中state/code，用/oauth2/token兑换，refresh_token方式刷新。真正密码输入留官方网页，不使用脚本legacy密码模拟流。
- 官方客户端当前无状态MCP，initialize协议2025-06-18、tools/list分页nextCursor、tools/call；不要求Mcp-Session-Id，不发送notifications/initialized。
- README/FAQ说明访问Token30天，刷新Token180天且每次刷新轮换；实际实现用token响应expires_in，不硬编码寿命。

这些来自下载的官方示例，不再是猜测；当前部署仍需联网动态发现/验证，不能仅按文档宣布真实授权成功。

## 第一阶段需要的真实工具

querySportRecords：startDate/endDate yyyyMMdd（COROS账号时区）、sportTypeCodes数字数组、距离km、时长分钟等筛选，默认7天/limit20；limit不是历史总数。不能把显示文本记录编号当活动ID。
getActivityDetail：labelId字符串和同记录sportType数字，二者必须来自实际列表结果。进行中活动需保留状态并增量更新，不能当完结。
queryDevices/queryUserInfo：已授权账号设备/资料，无参；queryFitnessAssessmentOverview和queryTrainingLoadAssessment为评估与负荷。
downloadActivityFitFiles/queryActivityFitFileDownloadUrls：默认5、单次最大10，共享每平台用户24小时50文件，进行中活动无FIT；完整解析仍需单独模块。

列表返回内容可能是MCP text，工具参考例子不是完整机器字段schema。取得实时tools/list和真实返回后再确定映射/分页/ID/单位，不从单个例子推测全部字段、运动代码或分圈单位。当前代码不能将用户高驰数据当MANUAL写入。

## 如何用于当前项目

按官方浏览器登录/claim流程实现Java后端COROS适配器，复用本地用户权限和H2授权表；Token、pollToken、verifier加密，独立主密钥，前端只拿当前用户的授权链接和状态。官方脚本的本地明文token.json不能照搬为正式项目存储。
先做真实授权/资料/设备工具验证，再读取最近7天列表与详情、归一化H2/去重，最后扩展历史数据/FIT。保持只读，不调用训练写工具；不要求安装OpenClaw或全局npm包来替代当前Java平台。

## 当前外部阻塞

资料读取阻塞已解除，已拿到官方客户端和工具依据。重新无凭证访问大陆OIDC/MCP仍报connect EACCES 8.141.27.17:443，证据COROS_CN_RESEARCH_20261214.json；网络访问限制未解除，真实注册/loginUrl/授权/读取尚未执行，未改变设备未接入状态。

下载包本身不使服务器联网或用户完成授权。下一步可根据这些资料实现客户端协议及离线回归，真实联调需运行后端可以访问官方服务器，最终由用户在官方页授权。所有进度分开记录。
