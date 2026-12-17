# COROS Open API 接入评估（Batch008，2026-12-14）

**历史评估状态：** 用户随后明确决定只使用MCP，不走合作伙伴Open API。本文事实与比较保留，但下述推荐不再作为当前路线或申请要求；后续只有用户重新提出时才评估实施。当前操作见COROS_CONNECT_GUIDE，技术决策ADR057。

用户提供本地目录 `MCP_API/coros-open-api-main`，要求重新核实项目数据来源。该目录有四份Markdown文档，不含SDK、应用源码或用户数据。本次读取中英文README、中文授权/数据/FIT/推送/限流/运动类型章节并交叉核对英文相关内容，未联网调用需要凭证的接口。

## 结论

这是COROS官方开放平台面向合作伙伴的API文档V2.1.1，适合AI Running Studio的后端直接获取结构化运动数据、FIT文件、增量数据及未来训练写入。建议将Open API作为这些功能的优先评估路线；正式实施先确认申请资格、应用凭证与回调配置。

MCP同样支持官方授权和真实数据读取，不是无效接口或假数据接口；它面向AI/MCP客户端，通过工具协议访问，现实现只做授权及原始快照，尚未完成正式运动同步。对当前平台的持续同步和规范字段映射，Open API文档的直接数据接口更贴近需求。不能据此承诺Open API无申请即可使用，或MCP凭证可迁移。

## 接入门槛（关键）

README.zh.md“接入与反馈”、API参考1.2：先向COROS对接人申请，提交公司名称/官网、应用名称/LOGO/简介、1–2个授权回调域名等资料。审核通过取得clientId和clientSecret。文档没有明确承诺个人开发者免公司资料或自动批准，需要联系COROS确认个人自用项目是否可以申请。

目前尚未确认用户持有Open API凭证。不要在聊天、Git、日志或前端发送clientSecret/Token；如果已有凭证，后续通过后端环境变量或Git忽略的本地配置加载，保持IDEA自行启动方式。没有COROS对接人时，README建议在仓库Issues可用的情况下询问申请渠道；本次未替用户联系任何人。

## 与MCP的差异

| 项目 | MCP现路线 | Open API文档路线 |
|---|---|---|
| 使用对象 | AI/MCP客户端 | 第三方合作平台后端 |
| 访问形式 | JSON-RPC工具发现/调用 | REST API及数据推送 |
| 应用凭证 | 下载客户端示例动态注册public client | COROS审核发放clientId/clientSecret |
| 授权结果 | MCP专用Token，工具权限实时验证 | access_token/refresh_token/openId |
| 运动读取 | querySportRecords工具，当前保存原始快照 | /v2/coros/sport/list，文档给出结构化字段与单位 |
| 新运动接收 | 当前MCP说明无Webhook，使用轮询 | 可配置运动/日常数据HTTPS推送 |
| 历史窗口 | 独立按MCP工具规则验证 | 每次最多30天，最早当前日期前三个月 |
| Token刷新 | 示例返回新的Token集合 | 文档刷新延长当前Token有效期，响应result/message |

两者是不同授权与协议路线，clientId、Token、端点、刷新行为及授权验证不能混用。之前MCP的网络EACCES不证明它的功能不合适，也不证明改用Open API后网络一定可用。

## 已核实接口

测试基础地址：https://opentest.coros.com；正式：https://open.coros.com。

| 官方路径 | 功能与要求 |
|---|---|
| GET /oauth2/authorize | client_id、编码的redirect_uri、state、response_type=code；回调核对state，code单次/30分钟有效 |
| POST /oauth2/accesstoken | form-urlencoded：client_id/client_secret/code/redirect_uri/grant_type；两步回调地址完全一致；返回access_token/refresh_token/openId/expires_in |
| POST /oauth2/refresh-token | form-urlencoded；文档延长当前accessToken有效期，示例仅result=0000/message=OK，不是MCP新Token响应 |
| POST /oauth2/deauthorize | header token；成功后两类Token均无效 |
| GET /coros/bindState | token/openId；bindState与Token是否过期无关，不能单凭1就标记数据API可用 |
| GET /coros/userinfosim | token/openId；用户信息及累计跑步字段，可用于校验授权 |
| GET /v2/coros/sport/list | token/openId/startDate/endDate，yyyyMMdd；每次最多30天且不早于前三个月 |
| GET /v2/coros/sport/detail/fit | token/openId/labelId/mode/subMode；补充运动摘要与FIT地址 |
| GET /coros/daily/query | 30天/前三个月窗口；夜间HRV用ppgHrv，睡眠详情需另开权限 |

文档还包含训练日程、训练课程、路线上传及运动上传API。当前不实现写入；权限与实际API响应必须单独验证。

## 数据处理设计

1. 用户授权的是COROS云账号数据，不能称为与手表蓝牙配对。用户运动需先同步至COROS云端。
2. 列表data为数组，labelId为运动ID，保留字符串以免大整数损失。用内部user_id/provider_code/external_activity_id去重；COROS openId是平台用户标识，与内部账号ID分开。
3. distance单位米；duration示例为秒，但列表字段表未单列，应按真实返回核实再用；startTime/endTime Unix秒，保存UTC；startTimezone/endTimezone为15分钟制，32对应UTC+8。
4. 优先使用speedValue+speedType；type3为秒/公里，type1为公里/小时×100。字段缺失/未知不能将avgSpeed统一猜作配速。附录跑步：8/1室外、8/2室内、15/1越野、20/1操场；内部分类按确切映射/覆盖能力设计。
5. calorie为小卡，内部若用kcal须/1000；用户资料runCalorie为大卡，不能混用。缺失值保持NULL。
6. 运动列表没有承诺完整心率/GPS采样曲线，后续下载解析FIT补充；不要把FIT下载地址接口当成已解析曲线。
7. fitUrl包含签名/参数，完整保留并及时下载；有效期未统一约定，不截断/重拼或当永久存储地址。组合运动使用各单项FIT；下载校验与解析另成独立子任务。
8. 初次读取前三个月按不超过30天窗口切片，不宣称能同步多年历史；超过窗口的既有记录仍保留本地，其他合法历史获取方式另行评估，不擅自开始文件导入。
9. 同时检查HTTP状态与result，0000成功，5006授权失效、30009无权限；默认每clientId每分钟1000次，429有界退避。文档没有明确分页参数，不能自行发明page/limit或无限回溯。

## OAuth回调与自动同步

OAuth申请要求回调域名与实际redirect_uri匹配；文档并未保证localhost/127.0.0.1可注册，需与COROS确认。OAuth回调是用户浏览器重定向，和服务端推送回调的网络要求分开评估。若localhost不获批准，先设计获批准的域名/HTTPS回调方式，不擅自启动外网隧道或部署。

主动拉取可先在本机后端实施，不要求仅为拉取就部署Webhook。要接收COROS服务端推送则需公开可达HTTPS接收接口，单纯localhost不够；校验请求头client/secret及官方token+timestamp+nonce字典序拼接SHA1签名，并补重放防护和幂等，按文档确认成功响应。文档约每5分钟推送（可调整）、失败重试两次，失败24小时后不再推送，需用受限窗口拉取补偿。

## 现有代码处理及下一步

- 本次仅评估与记录：保留MCP代码、schema4、用户账号、设备配置、凭证与原始快照；不改应用代码/数据，不将现页面标为Open API已接入，不启动或重启用户IDEA后端。
- 可复用：用户隔离、Device配置、统一响应、H2/备份、AES-GCM、亮暗UI和IDEA本地配置加载。
- 后续新增独立Open API Provider/授权/REST适配器，在配置或授权元数据中区分接入路线；旧MCP Token不作为Open API Token使用，也不能覆盖或误读旧凭证。
- 第一步确认应用凭证状态、个人申请资格、获批回调/环境/权限；第二步实现Open API授权与真实用户信息验证；第三步真实运动列表→标准化H2去重→记录页展示；第四步独立实现FIT细节及自动增量；Webhook与训练推送按需要另批验收。

当前没有确认凭证，因此正式Open API调用/个人申请通过/历史数据可获取都未验证。文档核实不是运行测试，也不代表高驰绑定完成。
