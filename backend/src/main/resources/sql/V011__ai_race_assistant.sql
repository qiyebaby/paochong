-- V011 AI 赛事助手（2026-12-29 管理端 AI 赛事助手后端）。
-- ai_proposal：AI 单场补全方案（token 标识、归属管理员、24 小时过期、应用后标记 APPLIED 防重复写入）；
-- ai_operation_log：AI 写入审计（逐字段记录旧值/新值/来源）。
-- 启动自动执行、无需手动跑（登记于 schema_migration）；CREATE TABLE IF NOT EXISTS 幂等，
-- 索引内联在建表语句中，MySQL 5.6/5.7/8.0 通用。
CREATE TABLE IF NOT EXISTS ai_proposal (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  token VARCHAR(64) NOT NULL,
  actor_id BIGINT NOT NULL,
  race_id BIGINT NOT NULL,
  payload LONGTEXT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  expires_at DATETIME(3) NOT NULL,
  applied_at DATETIME(3),
  UNIQUE KEY uk_ai_proposal_token (token),
  KEY idx_ai_proposal_actor (actor_id, status),
  KEY idx_ai_proposal_race (race_id)
);
CREATE TABLE IF NOT EXISTS ai_operation_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  actor_id BIGINT NOT NULL,
  action VARCHAR(30) NOT NULL,
  race_id BIGINT,
  field VARCHAR(50),
  old_value VARCHAR(1000),
  new_value VARCHAR(1000),
  source_url VARCHAR(500),
  detail VARCHAR(1000),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY idx_ai_operation_log_race (race_id, created_at),
  KEY idx_ai_operation_log_actor (actor_id, created_at)
);
