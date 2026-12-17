# Batch 008 提前接入：高驰授权与原始读取子任务

用户已最终确认只用官方MCP，本文件就是当前实现设计。Open API分析留历史参考，其申请/回调及适配任务本阶段不实施，不再等待应用凭证。MCP可读真实数据、无需Open API clientSecret或模型API Key；下一步本人授权/首次原始读取验证，后续规范记录映射和增量仍需独立实施。

用户授权“开始对接”，优先于006/007。003保持设计已完成、实施暂缓，原设计不覆盖。

## 范围与状态

本次实现官方浏览器授权、后端凭证、区域选择、实时工具校验、三个只读工具及 H2 原始快照。版本0.8.0，schema4。本地实现/回归完成后待本人联网授权验收；完整008的规范化记录、增量定时同步仍未完成。

## 页面布局

保留 Vben 风格蓝白后台和亮暗主题。设备行新增“绑定 / 高驰数据”，抽屉依次展示地区与绑定按钮、待授权会话/官方页面入口、验证按钮、工具/日期/数量、原始结果、本地最近20份快照。无授权时读取按钮禁用，异常明确显示，不出现模拟已连接状态。

## 数据库

- device_authorization 增量 client_id/issuer/mcp_url；Access/Refresh Token AES-GCM 加密，已有用户关联、过期时间与状态沿用。
- coros_login_session：用户/配置关联、加密待授权载荷（PKCE verifier/state/pollToken等）、官方 loginUrl、过期时间/轮询间隔、PENDING/VERIFYING/COMPLETED/FAILED/EXPIRED 状态、时间与提示。完成/失败/到期清除待授权载荷和链接。
- coros_data_snapshot：用户/配置关联、工具名、参数JSON、原始响应JSON、RAW_CAPTURED状态和采集时间；按用户/配置/时间索引。未核实字段不转写 running_activity。
- schema.sql/data.sql唯一幂等升级入口；备份清单与恢复白名单包含新表，兼容旧schema1–3。

## 协议与扩展

根据下载官方 Python 客户端移植 CorosProtocol/CorosHttpTransport；Service校验当前用户/配置，Controller只处理请求。POST动态public client注册；PKCE S256/state；浏览器login-session/claim；严格核对官方回调地址；Token兑换/刷新；无状态MCP initialize/tools/list分页/tools/call。真实 tools/list 包含 querySportRecords 后才显示AUTHORIZED。仅开放 querySportRecords/queryDevices/queryUserInfo，训练写入拒绝。

前端不接受高驰密码、不保存Token/pollToken/verifier；授权链接仅当前用户可见。服务端HTTP不跟随重定向，官方域名/issuer白名单，日志仅方法/主机/端点/状态，无查询串/请求体/凭证。第三方401映射为本地409，避免混淆本地登录。外部请求独立120秒前端超时；服务端单次8秒连接/15秒请求超时。

ProviderRegistry保留其他平台适配器；CorosProvider声明文档能力和本次实现边界，通用“同步”仍拒绝，原始读取入口独立。后续本人真实数据到达后按实时字段/ID/单位设计规范化、去重、进行中状态及采样；不混用Partner API。

## 验收

Maven38项、前端类型/构建、真实Axios/H2 HTTP、Vue/AntD初态、原表单及主题回归、正式HTTP、备份隔离恢复。真实授权与视觉单列：当前官方外网EACCES，Java授权503；三种浏览器Target crashed。无模拟本人授权、无伪造跑步记录、无MySQL/Redis。

后续先本人连接验收，再实施008后续真实运动映射；不自动推进其他批次。
