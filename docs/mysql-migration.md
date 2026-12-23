# MySQL 迁移说明（mysql_update 分支）

数据库已从 H2 文件库全面迁移到 MySQL 8（utf8mb4），不保留 H2 生产路径。

## 本地首次启用

1. 安装 MySQL 8，建库建用户：
   ```sql
   CREATE DATABASE paochong CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   CREATE USER 'paochong'@'localhost' IDENTIFIED BY '你的密码';
   GRANT ALL ON paochong.* TO 'paochong'@'localhost';
   ```
2. 执行建库 SQL 一次（全部表 + 种子数据）：
   ```
   mysql -u paochong -p paochong < backend/src/main/resources/sql/mysql_master.sql
   ```
   不手动执行也可以：后端首次启动发现空库会自动执行 master 并登记 V001。
3. 有 H2 旧数据要搬：按 `scripts/migrate-h2-to-mysql/README.md` 跑全量迁移
   （自动枚举全部表逐表搬运 + 行数对照，保留原 ID，凭证密文原样搬）。
4. 设置环境变量后启动后端：
   - `STUDIO_DB_USER` / `STUDIO_DB_PASSWORD`（必填，密码不要写进仓库）
   - `STUDIO_DB_URL`（可选，默认 `jdbc:mysql://127.0.0.1:3306/paochong?...`）

## 后续 SQL 增量机制

- 脚本目录：`backend/src/main/resources/sql/`
- `mysql_master.sql` = V001 基线；后续改动新增 `V002__说明.sql`、`V003__说明.sql`…
- 后端启动时查 `schema_migration` 登记表，只自动执行未执行过的增量并登记，
  拉取新代码后不用手动记执行过哪些、不会重复执行。
- 已发布的增量文件不要再改内容，改动请新增下一个序号。

## 备份

- 后端每日备份改为 JDBC 导出全部表为可回放 SQL（`data/backups/<时间>/database.zip`
  内含 `database.sql` + `manifest.json` 逐表行数与 sha256）。
- 恢复：先启动后端建好表结构，再把 `database.sql` 导入目标库。
- 正式部署仍建议同时开 mysqldump 定时备份或云数据库自动备份。

## 集成测试

- 测试用独立库 `paochong_test_main`（先建库），连接参数走环境变量
  `STUDIO_TEST_DB_URL` / `STUDIO_DB_USER` / `STUDIO_DB_PASSWORD`；
  `TestDatabase` 另建 `paochong_test_*` 独立库，需账号有建库权限。
- 云端环境 TCP 受限时可用 MariaDB 驱动 + Unix socket 跑测试
  （`STUDIO_TEST_DB_DRIVER=org.mariadb.jdbc.Driver` 等，见 TestDatabase 注释），
  生产仍为 MySQL Connector/J + MySQL 8。
