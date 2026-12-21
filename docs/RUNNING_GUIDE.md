# Batch002 本地运行与恢复

## 前端本机与局域网访问（2026-12-21）

前端开发及预览服务监听 `0.0.0.0:5173`。Vite 配置、npm 命令与项目启动器均使用该地址，启动器同时支持全地址监听的进程归属检查。可以使用 `http://localhost:5173/`、`http://127.0.0.1:5173/` 或本机 IPv4 地址（当前 `http://192.168.10.17:5173/`）。局域网其他设备使用服务器的 IPv4 地址访问，IP 变更后使用新地址。

前端 `/api` 继续代理至本机 `127.0.0.1:8080`。此次已重启前端，本机三个入口的页面及健康接口转发均返回 200，前端类型及启动脚本语法检查通过。

## Batch005当前更新（0.5.0）

运动记录http://localhost:5173/activities，详情由列表进入/activities/:id；使用原本地密码登录。可手工添加、编辑删除及筛选排序，来源MANUAL，不冒充设备；空心率/步频/VO2/采样保持未知，详情仅摘要，没有实际文件导入。

构建/启停命令沿用，runtime按0.5读取Jar，日志BATCH_005；H2schema3保留原数据并加活动表，备份恢复支持1–3。原0.4Jar/schema2备份先保留，不清空密码或设备。登录安全回跳活动页；003仍暂缓，当前005等待验收，不开始006。

## Batch004更新（0.4.0）

设备页http://localhost:5173/devices，首次进入会转本地密码设置页，至少8字符；本地密码保护配置，不是运动平台密码。原构建/启动/停止命令沿用，runtime自动按frontend版本找到studio-0.4.0.jar，服务日志为BATCH_004。

schema2新增设备/授权元数据/日志及本地密码哈希，原库保留；平台仍未接入，不进行OAuth/导入。登录会话重启后需重新登录，哈希/配置保留，主题刷新后保留。Cookie/CSRF和用户隔离开启，未登录设备API401正常。

升级前旧Jar保存于.runtime/releases，旧schema1 ZIP在data/backups；新恢复工具支持schema1/2并检查表计数。保留旧快照，不把新数据覆盖到旧库。Batch003实施暂缓，当前004等待验收，不开始005。

以下保留基础运行命令说明，当前表结构以schema2为准。

所有命令从F:\project\paochong执行，npm命令注明frontend工作目录。项目只依赖Java17、Maven、Node和H2文件，不需要MySQL/Redis。不要操作电脑原有MySQL或Redis服务。

## 构建与服务

```text
node scripts/maven.mjs package
cd frontend
npm run build
cd ..
node scripts/services.mjs start
node scripts/services.mjs status
node scripts/services.mjs stop
```

前端 http://localhost:5173（Vue路由到/dashboard）；后端系统信息 http://localhost:8080/api/system/info；健康 http://localhost:8080/api/health。后端根路径不是网页，默认受保护；接口说明见API_DESIGN.md，当前没有Swagger。

只启动/停止一端：命令末尾加backend或frontend。启动器检查端口及项目服务身份，健康服务复用；停止只处理记录且已验证归属的进程。后端通过data/backend.stop文件信号关闭Spring/Hikari，前端核对端口PID后停止。其他程序占用端口则明确失败，不结束其他程序。

默认JDK/Maven是本机已安装路径；可用STUDIO_JAVA_HOME、STUDIO_MAVEN_HOME覆盖。当前Maven用backend/maven-settings.xml的只读缓存文件镜像与项目.runtime/m2。网络恢复后可用STUDIO_MAVEN_SETTINGS指定正常settings文件，不必改系统PATH/执行策略。

## npm离线构建说明

本批次外网EACCES，开发工具cache-registry.cjs只读F:/develop/nodejs/node_cache原始压缩包，用本机5399提供安装。源包含原包清单及真实SRI，未伪造依赖。npm实际安装103包后将锁文件恢复原始registry URL，当前运行和构建不需要缓存服务，安装源已停止。

恢复联网后正常frontend目录npm ci。仍离线且需要重装时先运行node scripts/cache-registry.cjs，在另一终端使用npm install --registry http://127.0.0.1:5399 --cache ../.runtime/npm-local-cache --no-audit --no-fund，然后从根目录node scripts/normalize-lock.mjs，最后关闭缓存源。不要修改或清理原npm缓存。

## H2文件与凭证

正式数据库data/h2/ai_running_studio.mv.db，测试库data/tests，隔离恢复data/restore。STUDIO_DATA_DIR可指定明确数据目录；启动时统一传为绝对路径，正式文件不落在target/tmp。H2自动执行database/schema.sql/data.sql，创建sys_user/sys_setting；已有数据不覆盖、不重复插入。

首次Node启动器生成本机随机密码保存在ignored .runtime/backend-secret.json，后续复用；也可从STUDIO_DB_PASSWORD注入。不要把密码写到Git、截图或日志。备份与搬迁时应另行安全保管这份凭证；已有数据库而凭证丢失时不能靠生成新密码恢复。H2 Console当前在dev/test/prod都关闭。

## 备份与恢复

后端每日03:00 UTC调用BACKUP TO，生成data/backups/<标识>/database.zip及manifest.json；当前只追加、不自动清理，不含本批次尚不存在的运动原文件。7日/4周/6月自动保留清理作为后续待验证方案，不假称已启用。

离线手动命令：

```text
node scripts/services.mjs stop backend
node scripts/database.mjs backup
node scripts/database.mjs verify-backup <命令输出的备份目录绝对路径>
node scripts/services.mjs start backend
```

verify-backup先验证哈希/结构/H2版本，再恢复到独立目录，校验数据库及设置行数，不修改正式库。运行中不能直接复制.mv.db作为有效备份，也不能运行离线维护工具打开同一文件库。

实际原地恢复须由用户明确选择副本：正常停止后端，运行verify-backup，另存当前正式.mv.db及本机凭证副本，再把已验证恢复目录的ai_running_studio.mv.db复制至data/h2对应文件；启动并检查健康/设置，失败立即停止并从替换前副本回滚。当前不提供公开HTTP恢复或自动覆盖接口。

## Git记录与开发恢复

当前环境原.git只读，index.lock无法创建；没有更改权限或覆盖它。真实Git提交位于.runtime/git-snapshot，导出为git-snapshots/BATCH_002.bundle；COMMIT记录见同目录COMMITS.txt。可用git --git-dir=.runtime/git-snapshot --work-tree=. log --oneline审阅。以后原仓库可写时再通过bundle导入提交，不能把原master无提交状态误报为已提交。

恢复开发先读总规范、DEVELOPMENT_PROGRESS、DEVELOPMENT_LOG、TASK_LIST和最新Batch002日志，再执行services status检查，不重复初始化或清空H2。Batch002结束后等待用户验收，不开始Batch003。
