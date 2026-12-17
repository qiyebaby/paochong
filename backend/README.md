# Backend

Batch005 0.5.0/schema3新增activity Entity/Mapper/DTO/Service/Controller，受保护CRUD/筛选排序/摘要/详情，MANUAL固定、版本/NULL/用户隔离；Maven29测试通过。原认证/设备保留，备份恢复兼容1/2/3，无文件解析或平台调用。

Batch004发布0.4.0，设备三表/本地账号/CSRF/用户隔离/版本保护/未接入Provider及BLOCKED日志已实现，Mavenpackage21测试通过。H2schema2，新旧备份恢复兼容，无实际平台HTTP/Token/OAuth/导入接口，无Redis/MySQL。

下方Batch002记录为历史；当前构建node scripts/maven.mjs package，启动node scripts/services.mjs start backend。首次本地账号密码从页面设置，不能拿平台密码登录。

Batch002已实现Java17/SpringBoot3.5.7/MP3.5.14/MyBatis3.5.16/H22.2.224与Security，Mavenpackage含9项测试通过。只有基础只读API和两张基础表，不提前实现跑步业务。

连接由application.yml管理，Node启动器注入项目根data目录与本机凭证；spring.sql.init运行幂等schema/data SQL，H2 Console关闭；无MySQL/Redis/Flyway依赖。正式库重启读回、备份ZIP及隔离恢复已验证。

根目录执行node scripts/maven.mjs package和node scripts/services.mjs start backend；停止node scripts/services.mjs stop backend。构建工具使用现有JDK17/Maven及缓存文件镜像，不改系统PATH或PowerShell策略。环境变量STUDIO_JAVA_HOME/STUDIO_MAVEN_HOME可指定已安装工具。
