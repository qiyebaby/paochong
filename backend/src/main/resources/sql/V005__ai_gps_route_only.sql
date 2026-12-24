-- V005 AI 用户 GPS 默认开启、只显示纯轨迹（2026-12-24）。
-- 存量 AI 用户一次性刷为 share_gps=TRUE + gps_display_mode='ROUTE_ONLY'；
-- 只动 ai_user_config 中的 AI 用户，真实用户设置不变。
-- 之后 AI 用户自行修改共享设置不再被覆盖（本脚本只执行一次，登记于 schema_migration）。
-- MySQL 5.6/5.7/8.0 通用。

-- 已有共享设置行的存量 AI 用户：刷 GPS 开放 + 纯轨迹，其他共享项保持不变。
UPDATE running_data_sharing s
JOIN ai_user_config c ON c.user_id = s.user_id
SET s.share_gps = TRUE, s.gps_display_mode = 'ROUTE_ONLY';

-- 缺共享设置行的存量 AI 用户：按 AI 默认补建（全共享、GPS 开启、纯轨迹、历史 30 天）。
INSERT IGNORE INTO running_data_sharing(user_id,share_activity,share_detail,share_heart_rate,share_running_dynamics,share_gps,share_history,share_history_days,gps_display_mode)
SELECT user_id,TRUE,TRUE,TRUE,TRUE,TRUE,TRUE,30,'ROUTE_ONLY' FROM ai_user_config;
