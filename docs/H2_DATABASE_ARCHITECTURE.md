# H2 文件数据库架构与配置方案

## Batch005当前schema3

新增running_activity及用户/时间/来源索引和唯一约束，原五表/密码/配置保留。MANUAL仅用户填写，其他来源留未来导入；仅摘要，不增采样/路线表。H2和依赖不变，无MySQL/Redis。

新表纳入备份tableCounts，恢复兼容1/2/3，旧schema2正式备份恢复已验证。活动保存/完整重启/备份校验测试通过，正式库不插演示记录。003个人设置/统计仍暂缓，006解析未执行。

## Batch004实际更新

0.4.0/schema2：原用户/设置保留，新增设备配置/授权元数据/同步日志及本地密码哈希。H2文件不变；仅增量SQL、无Redis/MySQL。升级前旧Jar及schema1正式备份保留，恢复工具兼容1/2并校验新增表；配置/log隔离文件库重启和新旧恢复通过。

实际平台未接入，正式库无演示设备或成功日志。备份含本地密码哈希和未来凭证密文，仍需独立保管数据库凭证/未来主密钥；当前不需要平台密钥。下面设计与002历史以本节和实际schema为准。

## Batch002现行实现覆盖（2026-12-11）

用户正式授权Batch002并暂不启用Redis。正式路径为data/h2/ai_running_studio.mv.db，备份data/backups、隔离恢复data/restore；SpringBoot3.5.7/MP3.5.14/MyBatis3.5.16/H22.2.224已通过9项Maven测试和真实进程级持久化验证。application.yml统一管理连接，Node启动器注入绝对目录和本机随机凭证。

基础建表仅sys_user/sys_setting，SpringBoot spring.sql.init唯一幂等入口，schema.sql/data.sql不重复插入、不覆盖数据。未引入Flyway或Redis（ADR016/023），以后复杂迁移再评估；H2 Console始终关闭。在线备份服务使用BACKUP TO，每日03:00 UTC调度；离线维护命令可手动备份并隔离恢复验证，正式库备份和恢复验证已实际执行通过。

当前自动备份只追加，不自动删除；原7日/4周/6月保留方案待验证后实施。恢复工具只做隔离校验，原地替换须正常停机、保留原文件与凭证后按操作说明执行。本批次无运动原始文件，不声称已实现未来文件全量快照。

以下内容为设计阶段历史参考，旧storage/data/Flyway配置不应直接用于当前启动；以backend/src/main/resources/application.yml和README命令为准。

日期：2026-12-11。用户授权的技术选型修订，仍停留在 Batch 001 后的设计确认阶段。未创建 pom.xml、后端 application.yml、数据库文件或迁移脚本，未启动 Batch 002。

## 适用性结论

H2 文件模式适合当前个人、单机、单后端进程的跑步训练平台：随 Java 应用部署，支持 JDBC、事务、索引和关系约束，无需另行安装数据库服务。多个 Web 页面通过同一个后端访问，并不要求多个进程打开数据库文件。运动记录、用户设置、设备授权密文、AI 分析和训练计划可继续使用统一实体模型。

主要边界是单实例和本机磁盘：不把 H2 当作多节点共享数据库，不放入网络盘/云盘同步目录，不同时运行两个后端打开同一数据库。连接池允许同一进程内多个连接，但大批量采样写入需要分批、短事务和索引设计。H2 不等于测试专用数据库，也不等于无限可扩展的服务数据库。

按每周 5 小时、1Hz 采样估算，约 93.6 万采样/年；实际频率、索引、JSON 和原始文件决定磁盘增长。初期优化批量导入、按用户时间检索、按 activity_id/sample_time 查询、分段降采样和预聚合，不将全部采样返回浏览器。未知数据量不能承诺性能或固定容量上限。

## 数据路径与进程

```text
Spring Boot 3（单进程）
  Spring Security → Controller → Service → Mapper / MyBatis-Plus
                                             ↓ JDBC / HikariCP
                                       H2 2.x / MVStore
                                             ↓
F:/project/paochong/storage/
  data/h2/ai-running-studio.mv.db
  fit/、tcx/、gpx/、exports/
  backups/<时间戳>/database.zip + files/ + manifest.json
  restore/<恢复任务>/  （恢复校验时临时使用的指定工作目录）
```

- 默认 JDBC URL：`jdbc:h2:file:F:/project/paochong/storage/data/h2/ai-running-studio;DB_CLOSE_ON_EXIT=FALSE;AUTO_SERVER=FALSE;LOCK_TIMEOUT=10000`。
- `file:` 明确文件模式；URL 中不写 `.mv.db` 后缀，H2 自动生成。禁用 `mem:`、空 URL 和内存回退。
- 数据目录通过 AI_RUNNING_DATA_DIR 覆盖，启动前规范化成绝对路径，验证父目录、写权限及可用磁盘，拒绝 temp/target/build/dist 等目录。相对路径不交给 H2 解析，不依赖启动工作目录。
- 第一次自动创建指定数据库；后续通过初始化标记及实际文件检查避免路径错误导致误建空库。已初始化标记存在而文件缺失时阻止启动并提示恢复。不可因迁移失败自动删除或重新建库。
- 保留 H2 默认文件锁；AUTO_SERVER 关闭，不开启 H2 TCP。其他后端进程遇到占用时明确失败，不能改用另一路径或内存模式绕过锁。
- HikariCP 初始最大连接 5、最小空闲 1，连接超时 10s；锁等待 10s 是初始配置，Batch 002 以实际导入/查询验证。数据库启动/文件损坏报错不对前端暴露敏感路径及账号。
- DB_CLOSE_ON_EXIT=FALSE 遵循 Spring 管理生命周期；正常停止由 Spring 关闭连接池和数据库连接。退出/异常停止恢复需专门测试。H2 Console 默认关闭，开发需要时另行配置本机访问及认证，不能对外开放。

## Spring Boot 配置草案（文档示例，未部署）

```yaml
app:
  data-dir: ${AI_RUNNING_DATA_DIR:F:/project/paochong/storage/data}
spring:
  datasource:
    url: jdbc:h2:file:${app.data-dir}/h2/ai-running-studio;DB_CLOSE_ON_EXIT=FALSE;AUTO_SERVER=FALSE;LOCK_TIMEOUT=10000
    driver-class-name: org.h2.Driver
    username: ${AI_RUNNING_DB_USERNAME:running_studio}
    password: ${AI_RUNNING_DB_PASSWORD}
    hikari:
      maximum-pool-size: 5
      minimum-idle: 1
      connection-timeout: 10000
  sql:
    init:
      mode: never
  flyway:
    enabled: true
    locations: classpath:db/migration/h2
    clean-disabled: true
    baseline-on-migrate: false
    validate-on-migrate: true
  h2:
    console:
      enabled: false
mybatis-plus:
  global-config:
    db-config:
      id-type: assign_id
```

凭证由本机受限配置或环境注入，不写入仓库或日志；缺少密码时明确提示安全配置，不使用默认空密码。示例里的目录必须经过预检后作为统一配置，不允许另外一套备份路径推导规则。H2 数据库密码本身不等于文件加密，第三方 Token/AI Key 仍由后端 AES-GCM 加密；主密钥独立于数据库保存。

MyBatis-Plus 分页使用 `PaginationInnerInterceptor(DbType.H2)`；3.5.9+ 的分页解析器依赖按所选版本配置 `mybatis-plus-jsqlparser`，版本与 MP 一致。仅使用 boot3-starter，避免叠加另一个 MyBatis starter 或手动替换 mybatis-spring。

Flyway 是唯一自动 DDL 入口，Spring Boot 启动时执行迁移；`spring.sql.init.mode=never` 不妨碍 Flyway。database/migration/h2 是源文件目录，构建时作为资源放入 classpath:db/migration/h2；schema.sql 仅结构说明，不重复初始化。未来增加 PostgreSQL/MySQL 方言迁移目录，Flyway 已应用脚本不可改写。

## 兼容性检查及证据边界

当前项目无 pom.xml，因此没有“现已运行的 Spring Boot/MP 精确版本”。已有 JDK17.0.12 可用。外网访问 H2、Spring、MP 官方站和 Maven 元数据连接失败，没有取得当期最新版或完成依赖解析。

本地 Maven 缓存提供的发布 POM 已读取：

| 静态参考组合 | 检查结果 | 实际验证范围 |
|---|---|---|
| Spring Boot BOM 3.5.7 | 管理 H2 2.3.232、Flyway 11.7.2 | 本地缓存POM属性已解析，非运行测试 |
| MP boot3-starter 3.5.14 | 依赖 mybatis-spring 3.0.5、MP自动配置；发布POM导入Boot 3.4.1 BOM | 选择正确Boot3 starter；不是承诺仅支持3.4.1 |
| 该Boot 3.4.1 BOM | 同样管理H2 2.3.232 | 支持依赖版本设计的一致性审查 |
| H2 与 MyBatis-Plus | JDBC驱动/SQL方言机制匹配；本地DbType检查输出包含H2 | javap同时出现访问异常，不能标成成功编译检查 |

参考 BOM SHA256：`EFCCE6C6E098A6FD34F7DFC8B5EB74AA340054B3670A1F11245B0382EF7CA42C`。依赖审查原始记录见 logs/test/BATCH_001_H2_compatibility.json。

建议版本策略：Spring Boot 3.5.x、匹配的 MyBatis-Plus 3.5.x boot3-starter；H2 和 Flyway跟随所选Boot BOM，不手工混搭旧H2 1.4或任意覆盖版本。3.5.7/3.5.14/2.3.232是可追溯的本地参考，不是当期最新版承诺或最终锁定组合。Batch 002 先确认可获得且适用的补丁版本，再 dependency:tree、编译测试及文件库集成测试；不引入Boot4改变既定架构。

设计结论：无须更改Entity/Mapper/Service分层，H2作为候选符合技术架构；实际依赖组合运行兼容性待Batch002完成，不以静态POM检查替代测试。

待联网复核的官方来源：

- https://h2database.com/html/features.html
- https://h2database.com/html/tutorial.html
- https://h2database.com/html/commands.html
- https://docs.spring.io/spring-boot/3.5/how-to/data-initialization.html
- https://baomidou.com/getting-started/install/
- https://baomidou.com/plugins/pagination/

## SQL与模型可迁移性

- 保留总规范中各实体、Mapper、Service和用户隔离关系；统一主键BIGINT，由ASSIGN_ID生成，接口按字符串输出避免JavaScript整数精度丢失。
- 常用列采用BIGINT、INTEGER、DECIMAL、VARCHAR、BOOLEAN、TIMESTAMP等标准类型；时间统一UTC并验证JDBC转换/时区边界；距离m、时长s、配速s/km保持不变。
- 原始JSON/训练结构通过Jackson和TypeHandler处理，业务不依赖数据库JSON函数；H2 CLOB与未来数据库TEXT/JSON类型差异仅在DDL及TypeHandler适配，不要求DDL逐字跨库兼容。
- 禁止MySQL专属反引号、ENGINE/CHARSET/UNSIGNED、DATE_FORMAT、IFNULL、ON DUPLICATE KEY；使用标准SQL、COALESCE及参数绑定。时间范围在Java计算成起止边界后查询，避免方言日期函数。
- 幂等依靠唯一约束、事务和明确重复键处理，不依赖某个数据库upsert语法。并发重复导入需验证唯一约束异常映射及事务边界。
- 分页/批量SQL与DB类型适配集中在Mapper和配置层，Service只表达业务。显式字段和索引，避免关键字命名与大小写歧义。
- H2原生模式，不启用MODE=MySQL。未来迁移另建方言DDL及目标数据库集成测试，不能只用H2测试宣称目标数据库兼容。

## 备份与恢复

默认每日备份，重大导入后可追加；所有结构迁移/H2引擎升级前强制备份。默认保留7日、4周、6月，只有成功校验的副本才计入保留策略。任务元数据记录状态、异常、校验结果和大小，失败不显示成功。主备份目录storage/backups；可配置另一块本地磁盘或外部离线存储，同盘备份不能覆盖磁盘损坏场景。

在线流程：进入维护窗口→暂停导入/同步/计划写入并等待相关事务完成→通过专门备份服务执行H2 `BACKUP TO`生成ZIP→复制原始文件及数据库引用文件→记录版本、哈希和manifest→校验→退出维护状态。只接受受控目录与生成的备份标识，不允许用户输入任意SQL或文件路径。ZIP先写临时任务名，成功后标记为完整备份；与数据库关联的文件在整个快照窗口内不可增删。

禁止运行中直接复制.mv.db作为一致备份。冷备需完全关闭后端和连接，确认文件锁释放，再复制数据库文件及原始文件。SHA256验证字节完整性，还需恢复演练证明可打开且记录/文件关联正确。

恢复流程：选择已完成备份→检查manifest/版本/哈希→独立storage/restore任务目录解压→用匹配H2版本校验schema、关键表计数及文件引用→用户确认替换→停止后端并保留当前数据库及文件完整副本→替换→重启健康与记录查询验证。恢复失败回滚到替换前副本；禁止直接覆盖运行中的数据库。解压验证路径，防止ZIP路径穿越。

恢复与主密钥：匹配的Token/AI主密钥必须从独立安全存储恢复，否则密文无法解密；数据库快照不包含可公开的明文主密钥。导出包只供受限本机操作。逻辑导出H2 `SCRIPT TO`用于引擎升级/逻辑重建，执行前暂停写入、验证目标版本，不作为跨数据库自动通用SQL。

Batch002需完成至少一次真实文件库备份→隔离恢复→对照校验的完整演练，并测损坏包、缺失文件、版本不符、运行中恢复被拒绝和失败回滚。

## 数据量增长与扩展路径

1. 个人使用初期：H2文件库，按用户/日期及活动采样索引，采样分批写入，图表按分辨率降采样，日/周指标预聚合。
2. 长期积累：监测文件大小、磁盘余量、备份/恢复耗时、锁等待和接口P95；以100万/500万/1000万采样为候选基准规模进行实际测试，设定可接受性能后决定归档策略。
3. 多用户、高并发、长期大量采样或多后端部署：迁移独立PostgreSQL或MySQL数据库，通过新profile/方言配置接入；目标由用户确认，不重新启用安装MySQL8的当前要求。
4. 迁移执行：暂停写入→备份→按业务表顺序批量导出导入→保留ID/UTC单位/NULL/唯一约束→校验计数、抽样统计、JSON及凭证密文→切换连接→保留原H2只读回退副本。使用目标数据库专门集成测试；不混合不同设备指标口径。

本次仅落盘上述设计。数据库文件初始化、Flyway、备份恢复服务和SQL迁移在用户确认后由Batch002开始实施。
