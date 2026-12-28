-- V009 赛道档案字段（2026-12-28 赛事详情优化）：赛道介绍 / 累计爬升 / 关门时间，
-- 管理端赛事维护可填，空值前端显示「待官方确认」，不编造。
-- 启动自动执行、无需手动跑（登记于 schema_migration）。
-- ADD COLUMN 的 IF NOT EXISTS 由 MysqlSchemaInitializer 查 information_schema 兜底，
-- MySQL 5.6/5.7/8.0 通用。
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS course_intro VARCHAR(1000);
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS elevation_gain VARCHAR(50);
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS cutoff_time VARCHAR(50);
