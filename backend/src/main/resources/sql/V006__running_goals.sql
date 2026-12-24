-- V006 工作台跑步目标（2026-12-24）：周/月/年目标 km 存 user_profile，NULL=未设置。
-- 周目标默认 30，与此前前端写死 WEEK_GOAL_KM=30 统一，存量用户行为不变。
-- MySQL 5.6/5.7/8.0 通用。
ALTER TABLE user_profile ADD COLUMN IF NOT EXISTS week_goal_km DECIMAL(8,2) DEFAULT 30;
ALTER TABLE user_profile ADD COLUMN IF NOT EXISTS month_goal_km DECIMAL(8,2);
ALTER TABLE user_profile ADD COLUMN IF NOT EXISTS year_goal_km DECIMAL(8,2);
