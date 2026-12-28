-- V008 马历详情轨迹（2026-12-28 批次2）：实测轨迹样本 + 按组别官方路线图。
-- 启动自动执行、无需手动跑（登记于 schema_migration）。
-- points_json 只存 [[lat,lng],...] 轨迹点，不含心率/时间等个人数据；
-- status: PENDING 待审核 / APPROVED 已公开 / REJECTED 已拒绝 / WITHDRAWN 已撤回，
-- 前端只下发 APPROVED 的主样本，未审核/拒绝/撤回不公开。
-- CREATE TABLE / CREATE INDEX 的 IF NOT EXISTS 由 MysqlSchemaInitializer 兜底，
-- MySQL 5.6/5.7/8.0 通用（DATETIME(3) 默认值写法与 master 一致）。
CREATE TABLE IF NOT EXISTS race_route_sample (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  race_id BIGINT NOT NULL,
  category VARCHAR(30) NOT NULL,
  source VARCHAR(10) NOT NULL,
  user_id BIGINT,
  activity_id BIGINT,
  points_json LONGTEXT NOT NULL,
  point_count INT NOT NULL DEFAULT 0,
  distance_m DECIMAL(12,1),
  status VARCHAR(12) NOT NULL DEFAULT 'PENDING',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  reviewed_at DATETIME(3),
  CONSTRAINT fk_race_route_sample_race FOREIGN KEY (race_id) REFERENCES race_event(id) ON DELETE CASCADE,
  CONSTRAINT fk_race_route_sample_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE SET NULL
);
CREATE INDEX IF NOT EXISTS idx_race_route_sample_race ON race_route_sample(race_id, category, status);
CREATE INDEX IF NOT EXISTS idx_race_route_sample_status ON race_route_sample(status, created_at);
CREATE INDEX IF NOT EXISTS idx_race_route_sample_user ON race_route_sample(user_id, race_id);

-- 按组别官方路线图（全程/半程各一张）；无组别图时前端回退 race_event.route_map_url。
CREATE TABLE IF NOT EXISTS race_route_official (
  race_id BIGINT NOT NULL,
  category VARCHAR(30) NOT NULL,
  image_url LONGTEXT NOT NULL,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (race_id, category),
  CONSTRAINT fk_race_route_official_race FOREIGN KEY (race_id) REFERENCES race_event(id) ON DELETE CASCADE
);
