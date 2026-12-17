# Database

Batch005 schema3：原五表保留，新增running_activity（用户、来源UUID、时间、距离/时长、心率/步频/爬升/热量、NULL设备字段、版本/删除）及来源/用户索引。MANUAL不冒充设备来源；记录重启/新旧备份通过，不引MySQL/Redis。

Batch004 schema2已实施：保留sys_user/sys_setting，sys_user新增password_hash，新增user_device_config/device_authorization/provider_sync_log及权限/日志索引与约束。无003 profile/跑步表，正式库不种演示设备。配置/log H2重启与新旧备份恢复已验证。

原文件路径、单实例、无MySQL/Redis及密钥/数据不入Git的原则保留；下方002为历史。凭证密文结构存在但没有实际平台Token写入口。

Batch002已使用H22.2.224文件库，正式路径data/h2/ai_running_studio.mv.db。schema.sql/data.sql由SpringBoot唯一自动执行，均幂等；只有sys_user/sys_setting及唯一索引，没有业务运动表。当前未引入Flyway。

不要求或连接MySQL/Redis。数据库文件、备份、测试库、恢复目录均位于ignored data下；密码在环境或ignored .runtime本机配置，不入仓库。正式库写入/重启/读回和备份/隔离恢复已验证；原地恢复采用README停机流程。

备份data/backups包含database.zip及manifest.json，当前只有基础表，无运动原始文件。每日任务只追加，不自动删除备份；保留清理和未来Flyway迁移需单独验证。
