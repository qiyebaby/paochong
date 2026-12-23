# Database

已迁移到 MySQL 8（utf8mb4），不再使用 H2 文件库。

- 建表/种子 SQL：`backend/src/main/resources/sql/mysql_master.sql`（V001 基线，执行一次）
- 后续增量 SQL：同目录 `V002__*.sql` 起，后端启动自动执行未登记的增量（登记表 `schema_migration`）
- H2 旧数据全量迁移：`scripts/migrate-h2-to-mysql/`（先执行 master 建库，再搬数据）
- 连接配置：环境变量 `STUDIO_DB_URL` / `STUDIO_DB_USER` / `STUDIO_DB_PASSWORD`
