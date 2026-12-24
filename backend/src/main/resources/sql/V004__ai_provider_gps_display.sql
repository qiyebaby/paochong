-- V004 AI 用户数据来源品牌 + GPS 显示形式用户偏好（2026-12-24）。
-- ADD COLUMN IF NOT EXISTS 由 MysqlSchemaInitializer 查 information_schema 兜底，
-- 新装库 master 已含同列时跳过。MySQL 5.6/5.7/8.0 通用。

-- 每个 AI 用户随机绑定高驰/佳明/华为之一作为唯一数据来源。
ALTER TABLE ai_user_config ADD COLUMN IF NOT EXISTS provider_code VARCHAR(20);
-- 存量 AI 用户补分配（按 user_id 哈希伪随机，三品牌大致均分，幂等只补空值）。
UPDATE ai_user_config
SET provider_code = CASE MOD(CRC32(user_id), 3)
  WHEN 0 THEN 'COROS' WHEN 1 THEN 'GARMIN' ELSE 'HUAWEI' END
WHERE provider_code IS NULL OR provider_code NOT IN ('COROS','GARMIN','HUAWEI');
-- 存量 AI 历史记录来源同步为其绑定品牌（只动 AI 用户的手动/导入来源记录，真实用户不受影响）。
UPDATE running_activity a JOIN ai_user_config c ON c.user_id = a.user_id
SET a.provider_code = c.provider_code
WHERE a.provider_code IN ('FIT_FILE','MANUAL','LOCAL_IMPORT');

-- GPS 显示形式用户偏好：DEFAULT=跟随后台默认，ROUTE_ONLY=纯轨迹，WITH_MAP=带地图。
ALTER TABLE running_data_sharing ADD COLUMN IF NOT EXISTS gps_display_mode VARCHAR(20) NOT NULL DEFAULT 'DEFAULT';
