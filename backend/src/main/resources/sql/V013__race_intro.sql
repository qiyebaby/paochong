-- V013 赛事简介（2026-12-30 AI 自带联网升级）：赛事详情顶部简介一段话，
-- AI 联网查官网提取或管理端手填，查不到留空不编造。
-- 启动自动执行、无需手动跑（登记于 schema_migration）。
-- ADD COLUMN 的 IF NOT EXISTS 由 MysqlSchemaInitializer 查 information_schema 兜底，
-- MySQL 5.6/5.7/8.0 通用。
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS intro VARCHAR(1000);
