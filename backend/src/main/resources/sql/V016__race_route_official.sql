-- V016 官方比赛路线（2026-12-31 AI 轨迹查询）：官网比赛路线页、逐路文字路线、
-- 全马/半马官方轨迹文件（GPX/KML/FIT/TCX）链接；确认后后端下载解析入轨迹样本。
-- 启动自动执行、无需手动跑（登记于 schema_migration）。
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS route_page_url VARCHAR(500);
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS route_description TEXT;
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS full_route_track_url VARCHAR(500);
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS half_route_track_url VARCHAR(500);
