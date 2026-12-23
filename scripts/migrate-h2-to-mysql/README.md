# H2 → MySQL 全量数据迁移

一次性工具：把现有 H2 文件库的**全部表、全部行**搬到 MySQL（保留原主键 ID），
自动枚举表、逐表搬运、逐表核对行数并输出对照表。不按条数写死，你本地有多少搬多少。

## 顺序（重要）

1. 装 MySQL 8，建库建用户：
   ```sql
   CREATE DATABASE paochong CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   CREATE USER 'paochong'@'localhost' IDENTIFIED BY '你的密码';
   GRANT ALL ON paochong.* TO 'paochong'@'localhost';
   ```
2. 执行建库脚本一次（全部表 + 种子）：
   ```
   mysql -u paochong -p paochong < backend/src/main/resources/sql/mysql_master.sql
   ```
3. 停掉旧后端，备份好 H2 文件（`data/h2/ai_running_studio.mv.db`）再跑迁移。
4. 下载两个驱动 jar（只需一次，放在本目录）：
   - H2：https://repo.maven.apache.org/maven2/com/h2database/h2/2.2.224/h2-2.2.224.jar
   - MySQL：https://repo.maven.apache.org/maven2/com/mysql/mysql-connector-j/9.4.0/mysql-connector-j-9.4.0.jar
5. 编译并运行（脚本 Java 8+ 即可编译，命令行 javac 是旧版也没关系；或用项目 JDK17 的 javac 全路径。Windows 用 `;` 分隔 classpath，Linux/macOS 用 `:`）：
   ```
   javac -encoding UTF-8 H2ToMysqlMigrate.java
   java -cp .;h2-2.2.224.jar;mysql-connector-j-9.4.0.jar H2ToMysqlMigrate ^
     --h2-file F:/project/paochong/data/h2/ai_running_studio ^
     --h2-user running_studio --h2-password <H2密码，在 .runtime/backend-secret.json 的 databasePassword> ^
     --mysql-user paochong --mysql-password <MySQL密码>
   ```
   `--h2-file` 不带 `.mv.db` 后缀。MySQL 不在本机 3306 时加 `--mysql-url jdbc:mysql://主机:端口/paochong?...`。
6. 看输出：每张表一行 `H2行数 / MySQL行数 / OK`，最后「全部表行数一致，迁移成功」才算完成。
7. 设置环境变量 `STUDIO_DB_USER` / `STUDIO_DB_PASSWORD`（必要时 `STUDIO_DB_URL`），启动新后端，
   登录核对记录数、排行榜、跑团、马历收藏。

## 说明

- 目标表先清空再写入，master 种子数据会被你的真实数据覆盖；`schema_migration` 等
  MySQL 独有表不动，后端启动时会登记 V001 基线（已有业务表则不重跑 master）。
- 自增主键表搬完自动把 AUTO_INCREMENT 推到 max(id)+1，新数据不会撞 ID。
- 凭证密文原样搬运，`credential-key.json` 不变即可继续解密，设备授权不用重连。
- 迁移可重复跑（每次先清空目标表），失败修好后重跑即可；H2 源文件只读打开，不会被改。
