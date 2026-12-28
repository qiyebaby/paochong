-- V010 赛事系列标识（2026-12-28 赛事详情年份切换）：管理端可填 series_key 手动归组
-- 同一赛事不同年份届次；为空时后端按名称去年份/冠名+同城自动判定（见 RaceSeries）。
-- 启动自动执行、无需手动跑（登记于 schema_migration）。
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS series_key VARCHAR(100);
