# SQL 脚本目录

- `mysql_master.sql`：V001 全量基线（全部表 + 种子数据）。全新安装执行一次即可：
  先建库 `CREATE DATABASE paochong CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;`，
  再 `mysql -u <用户> -p paochong < mysql_master.sql`。不手动执行也可以，后端首次启动会自动执行。
- 后续增量：命名 `V002__说明.sql`、`V003__说明.sql`… 放在本目录。后端启动时查
  `schema_migration` 登记表，只自动执行未执行过的增量并登记，不用手动记、不会重复执行。
- 增量脚本写 MySQL 5.7 与 8.0 通用语法（本地有 5.7 在用；时间列统一用 `DATETIME(3)`，
  不要用 `TIMESTAMP(3)`——部分 5.7 环境对 TIMESTAMP 默认值报 1067；默认值写
  `DEFAULT CURRENT_TIMESTAMP(3)`；TEXT/LONGTEXT 不能带默认值，需要默认值的 JSON 小字段用 VARCHAR；
  不要用窗口函数/CTE/表达式默认值等 8.0 专有语法）；
  已发布的增量文件不要再改内容，改动请新增下一个序号。
- H2 旧数据迁移不在这里，见 `scripts/migrate-h2-to-mysql/`（先执行 master 建库，再搬数据）。
