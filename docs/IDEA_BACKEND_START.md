# IDEA 启动和调试后端

后端通常由用户在 IDEA 中自行启动/重启。用户随后明确授权开发需要时可启停项目后端进行测试，测试结束关闭；仍不停止其他程序。一个 H2 文件只允许一个后端进程访问，保持 AUTO_SERVER=FALSE，不通过改变文件锁绕过冲突。

## IDEA 设置

1. 打开 `F:\project\paochong\backend\pom.xml`，按 Maven 项目导入，执行 Reload All Maven Projects。
2. Project SDK 和运行配置 JRE 使用已安装的 Java 17。Maven 项目采用 Spring Boot 3.5.7。
3. 运行 `com.running.studio.RunningStudioApplication` 的 main；项目内也提供 `.run/AI Running Studio Backend.run.xml`，支持 IDEA Community 普通 Application 配置。
4. Working directory 设置为 `F:\project\paochong\backend` 或项目根目录。运行配置使用 `studio` 模块；如果 IDEA 导入后模块名称不同，请选择实际 Maven 后端模块。
5. 默认 profile 为 dev，无需填写数据库密码或第三方密钥。可选 VM options：`-Dfile.encoding=UTF-8 -Duser.timezone=UTC`。
6. 启动日志应显示 Tomcat 8080、H2 文件 `F:/project/paochong/data/h2/ai_running_studio` 与 Started RunningStudioApplication。先打开健康接口，再到前端测试。

真实测试地址：

- 前端设备页：http://localhost:5173/devices
- 后端健康：http://localhost:8080/api/health
- 系统信息：http://localhost:8080/api/system/info

IDEA 启动成功后日志直接显示在 Run/Debug 窗口。前端保持 Vite 5173，`/api` 代理仍访问8080，原本地用户密码保持不变。停止/重启通过 IDEA 按钮操作，等待旧进程退出再启动新进程。

## 修复说明

此前脚本 `runtime.mjs` 读取 `.runtime/backend-secret.json` 后将 STUDIO_DB_PASSWORD 注入子进程；IDEA直接启动没有这个步骤。实际复现异常链：ActivityController → ActivityService → Mapper/sqlSessionTemplate → SQL初始化 → H2 Wrong user name or password [28000-224]。

本次新增 LocalDevelopmentEnvironment，在 Spring 配置加载后、DataSource 初始化前，仅 dev profile 自动定位项目根目录，读取已有 Git 忽略文件：

- `.runtime/backend-secret.json`：原数据库密码。
- `.runtime/credential-key.json`：原第三方凭证主密钥与标识。

不在日志或运行配置中输出/写入秘密，不生成替代密钥、不删除数据库。环境变量和显式 Spring 配置具有更高优先级。prod/test，以及包含prod/test的混合profile，不加载本地秘密。两个本地文件需要继续保留并安全备份，数据库快照不包含原密钥。

## 常见启动问题

- **Wrong user name or password**：先确保已 Reload Maven，实际使用本次编译的main/resources；清除IDEA中错误/旧的STUDIO_DB_PASSWORD或spring.datasource.password覆盖值，让dev加载原本地文件。不能随意更改现有库密码。
- **Database may be already in use / 端口8080占用**：确认是否另一个IDEA实例或脚本后端仍在运行。只停止自己的旧后端，不终止其他程序，不改变H2锁配置。
- **Cannot read local development credentials / Original credential-key.json is missing**：恢复原`.runtime`凭证文件，或提供对应原环境变量；不要删库或生成新密钥。
- **找不到 db/schema.sql**：Reload Maven；pom已配置`../database`为资源目录，重新Build后target/classes/db应有schema.sql与data.sql。

脚本仍支持明确手动启动，但不要与IDEA同时运行。若脚本管理的旧服务还在运行，在项目根执行 `node scripts/services.mjs stop backend`；脚本会核对PID，拒绝停止不属于它的IDEA进程。日常前端单独启动：`node scripts/services.mjs start frontend`。

## 验证范围

本次使用 backend 工作目录、完整编译class路径、真实 main、Java17且不注入数据库/主密钥环境变量进行直接启动和重启验证，访问真实H2和前端代理，完成后停止测试进程，把8080留给用户。没有自动操作IntelliJ界面；IDEA实际导入和点击启动由用户确认。完整输出在logs/test/IDEA_start*，测试报告保存实际结果。
