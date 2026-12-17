# 数据库设计草案

## Batch008-D schema5：running_activity新增device_config_id/external_sport_type及id+user唯一关系；coros_sync_state保存每设备队列JSON/开关/间隔/历史天数/状态/下一运行/修订号；coros_activity_detail保存每活动/用户/设备的完整工具返回/状态/时间/重试。均参数绑定/用户关联，H2 UTC连接，备份恢复支持1–5及新表计数。生产尚未启动迁移；旧schema4完整备份保留，原记录/账号/密钥不删除。

## Batch007-A：无数据库结构变更。分析只读当前用户未删除running_activity，保留schema4及原数据/凭证/快照；按UTC范围与用户时区聚合。新增统计不存模拟指标，不依赖MySQL/Redis。

## Batch008-C 真实入库（无DDL，schema4）

沿用running_activity的user/provider/externalId唯一约束，服务端固定COROS，稳定LabelId为字符串；距离标准m、时长s、开始UTC。事务和预校验保证失败不留半批，已有完整或用户删除的记录不覆盖/恢复，缺失字段NULL。coros_data_snapshot.mapping_status记录IMPORTED/PARTIALLY_IMPORTED，provider_sync_log记录真实本地快照入库计数和说明，不伪造云端读取。

本人已保存4条快照经一致备份后入库，31960m/11171s，重复新增0/已有4、第二进程持久化通过；原授权/账号/原始快照保留。备份目录及私人证据见批次日志，不提交真实数据库/原始用户数据。未知MCP布局和运动类型不猜测入库，自动增量和详情采样未实施。

## Batch008当前结构（schema4）

沿用H2文件data/h2/ai_running_studio.mv.db，自动幂等增量，不删除原六张表/用户密码/配置/活动数据。device_authorization增加client_id/issuer/mcp_url；新增coros_login_session（复合用户/配置外键、加密授权载荷、会话/到期/状态/时间）和coros_data_snapshot（用户/配置外键、工具/参数/真实响应JSON、RAW_CAPTURED/采集时间），均有用户/配置/时间索引。具体DDL见schema.sql。

官方Access/Refresh Token及PKCE/state/pollToken载荷后端AES-GCM，加密绑定user+device+provider+keyId；原始运动/资料数据在本人受保护的快照API访问。未确认的字段不填running_activity，没有规范设备同步成功状态。

备份/恢复清单扩展八表并兼容schema1–4。升级前旧schema3快照已保留，主密钥与数据库密码独立保管且不提交Git。新9项测试覆盖Token/权限/失败/原始快照文件库重启，正式库服务重启与备份隔离验证另记批次日志。

## Batch005实际结构（schema3）

新增running_activity，保留原五表/密码/设备配置。字段与BATCH_005_DESIGN一致，用户外键、user/provider/externalid唯一、用户时间/来源索引、距离/时长非负、版本/逻辑删除；标准SQL和MP，未知数据NULL。MANUAL新记录只由用户填写，不种演示设备来源。

原schema2正式库和0.4Jar已备份；唯一幂等SQL升级3，备份表计数含running_activity，恢复支持1/2/3。活动文件库重启和schema3备份/旧schema2恢复通过，数据文件仍data/h2/ai_running_studio.mv.db，不入Git，无MySQL/Redis。

## Batch004实际结构（schema2）

保留原sys_user/sys_setting；sys_user增量password_hash，新增user_device_config、device_authorization、provider_sync_log。配置ASSIGN_ID、user_id外键/复合关系、来源枚举、版本/逻辑删除；授权配置唯一且凭证/账号字段初始NULL；日志操作/状态约束、用户请求幂等唯一及时间索引。

原正式schema1备份和旧0.2Jar已保留，0.4自动幂等增量到2；初始化标记和备份manifest读取真实版本，恢复同时支持1/2并校验表数。21测试包含设备/日志文件库重启、备份恢复和所有权，旧真实schema1备份已由新工具隔离恢复验证。

正式库不种设备演示或同步成功；设备由用户在本地登录后添加。没有003的profile/running_activity，没有MySQL/Redis。凭证结构可存AES-GCM，但本批次没有真实Token写入入口。物理库仍data/h2/ai_running_studio.mv.db，密码和数据文件不入Git。

以下保留设计阶段描述，结构已实现。

新增user_device_config、device_authorization、provider_sync_log，用户关联/版本/日志索引/密文结构见BATCH_004_DESIGN.md。当前仍只有002两表；不执行003的profile/running_activity设计。

确认后增量版本2及升级前备份、旧备份/新表校验适配；不重建H2、不引入MySQL/Redis。连接/授权/同步事实只由后端产生，正式库不种演示设备或成功记录。

## Batch002实际结构

正式文件data/h2/ai_running_studio.mv.db，H22.2.224，SpringBoot通过统一application.yml连接，schema.sql/data.sql唯一幂等初始化入口。本批次未引入Flyway（旧设计被ADR023替代），没有Redis/MySQL依赖。

sys_user：BIGINT id主键、username唯一、nickname、created_at TIMESTAMP(3)。sys_setting：BIGINT id主键、setting_key唯一、setting_value、updated_at TIMESTAMP(3)。ID采用MP ASSIGN_ID；仅首次插入local用户、studio.name及schema.version。启动不覆盖已有设置，唯一索引及重复键测试通过。

实际文件库读写、完整上下文重启、正式服务进程重启、ZIP一致备份及隔离恢复均通过。备份data/backups，恢复验证data/restore；当前仅基础表，无运动原始文件；原地恢复按停机保留原副本方案操作，不暴露HTTP恢复接口。备份只追加，自动保留清理待后续单独验证后启用，避免误删副本。

以下保留长期业务模型规划，相关表本批次未创建；旧storage/data/Flyway描述属于历史方案，以本节及实际配置为准。

用户于2026-12-11指定改用H2 Database 2.x文件模式。本次无DDL、无数据库文件、无数据修改。Batch002实现文件库及Flyway迁移；schema.sql仅结构说明，禁止重复初始化。详细配置与兼容性证据见H2_DATABASE_ARCHITECTURE.md。

| 领域 | 规划表 |
|---|---|
| 用户设备 | sys_user、user_device_binding、provider_sync_log |
| 运动数据 | running_activity、running_activity_lap、running_activity_sample、daily_health_data |
| 训练管理 | training_plan、training_workout、training_execution、device_workout_push |
| AI | ai_analysis_record、ai_conversation、ai_conversation_message、ai_model_config |

表字段参考总规范第十章，进一步增加用户运动参数、心率区间、计划版本、导入文件 hash、同步游标、任务状态及审计关联。关键索引：运动 (user_id, provider_code, external_activity_id) 唯一；列表 (user_id,start_time)；采样 (activity_id,sample_time)；健康 (user_id,provider_code,record_date) 唯一。所有用户标识、关联关系、幂等键在 DDL 与 Service 中同时约束。

使用H2原生文件库、Unicode字符串和UTC时间；采样批量插入；原始指标允许NULL；原始JSON与标准化字段并存。主键ASSIGN_ID/BIGINT，标准SQL与参数绑定；方言差异隔离在DDL/Mapper层，不用MySQL模式。敏感凭证密文保存，主密钥独立保管。迁移只前进、不自动删库；数据库凭证不入仓库或日志。

默认文件：F:/project/paochong/storage/data/h2/ai-running-studio.mv.db。配置可覆盖数据目录，须解析成明确绝对路径并预检，禁止临时/构建目录。单个后端独占数据库文件，同进程连接池初始最大5；不启用H2 TCP或AUTO_SERVER，Console默认关闭。

备份：在线H2 BACKUP TO一致ZIP，暂停关联文件写入后同步原文件、哈希及版本清单；每日、重大导入后和升级前执行，保留7日/4周/6月。恢复先在隔离目录用匹配版本校验，停后端并留旧副本后才替换，支持回滚。H2引擎升级/未来跨库迁移采用逻辑导出导入并执行独立校验。
