-- ============================================================
-- 跑虫 MySQL 全量建库脚本 mysql_master.sql（V001 基线）
-- 适用：MySQL 5.7+ / 8.0+ / MariaDB 10.6+，字符集 utf8mb4
-- 注：DATETIME(3) 默认值必须写 CURRENT_TIMESTAMP(3)，5.7 要求精度匹配（写 CURRENT_TIMESTAMP 报 1067）；
--     CHECK 约束在 5.7 只解析不生效，8.0+ 才真正校验，不影响建库。
--     TEXT/LONGTEXT 不能带默认值（5.7 报错），需要默认值的 JSON 小字段用 VARCHAR。
-- 用法（全新安装，执行一次即可）：
--   1. CREATE DATABASE paochong CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
--   2. mysql -u <用户> -p paochong < mysql_master.sql
--   3. 启动后端（会自动登记 V001 基线，之后只跑 sql/ 目录下未执行的增量 V002__*.sql 等）
-- 已有 H2 数据迁移时顺序：先执行本文件建库，再跑 scripts/migrate-h2-to-mysql 搬数据。
-- 注意：本文件面向空库顺序执行一次，不要对已有数据的库重复执行。
-- ============================================================
SET NAMES utf8mb4;
CREATE TABLE IF NOT EXISTS sys_user (
  id BIGINT PRIMARY KEY,
  username VARCHAR(64) NOT NULL,
  nickname VARCHAR(100) NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uq_sys_user_username UNIQUE (username)
);
CREATE TABLE IF NOT EXISTS sys_setting (
  id BIGINT PRIMARY KEY,
  setting_key VARCHAR(100) NOT NULL,
  setting_value VARCHAR(8000) NOT NULL,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uq_sys_setting_key UNIQUE (setting_key)
);
ALTER TABLE sys_setting MODIFY COLUMN setting_value VARCHAR(8000) NOT NULL;
ALTER TABLE sys_user ADD COLUMN password_hash VARCHAR(100);
CREATE TABLE IF NOT EXISTS user_device_config (
  id BIGINT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  provider_code VARCHAR(32) NOT NULL,
  display_name VARCHAR(100) NOT NULL,
  device_model VARCHAR(120),
  notes VARCHAR(500),
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  version INTEGER NOT NULL DEFAULT 0,
  deleted BOOLEAN NOT NULL DEFAULT FALSE,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  deleted_at DATETIME(3),
  CONSTRAINT fk_device_user FOREIGN KEY (user_id) REFERENCES sys_user(id),
  CONSTRAINT uq_device_owner UNIQUE (id,user_id),
  CONSTRAINT ck_device_provider CHECK (provider_code IN ('COROS','GARMIN','HUAWEI','XIAOMI','FIT_FILE','LOCAL_IMPORT'))
);
CREATE INDEX idx_device_owner ON user_device_config(user_id,deleted,provider_code,updated_at);
CREATE INDEX idx_device_provider_poll ON user_device_config(provider_code,deleted,enabled,user_id);
CREATE TABLE IF NOT EXISTS device_authorization (
  id BIGINT PRIMARY KEY,
  device_config_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  provider_code VARCHAR(32) NOT NULL,
  authorization_status VARCHAR(32) NOT NULL DEFAULT 'NOT_AUTHORIZED',
  platform_account_id VARCHAR(200),
  account_label VARCHAR(200),
  access_token_ciphertext LONGTEXT,
  refresh_token_ciphertext LONGTEXT,
  key_id VARCHAR(64),
  crypto_version INTEGER,
  expires_at DATETIME(3),
  scopes LONGTEXT,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  CONSTRAINT uq_authorization_device UNIQUE(device_config_id),
  CONSTRAINT fk_authorization_owner FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id),
  CONSTRAINT ck_authorization_status CHECK(authorization_status IN ('NOT_AUTHORIZED','AUTHORIZED','EXPIRED','REVOKED'))
);
CREATE TABLE IF NOT EXISTS provider_sync_log (
  id BIGINT PRIMARY KEY,
  device_config_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  provider_code VARCHAR(32) NOT NULL,
  device_name_snapshot VARCHAR(100) NOT NULL,
  operation_kind VARCHAR(32) NOT NULL,
  request_id VARCHAR(64) NOT NULL,
  idempotency_key VARCHAR(100) NOT NULL,
  trigger_type VARCHAR(20) NOT NULL,
  status VARCHAR(20) NOT NULL,
  started_at DATETIME(3) NOT NULL,
  ended_at DATETIME(3),
  total_count INTEGER,
  success_count INTEGER,
  failure_count INTEGER,
  error_code VARCHAR(64),
  error_message VARCHAR(500),
  CONSTRAINT fk_sync_owner FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id),
  CONSTRAINT uq_sync_request UNIQUE(user_id,idempotency_key),
  CONSTRAINT ck_sync_operation CHECK(operation_kind IN ('READINESS_CHECK','ACTIVITY_SYNC')),
  CONSTRAINT ck_sync_status CHECK(status IN ('NOT_STARTED','PENDING','RUNNING','SUCCEEDED','FAILED','BLOCKED','CANCELLED'))
);
CREATE INDEX idx_sync_owner ON provider_sync_log(user_id,device_config_id,started_at);
CREATE INDEX idx_sync_log_op ON provider_sync_log(user_id,device_config_id,operation_kind,started_at,ended_at);
CREATE TABLE IF NOT EXISTS running_activity (
  id BIGINT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  provider_code VARCHAR(32) NOT NULL,
  external_activity_id VARCHAR(128) NOT NULL,
  sport_type VARCHAR(32) NOT NULL,
  activity_name VARCHAR(100) NOT NULL,
  start_time DATETIME(3) NOT NULL,
  distance_m DECIMAL(12,3),
  duration_s INTEGER,
  moving_duration_s INTEGER,
  average_heart_rate INTEGER,
  max_heart_rate INTEGER,
  average_cadence INTEGER,
  total_ascent DECIMAL(12,3),
  calories DECIMAL(12,3),
  vo2max DECIMAL(6,3),
  training_load_value DECIMAL(12,3),
  notes VARCHAR(500),
  version INTEGER NOT NULL DEFAULT 0,
  deleted BOOLEAN NOT NULL DEFAULT FALSE,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  deleted_at DATETIME(3),
  CONSTRAINT fk_activity_user FOREIGN KEY(user_id) REFERENCES sys_user(id),
  CONSTRAINT uq_activity_source UNIQUE(user_id,provider_code,external_activity_id),
  CONSTRAINT ck_activity_distance CHECK(distance_m>=0),
  CONSTRAINT ck_activity_duration CHECK(duration_s>=0 AND moving_duration_s>=0)
);
CREATE INDEX idx_activity_user_time ON running_activity(user_id,deleted,start_time,id);
CREATE INDEX idx_activity_user_source ON running_activity(user_id,provider_code,start_time);
ALTER TABLE device_authorization ADD COLUMN client_id VARCHAR(200);
ALTER TABLE device_authorization ADD COLUMN issuer VARCHAR(200);
ALTER TABLE device_authorization ADD COLUMN mcp_url VARCHAR(300);
CREATE TABLE IF NOT EXISTS coros_login_session (
  id VARCHAR(64) PRIMARY KEY,user_id BIGINT NOT NULL,device_config_id BIGINT NOT NULL,
  encrypted_payload LONGTEXT,browser_login_url VARCHAR(4000),expires_at DATETIME(3) NOT NULL,
  interval_seconds INTEGER NOT NULL,status VARCHAR(32) NOT NULL,message VARCHAR(500),
  created_at DATETIME(3) NOT NULL,updated_at DATETIME(3) NOT NULL,
  CONSTRAINT fk_coros_login_owner FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id)
);
CREATE INDEX idx_coros_login_owner ON coros_login_session(user_id,device_config_id,expires_at);
CREATE TABLE IF NOT EXISTS coros_data_snapshot (
  id VARCHAR(64) PRIMARY KEY,user_id BIGINT NOT NULL,device_config_id BIGINT NOT NULL,
  tool_name VARCHAR(100) NOT NULL,arguments_json LONGTEXT NOT NULL,response_json LONGTEXT NOT NULL,
  mapping_status VARCHAR(32) NOT NULL,captured_at DATETIME(3) NOT NULL,
  CONSTRAINT fk_coros_snapshot_owner FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id)
);
CREATE INDEX idx_coros_snapshot_owner ON coros_data_snapshot(user_id,device_config_id,captured_at);
CREATE INDEX idx_snapshot_tool ON coros_data_snapshot(user_id,device_config_id,tool_name,captured_at);
ALTER TABLE running_activity ADD COLUMN device_config_id BIGINT;
ALTER TABLE running_activity ADD COLUMN external_sport_type INTEGER;
ALTER TABLE running_activity ADD CONSTRAINT uq_activity_owner UNIQUE(id,user_id);
CREATE INDEX idx_activity_device ON running_activity(user_id,device_config_id,deleted,start_time);
CREATE INDEX idx_activity_ranking ON running_activity(deleted,sport_type,start_time,user_id,distance_m,duration_s);
CREATE TABLE IF NOT EXISTS coros_sync_state (
  device_config_id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,auto_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  interval_minutes INTEGER NOT NULL DEFAULT 15,history_days INTEGER NOT NULL DEFAULT 90,
  state_json LONGTEXT NOT NULL,status VARCHAR(32) NOT NULL,next_run_at DATETIME(3),
  revision INTEGER NOT NULL DEFAULT 0,updated_at DATETIME(3) NOT NULL,
  CONSTRAINT fk_coros_sync_owner FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id)
);
CREATE TABLE IF NOT EXISTS coros_activity_detail (
  activity_id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,device_config_id BIGINT NOT NULL,
  payload_json LONGTEXT NOT NULL,status VARCHAR(32) NOT NULL,fetched_at DATETIME(3) NOT NULL,
  next_attempt_at DATETIME(3),
  CONSTRAINT fk_coros_detail_activity FOREIGN KEY(activity_id,user_id) REFERENCES running_activity(id,user_id) ON DELETE CASCADE,
  CONSTRAINT fk_coros_detail_device FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id)
);

-- schema6: independent administration and user roles. Existing owners stay unchanged.
ALTER TABLE sys_user ADD COLUMN role VARCHAR(16) NOT NULL DEFAULT 'USER';
ALTER TABLE sys_user ADD COLUMN enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE sys_user ADD COLUMN auth_version INTEGER NOT NULL DEFAULT 0;
ALTER TABLE sys_user ADD COLUMN permissions_custom BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE sys_user ADD COLUMN last_login_at DATETIME(3);
ALTER TABLE sys_user ADD CONSTRAINT ck_user_role CHECK(role IN ('ADMIN','USER'));
CREATE INDEX idx_user_admin ON sys_user(role,enabled,created_at);
CREATE TABLE IF NOT EXISTS sys_role_permission(role_code VARCHAR(16) NOT NULL,permission_code VARCHAR(64) NOT NULL,PRIMARY KEY(role_code,permission_code));
CREATE TABLE IF NOT EXISTS sys_user_permission(user_id BIGINT NOT NULL,permission_code VARCHAR(64) NOT NULL,PRIMARY KEY(user_id,permission_code),CONSTRAINT fk_user_permission FOREIGN KEY(user_id) REFERENCES sys_user(id));
CREATE TABLE IF NOT EXISTS sys_platform(code VARCHAR(32) PRIMARY KEY,name VARCHAR(100) NOT NULL,enabled BOOLEAN NOT NULL,version INTEGER NOT NULL DEFAULT 0,updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3));
CREATE TABLE IF NOT EXISTS sys_admin_audit(id BIGINT AUTO_INCREMENT PRIMARY KEY,actor_id BIGINT NOT NULL,operation VARCHAR(64) NOT NULL,target VARCHAR(100) NOT NULL,created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),CONSTRAINT fk_admin_actor FOREIGN KEY(actor_id) REFERENCES sys_user(id));

-- schema7: normalized training labels and persistent route/supplement queue.
ALTER TABLE running_activity ADD COLUMN training_code VARCHAR(40);
ALTER TABLE running_activity ADD COLUMN training_kind VARCHAR(12);
ALTER TABLE running_activity ADD COLUMN training_label VARCHAR(80);
ALTER TABLE running_activity ADD COLUMN training_label_en VARCHAR(80);
ALTER TABLE running_activity ADD COLUMN route_status VARCHAR(32) DEFAULT 'NOT_FETCHED' NOT NULL;
CREATE TABLE IF NOT EXISTS running_activity_route (
  activity_id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,status VARCHAR(32) NOT NULL,
  payload_json LONGTEXT NOT NULL,point_count INTEGER NOT NULL DEFAULT 0,
  fetched_at DATETIME(3),next_attempt_at DATETIME(3),attempts INTEGER NOT NULL DEFAULT 0,
  CONSTRAINT fk_route_activity FOREIGN KEY(activity_id,user_id) REFERENCES running_activity(id,user_id) ON DELETE CASCADE
);
CREATE INDEX idx_route_retry ON running_activity_route(user_id,status,next_attempt_at);

-- schema8: private personal profiles, manual preferences, and per-device refresh leases.
CREATE TABLE IF NOT EXISTS user_profile (
  user_id BIGINT PRIMARY KEY,avatar LONGTEXT,age INTEGER,birth_date DATE,weight_kg DECIMAL(6,2),signature VARCHAR(200),
  manual_fields VARCHAR(4000) NOT NULL DEFAULT '[]',sources_json VARCHAR(4000) NOT NULL DEFAULT '{}',
  version INTEGER NOT NULL DEFAULT 0,last_prompt_date DATE,updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_profile_owner FOREIGN KEY(user_id) REFERENCES sys_user(id) ON DELETE CASCADE,
  CONSTRAINT ck_profile_age CHECK(age BETWEEN 1 AND 120),CONSTRAINT ck_profile_weight CHECK(weight_kg BETWEEN 20 AND 500)
);
ALTER TABLE user_profile ADD COLUMN max_heart_rate INTEGER;
ALTER TABLE user_profile ADD COLUMN resting_heart_rate INTEGER;
CREATE TABLE IF NOT EXISTS user_profile_sync (
  device_config_id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
  next_attempt_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_profile_sync_owner FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id) ON DELETE CASCADE
);

-- schema8: Xiaomi Mi Fitness experimental source (unofficial QR sync).
-- ck_device_provider 已在建表时包含全部 provider，空库无需 drop 重加。

-- 手动导入（FIT/TCX/GPX）记录：一次确认导入一行。schema.sql 每次启动以 mode=always 执行，
-- CREATE TABLE IF NOT EXISTS 使已有数据库启动时自动补建。
CREATE TABLE IF NOT EXISTS manual_import_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  username VARCHAR(64) NOT NULL,
  file_name VARCHAR(500) NOT NULL,
  format VARCHAR(64) NOT NULL,
  success_count INTEGER NOT NULL DEFAULT 0,
  skipped_count INTEGER NOT NULL DEFAULT 0,
  failed_count INTEGER NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_manual_import_user FOREIGN KEY(user_id) REFERENCES sys_user(id)
);
CREATE INDEX idx_manual_import_user ON manual_import_log(user_id,created_at,id);
ALTER TABLE manual_import_log ADD COLUMN activity_id BIGINT;
ALTER TABLE manual_import_log ADD COLUMN activity_start_time DATETIME(3);

-- 跑团中心 Batch 002：跑友唯一编码（存 user_profile）、跑团相关表、数据共享设置。
-- schema.sql 每次启动以 mode=always 幂等执行，存量库自动补建；编码由后端生成回填。
ALTER TABLE user_profile ADD COLUMN runner_code VARCHAR(16);
ALTER TABLE user_profile ADD COLUMN runner_code_created_at DATETIME(3);
CREATE UNIQUE INDEX uq_user_profile_runner_code ON user_profile(runner_code);
CREATE TABLE IF NOT EXISTS running_club (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  club_code VARCHAR(16) NOT NULL,
  club_name VARCHAR(100) NOT NULL,
  club_logo LONGTEXT,
  description VARCHAR(500),
  region VARCHAR(100),
  club_type VARCHAR(32) NOT NULL DEFAULT 'GENERAL',
  join_type VARCHAR(16) NOT NULL DEFAULT 'APPROVAL',
  announcement VARCHAR(1000),
  owner_user_id BIGINT NOT NULL,
  member_count INTEGER NOT NULL DEFAULT 1,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  deleted BOOLEAN NOT NULL DEFAULT FALSE,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uq_running_club_code UNIQUE (club_code),
  CONSTRAINT fk_running_club_owner FOREIGN KEY (owner_user_id) REFERENCES sys_user(id),
  CONSTRAINT ck_running_club_join CHECK (join_type IN ('PUBLIC','APPROVAL','INVITE')),
  CONSTRAINT ck_running_club_status CHECK (status IN ('ACTIVE','DISSOLVED'))
);
CREATE INDEX idx_running_club_owner ON running_club(owner_user_id,deleted,status);
CREATE INDEX idx_running_club_browse ON running_club(deleted,status,created_at);
CREATE TABLE IF NOT EXISTS running_club_member (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  club_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  role VARCHAR(16) NOT NULL DEFAULT 'MEMBER',
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  joined_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uq_club_member UNIQUE (club_id,user_id),
  CONSTRAINT fk_club_member_club FOREIGN KEY (club_id) REFERENCES running_club(id),
  CONSTRAINT fk_club_member_user FOREIGN KEY (user_id) REFERENCES sys_user(id),
  CONSTRAINT ck_club_member_role CHECK (role IN ('OWNER','ADMIN','MEMBER')),
  CONSTRAINT ck_club_member_status CHECK (status IN ('ACTIVE','LEFT','REMOVED'))
);
CREATE INDEX idx_club_member_user ON running_club_member(user_id,status);
CREATE INDEX idx_club_member_user_club ON running_club_member(user_id,status,club_id);
CREATE INDEX idx_club_member_club ON running_club_member(club_id,status,user_id);
CREATE TABLE IF NOT EXISTS running_club_application (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  club_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  application_message VARCHAR(500),
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  reviewed_by BIGINT,
  reviewed_at DATETIME(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_club_application_club FOREIGN KEY (club_id) REFERENCES running_club(id),
  CONSTRAINT fk_club_application_user FOREIGN KEY (user_id) REFERENCES sys_user(id),
  CONSTRAINT ck_club_application_status CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED'))
);
CREATE INDEX idx_club_application_club ON running_club_application(club_id,status,created_at);
CREATE INDEX idx_club_application_user ON running_club_application(user_id,status);
CREATE INDEX idx_club_application_reviewed ON running_club_application(user_id,status,reviewed_at);
CREATE TABLE IF NOT EXISTS running_club_invitation (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  club_id BIGINT NOT NULL,
  inviter_user_id BIGINT NOT NULL,
  invitee_user_id BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  expires_at DATETIME(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_club_invitation_club FOREIGN KEY (club_id) REFERENCES running_club(id),
  CONSTRAINT fk_club_invitation_inviter FOREIGN KEY (inviter_user_id) REFERENCES sys_user(id),
  CONSTRAINT fk_club_invitation_invitee FOREIGN KEY (invitee_user_id) REFERENCES sys_user(id),
  CONSTRAINT ck_club_invitation_status CHECK (status IN ('PENDING','ACCEPTED','REJECTED','EXPIRED','CANCELLED'))
);
CREATE INDEX idx_club_invitation_invitee ON running_club_invitation(invitee_user_id,status,created_at);
CREATE INDEX idx_club_invitation_club ON running_club_invitation(club_id,status);
CREATE INDEX idx_invitation_expire ON running_club_invitation(status,expires_at);
CREATE TABLE IF NOT EXISTS running_data_sharing (
  user_id BIGINT PRIMARY KEY,
  share_activity BOOLEAN NOT NULL DEFAULT TRUE,
  share_detail BOOLEAN NOT NULL DEFAULT FALSE,
  share_heart_rate BOOLEAN NOT NULL DEFAULT FALSE,
  share_running_dynamics BOOLEAN NOT NULL DEFAULT FALSE,
  share_gps BOOLEAN NOT NULL DEFAULT FALSE,
  gps_display_mode VARCHAR(20) NOT NULL DEFAULT 'DEFAULT',
  share_history BOOLEAN NOT NULL DEFAULT TRUE,
  share_history_days INTEGER NOT NULL DEFAULT 30,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_data_sharing_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
-- 跑友主页可见开关（默认开启，关闭后他人搜得到人但看不了主页）。
ALTER TABLE running_data_sharing ADD COLUMN homepage_visible BOOLEAN NOT NULL DEFAULT TRUE;
-- 跑团信息可见范围：MEMBER=全部成员，MANAGER=仅团长/副团长，默认全部成员。
ALTER TABLE running_club ADD COLUMN member_list_visibility VARCHAR(16) NOT NULL DEFAULT 'MEMBER';
ALTER TABLE running_club ADD COLUMN feed_visibility VARCHAR(16) NOT NULL DEFAULT 'MEMBER';
ALTER TABLE running_club ADD COLUMN leaderboard_visibility VARCHAR(16) NOT NULL DEFAULT 'MEMBER';
ALTER TABLE running_club ADD COLUMN compare_visibility VARCHAR(16) NOT NULL DEFAULT 'MEMBER';
-- 管理端跑团运营：置顶与热度值，影响跑团广场推荐排序（置顶优先，其次热度，再活跃度）。
ALTER TABLE running_club ADD COLUMN pinned BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE running_club ADD COLUMN pinned_at DATETIME(3);
ALTER TABLE running_club ADD COLUMN heat_value INTEGER NOT NULL DEFAULT 0;
CREATE TABLE IF NOT EXISTS running_club_operation_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  club_id BIGINT,
  operator_user_id BIGINT NOT NULL,
  operation_type VARCHAR(64) NOT NULL,
  target_user_id BIGINT,
  operation_detail VARCHAR(1000),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_club_log_club FOREIGN KEY (club_id) REFERENCES running_club(id),
  CONSTRAINT fk_club_log_operator FOREIGN KEY (operator_user_id) REFERENCES sys_user(id),
  CONSTRAINT fk_club_log_target FOREIGN KEY (target_user_id) REFERENCES sys_user(id)
);
CREATE INDEX idx_club_log_club ON running_club_operation_log(club_id,created_at);
CREATE INDEX idx_club_log_target ON running_club_operation_log(target_user_id,operation_type,created_at);

-- 跑团中心 Batch 005：单次运动对跑团隐藏标记（仅所有者可设置，他人动态/详情均不可见）。
CREATE TABLE IF NOT EXISTS running_activity_visibility (
  activity_id BIGINT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  hidden BOOLEAN NOT NULL DEFAULT FALSE,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_activity_visibility_activity FOREIGN KEY (activity_id) REFERENCES running_activity(id) ON DELETE CASCADE,
  CONSTRAINT fk_activity_visibility_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
CREATE INDEX idx_activity_visibility_user ON running_activity_visibility(user_id,hidden);

-- AI 用户管理：is_ai 为内部标记，前台不展示徽章；行为配置与行为日志独立存表。
ALTER TABLE sys_user ADD COLUMN is_ai BOOLEAN NOT NULL DEFAULT FALSE;
CREATE TABLE IF NOT EXISTS ai_user_config (
  user_id BIGINT PRIMARY KEY,
  provider_code VARCHAR(20),
  city VARCHAR(50) NOT NULL DEFAULT '杭州',
  level VARCHAR(20) NOT NULL DEFAULT 'NORMAL',
  gender_pref VARCHAR(20) NOT NULL DEFAULT 'HIDDEN',
  age_range VARCHAR(20) NOT NULL DEFAULT '20-30',
  dist_min_km DECIMAL(6,2) NOT NULL DEFAULT 3,
  dist_max_km DECIMAL(6,2) NOT NULL DEFAULT 10,
  pace_min_s INTEGER NOT NULL DEFAULT 360,
  pace_max_s INTEGER NOT NULL DEFAULT 450,
  weekly_days INTEGER NOT NULL DEFAULT 4,
  long_pref BOOLEAN NOT NULL DEFAULT FALSE,
  time_slots VARCHAR(100) NOT NULL DEFAULT 'MORNING',
  running BOOLEAN NOT NULL DEFAULT TRUE,
  auto_activity BOOLEAN NOT NULL DEFAULT TRUE,
  auto_club BOOLEAN NOT NULL DEFAULT TRUE,
  auto_checkin BOOLEAN NOT NULL DEFAULT TRUE,
  auto_post BOOLEAN NOT NULL DEFAULT FALSE,
  probability INTEGER NOT NULL DEFAULT 70,
  daily_max INTEGER NOT NULL DEFAULT 1,
  last_active_at DATETIME(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_ai_config_user FOREIGN KEY(user_id) REFERENCES sys_user(id) ON DELETE CASCADE,
  CONSTRAINT ck_ai_level CHECK(level IN ('BEGINNER','NORMAL','ADVANCED','LONG')),
  CONSTRAINT ck_ai_probability CHECK(probability BETWEEN 0 AND 100)
);
CREATE TABLE IF NOT EXISTS ai_user_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  action VARCHAR(40) NOT NULL,
  detail VARCHAR(500),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_ai_log_user FOREIGN KEY(user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
CREATE INDEX idx_ai_log_user ON ai_user_log(user_id,created_at);
CREATE INDEX idx_ai_log_created ON ai_user_log(created_at);
CREATE INDEX idx_ai_config_running ON ai_user_config(running,last_active_at);

CREATE TABLE IF NOT EXISTS ai_impersonation_token (
  token_hash VARCHAR(64) PRIMARY KEY,
  user_id BIGINT NOT NULL,
  admin_id BIGINT,
  expires_at DATETIME(3) NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_ai_impersonate_user FOREIGN KEY(user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);

-- 我的跑团生态改版：成员动态已读状态（未读数按上次阅读时间计算）
CREATE TABLE IF NOT EXISTS running_club_read_state (
  club_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  last_read_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (club_id,user_id),
  CONSTRAINT fk_club_read_club FOREIGN KEY (club_id) REFERENCES running_club(id),
  CONSTRAINT fk_club_read_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);

-- 站内通知已读状态：通知由邀请/申请/跑友关系派生，未读数按上次打开通知列表时间计算。
CREATE TABLE IF NOT EXISTS running_notification_read_state (
  user_id BIGINT NOT NULL PRIMARY KEY,
  last_read_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_notification_read_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);

-- 个人中心跑友关系：单向申请、双向好友；一行一对，拒绝后可复用行重新申请。
CREATE TABLE IF NOT EXISTS running_runner_friend (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  requester_id BIGINT NOT NULL,
  addressee_id BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uq_runner_friend_pair UNIQUE (requester_id,addressee_id),
  CONSTRAINT ck_runner_friend_self CHECK (requester_id<>addressee_id),
  CONSTRAINT ck_runner_friend_status CHECK (status IN ('PENDING','ACCEPTED','REJECTED')),
  CONSTRAINT fk_runner_friend_requester FOREIGN KEY (requester_id) REFERENCES sys_user(id) ON DELETE CASCADE,
  CONSTRAINT fk_runner_friend_addressee FOREIGN KEY (addressee_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
CREATE INDEX idx_runner_friend_addressee ON running_runner_friend(addressee_id,status);
CREATE INDEX idx_runner_friend_requester ON running_runner_friend(requester_id,status);

-- 记住我：7 天滑动续期 token（只存哈希），勾选时后端重启不掉登录；旧 30 天存量启动时截断到 7 天。
CREATE TABLE IF NOT EXISTS auth_remember_token (
  token_hash VARCHAR(64) PRIMARY KEY,
  user_id BIGINT NOT NULL,
  auth_version INT NOT NULL DEFAULT 0,
  expires_at DATETIME(3) NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_remember_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
CREATE INDEX idx_remember_user ON auth_remember_token(user_id);
CREATE INDEX idx_remember_expires ON auth_remember_token(expires_at);

-- 马拉松赛事日历（马历）一期：赛事库只认官方源，查不到标待官方确认。
CREATE TABLE IF NOT EXISTS race_event (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(200) NOT NULL,
  short_name VARCHAR(100),
  edition VARCHAR(50),
  race_date DATE,
  start_time VARCHAR(20),
  province VARCHAR(50),
  city VARCHAR(50),
  district VARCHAR(50),
  country_region VARCHAR(50) NOT NULL DEFAULT '中国大陆',
  start_point VARCHAR(200),
  finish_point VARCHAR(200),
  events VARCHAR(200),
  scale INT,
  level_wa VARCHAR(20),
  level_caa VARCHAR(20),
  status_override VARCHAR(20),
  registration_start DATE,
  registration_end DATE,
  lottery_date DATE,
  payment_deadline DATE,
  entry_fee VARCHAR(200),
  official_website VARCHAR(500),
  registration_url VARCHAR(500),
  route_map_url VARCHAR(500),
  route_page_url VARCHAR(500),
  route_description TEXT,
  full_route_track_url VARCHAR(500),
  half_route_track_url VARCHAR(500),
  status_note VARCHAR(500),
  source_url VARCHAR(500),
  image_url LONGTEXT,
  landmark VARCHAR(100),
  source_verified_at DATETIME(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);
CREATE INDEX idx_race_date ON race_event(race_date);
CREATE TABLE IF NOT EXISTS race_announcement (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  race_id BIGINT NOT NULL,
  category VARCHAR(30) NOT NULL,
  title VARCHAR(300) NOT NULL,
  url VARCHAR(500),
  source_name VARCHAR(100),
  published_at DATE,
  is_official BOOLEAN NOT NULL DEFAULT TRUE,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_race_announcement_race FOREIGN KEY (race_id) REFERENCES race_event(id) ON DELETE CASCADE
);
CREATE INDEX idx_race_announcement_race ON race_announcement(race_id);
CREATE INDEX idx_race_announcement_cat ON race_announcement(race_id,category,published_at);
CREATE TABLE IF NOT EXISTS user_race_favorite (
  user_id BIGINT NOT NULL,
  race_id BIGINT NOT NULL,
  kind VARCHAR(20) NOT NULL DEFAULT 'FAVORITE',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (user_id, race_id),
  CONSTRAINT fk_race_favorite_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE,
  CONSTRAINT fk_race_favorite_race FOREIGN KEY (race_id) REFERENCES race_event(id) ON DELETE CASCADE
);

-- 马历二期（schema 20）：收藏只保留布尔语义（想跑/已报名旧 kind 行在 data.sql 一次性迁为 FAVORITE，
-- 行存在即已收藏）；赛事同步核查日志。自动同步只核查官方链接可达性与报名状态推导，
-- 赛事内容更新走人工/AI 检索录入，不由同步抓取改写。
-- ck_race_favorite_kind 仅存量 H2 库存在，空库建表未创建，无需 drop。
ALTER TABLE user_race_favorite ALTER COLUMN kind SET DEFAULT 'FAVORITE';
ALTER TABLE race_event ADD COLUMN last_status VARCHAR(20);
ALTER TABLE race_event ADD COLUMN last_link_ok BOOLEAN;
ALTER TABLE race_event ADD COLUMN last_checked_at DATETIME(3);
CREATE TABLE IF NOT EXISTS race_sync_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  triggered_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  trigger_type VARCHAR(20) NOT NULL,
  checked_count INTEGER NOT NULL DEFAULT 0,
  reachable_count INTEGER NOT NULL DEFAULT 0,
  status_changes INTEGER NOT NULL DEFAULT 0,
  message VARCHAR(1000),
  CONSTRAINT ck_race_sync_trigger CHECK (trigger_type IN ('MANUAL','WEEKLY'))
);
CREATE INDEX idx_race_sync_log_time ON race_sync_log(triggered_at DESC, id DESC);

-- 心率分区引擎：乳酸阈值心率、参数历史快照、可配置分区比例规则。
ALTER TABLE user_profile ADD COLUMN lactate_threshold_heart_rate INTEGER;
CREATE TABLE IF NOT EXISTS user_hr_param_history (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,age INTEGER,max_heart_rate INTEGER,resting_heart_rate INTEGER,
  lactate_threshold_heart_rate INTEGER,zone_model VARCHAR(20),source VARCHAR(32),
  data_confidence VARCHAR(20),effective_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_hr_history_owner FOREIGN KEY(user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
CREATE INDEX idx_hr_history_user_time ON user_hr_param_history(user_id,effective_at DESC);
CREATE TABLE IF NOT EXISTS heart_rate_zone_rule (
  zone_model VARCHAR(20) NOT NULL,zone_count INTEGER NOT NULL,zone_number INTEGER NOT NULL,
  zone_name VARCHAR(64) NOT NULL,lower_ratio DECIMAL(6,4),upper_ratio DECIMAL(6,4),
  display_order INTEGER NOT NULL DEFAULT 0,enabled BOOLEAN NOT NULL DEFAULT TRUE,
  PRIMARY KEY(zone_model,zone_count,zone_number)
);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',5,1,'恢复区',NULL,0.741,1 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=5 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',5,2,'有氧基础区',0.741,0.806,2 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=5 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',5,3,'有氧动力区',0.806,0.871,3 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=5 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',5,4,'无氧阈值区',0.871,0.935,4 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=5 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',5,5,'最大摄氧量区',0.935,NULL,5 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=5 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,1,'积极恢复区',NULL,0.79,1 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,2,'有氧耐力区',0.79,0.89,2 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,3,'有氧动力区',0.89,0.93,3 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,4,'乳酸阈区',0.93,0.96,4 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,5,'速度耐力区',0.96,1.0,5 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,6,'无氧动力区',1.0,NULL,6 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,1,'恢复/热身 (W)',NULL,0.73,1 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,2,'轻松跑 (E)',0.73,0.83,2 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,3,'马拉松配速 (M)',0.83,0.89,3 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,4,'乳酸阈值 (T)',0.89,0.92,4 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,5,'无氧耐力 (A)',0.92,0.96,5 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,6,'最大摄氧 (I)',0.96,1.0,6 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,7,'爆发力训练 (R)',1.0,NULL,7 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=7);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',5,1,'恢复区',NULL,0.6,1 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=5 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',5,2,'有氧基础区',0.6,0.7,2 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=5 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',5,3,'有氧动力区',0.7,0.8,3 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=5 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',5,4,'无氧阈值区',0.8,0.9,4 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=5 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',5,5,'最大摄氧量区',0.9,NULL,5 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=5 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,1,'积极恢复区',NULL,0.6,1 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=6 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,2,'有氧耐力区',0.6,0.7,2 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=6 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,3,'有氧动力区',0.7,0.8,3 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=6 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,4,'乳酸阈区',0.8,0.88,4 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=6 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,5,'速度耐力区',0.88,0.94,5 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=6 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,6,'无氧动力区',0.94,NULL,6 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=6 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,1,'恢复/热身 (W)',NULL,0.55,1 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=7 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,2,'轻松跑 (E)',0.55,0.65,2 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=7 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,3,'马拉松配速 (M)',0.65,0.75,3 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=7 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,4,'乳酸阈值 (T)',0.75,0.82,4 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=7 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,5,'无氧耐力 (A)',0.82,0.88,5 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=7 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,6,'最大摄氧 (I)',0.88,0.94,6 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=7 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,7,'爆发力训练 (R)',0.94,NULL,7 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='HRR' AND zone_count=7 AND zone_number=7);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',5,1,'恢复区',NULL,0.85,1 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=5 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',5,2,'有氧基础区',0.85,0.9,2 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=5 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',5,3,'有氧动力区',0.9,0.95,3 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=5 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',5,4,'无氧阈值区',0.95,1.02,4 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=5 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',5,5,'最大摄氧量区',1.02,NULL,5 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=5 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,1,'积极恢复区',NULL,0.85,1 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,2,'有氧耐力区',0.85,0.9,2 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,3,'有氧动力区',0.9,0.95,3 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,4,'乳酸阈区',0.95,1.0,4 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,5,'速度耐力区',1.0,1.06,5 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,6,'无氧动力区',1.06,NULL,6 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,1,'恢复/热身 (W)',NULL,0.82,1 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,2,'轻松跑 (E)',0.82,0.88,2 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,3,'马拉松配速 (M)',0.88,0.92,3 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,4,'乳酸阈值 (T)',0.92,0.97,4 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,5,'无氧耐力 (A)',0.97,1.0,5 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,6,'最大摄氧 (I)',1.0,1.05,6 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,7,'爆发力训练 (R)',1.05,NULL,7 WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM heart_rate_zone_rule) _seed WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=7);

-- 出生年月：年龄改为动态计算，不再每年手改。存量 age 迁移为近似出生年（标注 birth_approx），
-- 已有 birth_date 的拆年月。保存出生年月时会清空旧 age 列，迁移不会复活已清除的值。
ALTER TABLE user_profile ADD COLUMN birth_year INTEGER;
ALTER TABLE user_profile ADD COLUMN birth_month INTEGER;
ALTER TABLE user_profile ADD COLUMN birth_approx BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE user_profile SET birth_year=YEAR(birth_date),birth_month=MONTH(birth_date) WHERE birth_year IS NULL AND birth_date IS NOT NULL;
UPDATE user_profile SET birth_year=YEAR(CURRENT_DATE)-age,birth_approx=TRUE WHERE birth_year IS NULL AND age IS NOT NULL AND age>=1 AND age<=120;

-- ================= 种子数据（原 data.sql） =================
INSERT INTO sys_user (id, username, nickname)
SELECT 1, 'local', '本地跑者'
WHERE NOT EXISTS (SELECT 1 FROM (SELECT * FROM sys_user) _seed WHERE username = 'local');
INSERT INTO sys_setting (id, setting_key, setting_value)
SELECT 1, 'studio.name', 'AI Running Studio'
WHERE NOT EXISTS (SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key = 'studio.name');
INSERT INTO sys_setting (id, setting_key, setting_value)
SELECT 2, 'schema.version', '1'
WHERE NOT EXISTS (SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key = 'schema.version');
UPDATE sys_setting SET setting_value='2', updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='1';
UPDATE sys_setting SET setting_value='3', updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='2';
UPDATE sys_setting SET setting_value='4', updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='3';
UPDATE sys_setting SET setting_value='5', updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='4';

INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','running:access' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='USER' AND permission_code='running:access') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5');
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','device:manage' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='USER' AND permission_code='device:manage') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5');
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'ADMIN',permission_code FROM (SELECT 'user:read' AS permission_code UNION ALL SELECT 'user:write' UNION ALL SELECT 'platform:read' UNION ALL SELECT 'platform:write' UNION ALL SELECT 'permission:manage') AS permissions WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='ADMIN' AND _seed.permission_code=permissions.permission_code) AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5');
INSERT INTO sys_platform(code,name,enabled) SELECT 'COROS','高驰',TRUE WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_platform) _seed WHERE code='COROS');
INSERT INTO sys_platform(code,name,enabled) SELECT 'GARMIN','佳明',TRUE WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_platform) _seed WHERE code='GARMIN');
INSERT INTO sys_platform(code,name,enabled) SELECT 'HUAWEI','华为运动健康（实验）',TRUE WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_platform) _seed WHERE code='HUAWEI');
INSERT INTO sys_platform(code,name,enabled) SELECT 'XIAOMI','小米运动健康（实验）',TRUE WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_platform) _seed WHERE code='XIAOMI');
INSERT INTO sys_platform(code,name,enabled) SELECT 'LOCAL_IMPORT','文件导入',TRUE WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_platform) _seed WHERE code='LOCAL_IMPORT');
UPDATE sys_user SET nickname='跑虫' WHERE username='local' AND nickname='本地跑者';
UPDATE sys_setting SET setting_value='6',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='5';
UPDATE sys_setting SET setting_value='7',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='6';
UPDATE sys_setting SET setting_value='8',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='7';
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','fit:import' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='USER' AND permission_code='fit:import') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8');
DELETE FROM sys_platform WHERE code='FIT_FILE';
UPDATE sys_setting SET setting_value='9',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='8';
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','club:access' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='USER' AND permission_code='club:access') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8','9');
UPDATE sys_setting SET setting_value='10',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='9';
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.window-days','30' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key='club.create.window-days');
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.min-distance-km','100' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key='club.create.min-distance-km');
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.max-owned','1' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key='club.create.max-owned');
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','ranking:access' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='USER' AND permission_code='ranking:access') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8','9','10');
UPDATE sys_setting SET setting_value='11',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='10';
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'ai-user.enabled','false' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key='ai-user.enabled');
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'ADMIN','ai-user:manage' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='ADMIN' AND permission_code='ai-user:manage') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8','9','10','11');
UPDATE sys_setting SET setting_value='12',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='11';
-- 创建跑团独立权限 club:create 只进权限目录，默认不授予普通用户，由管理员在后台按角色/用户分配。
-- 月跑量自动授予配置位（默认关闭）：开启后本月手表同步跑量达标即动态获得创建资格。
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.auto-grant.enabled','false' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key='club.create.auto-grant.enabled');
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.auto-grant.min-monthly-km','100' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key='club.create.auto-grant.min-monthly-km');
UPDATE sys_setting SET setting_value='13',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='12';
UPDATE sys_setting SET setting_value='14',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='13';
-- 历史共享范围：新用户默认最近30天(0=全部)，真实用户与AI用户一致。
UPDATE sys_setting SET setting_value='15',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='14';
-- 旧版AI用户建号时被写成共享全部(0)，与新用户默认30天不一致，一次性纠正为30天；真实用户自选的全部不受影响。
UPDATE running_data_sharing SET share_history_days=30 WHERE share_history_days=0 AND user_id IN (SELECT id FROM sys_user WHERE is_ai=TRUE) AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')='15';
UPDATE sys_setting SET setting_value='16',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='15';
UPDATE sys_setting SET setting_value='17',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='16';
-- 管理端跑团管理权限 club:admin：默认授予管理员角色，存量自定义权限管理员需在后台手动勾选。
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'ADMIN','club:admin' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='ADMIN' AND permission_code='club:admin') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8','9','10','11','12','13','14','15','16','17');
UPDATE sys_setting SET setting_value='18',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='17';
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','race:access' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='USER' AND permission_code='race:access') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8','9','10','11','12','13','14','15','16','17','18');
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'ADMIN','race:admin' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='ADMIN' AND permission_code='race:admin') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8','9','10','11','12','13','14','15','16','17','18');
UPDATE sys_setting SET setting_value='19',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='18';
-- 马历二期（schema 20）：收藏去掉想跑/已报名区分，旧收藏行统一迁为 FAVORITE（行存在即已收藏）。
UPDATE user_race_favorite SET kind='FAVORITE' WHERE kind IN ('WANT','REGISTERED') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')='19';
UPDATE sys_setting SET setting_value='20',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='19';
-- 马历权限存量回填（一次性）：schema 已升至 19/20 但 race:access/race:admin 种子未落库的存量库自动补齐；
-- 自定义权限的普通用户一并补 race:access。标记落库后不再回填，管理员之后手动移除不会被加回。
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','race:access' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='USER' AND permission_code='race:access') AND NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key='race.permission.backfill.v1');
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'ADMIN','race:admin' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='ADMIN' AND permission_code='race:admin') AND NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key='race.permission.backfill.v1');
INSERT INTO sys_user_permission(user_id,permission_code) SELECT id,'race:access' FROM sys_user WHERE role='USER' AND permissions_custom=TRUE AND NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_user_permission) _seed WHERE user_id=sys_user.id AND permission_code='race:access') AND NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key='race.permission.backfill.v1');
INSERT INTO sys_setting(id,setting_key,setting_value) SELECT COALESCE(MAX(id),0)+1,'race.permission.backfill.v1','1' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key='race.permission.backfill.v1');
-- 马历种子赛事（2026-12-21 官方源核实，查不到标待官方确认）
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026上海马拉松','2026-12-06','07:00','上海市','上海','马拉松、竞速轮椅马拉松',NULL,NULL,'2026-04-29','2026-05-29','https://www.shang-ma.com','https://www.shang-ma.com','上海市政府英文站（来源标注上海马拉松）：12月6日外滩金牛广场，竞速轮椅6:45、马拉松7:00分波起跑；另有12月5日迷你马拉松独立举办，未列入events。等级未在该官方页核到，待官方确认，不以非官方白金标说法填充。核实日时已完赛。','https://english.shanghai.gov.cn/en-SportsEvents/20260427/8152288074a44b44a7efbfd4b0b67797.html',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026上海马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026荣耀深圳马拉松','2026-12-06','07:00','广东省','深圳','马拉松',NULL,NULL,'2026-09-20','2026-09-28','http://shenzhenmarathon.org.cn','http://shenzhenmarathon.org.cn','深圳市文化广电旅游体育局网站转载深圳晚报：12月6日7时鸣枪，规模30000人，仅马拉松；官网或马拉马拉App报名。等级未在官方源核到，待官方确认。核实日时已完赛。','https://wtl.sz.gov.cn/tyfw/tynews/content/post_12992226.html',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026荣耀深圳马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026广汽丰田广州马拉松赛','2026-12-20','07:00','广东省','广州','马拉松','金标',NULL,NULL,NULL,'https://www.guangzhou-marathon.com','https://www.guangzhou-marathon.com','广东省人民政府门户网站：12月20日鸣枪，仅马拉松，规模30000人，四枪7:00/7:10/7:20/7:30。报名起止仅见非官方转述组委会公告（称9月2日10时至9月11日18时），未在官方源核到原文，故置null待官方确认。等级佐证：https://tyj.gz.gov.cn/gkmlpt/content/11/11144/post_11144572.html 。核实日时已完赛（前一日）。','https://www.gd.gov.cn/hdjl/hygq/content/post_4992014.html',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026广汽丰田广州马拉松赛');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027建发厦门马拉松','2027-01-10','07:00','福建省','厦门','马拉松','白金标',NULL,'2026-09-23','2026-10-14','https://www.xmim.org','https://www.xmim.org','官网xmim.org（组委会）可达但正文抓取受限；报名须知转述与12月15日发布会报道一致：1月10日7:00厦门国际会展中心，仅马拉松35000人，16区8枪。白金标另见厦门市体育局文件：https://sports.xm.gov.cn/xxgk/zfxxgk/ml/rdtahf/202607/t20260722_3008476.htm 。大众报名已结束，候补等后续以官网为准。','https://www.xmim.org',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027建发厦门马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027重庆马拉松','2027-01-10','08:00','重庆市','重庆','马拉松',NULL,NULL,'2026-09-02','2026-09-13','https://www.cqmarathon.com','https://www.cqmarathon.com','组委会官网报名须知原文核实：1月10日8:00，南滨路/巴滨路，仅马拉松26000人，预报名9月2日至9月13日（原文未给具体时刻），官网或官方微信公众号报名。等级未在该须知核到，待官方确认，不以非官方金标/A类说法填充。','https://www.cqmarathon.com/News/Detail/1CB916B2816F6C28',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027重庆马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027眉山仁寿半程马拉松暨跑遍四川（眉山站）','2027-02-28','08:30','四川省','眉山（仁寿县）','半程马拉松',NULL,NULL,'2026-11-18','2026-12-20','https://www.sichuanbojiesports.com','https://www.sichuanbojiesports.com','运营方四川博捷体育官网为官方赛事页（规程/报名须知为图片长图，文本抓取受限），日期/起跑/报名与多家转述规程一致。等级未在官方文本核到，待官方确认，不以非官方白金标说法填充。报名核实日时已截止。','https://www.sichuanbojiesports.com',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027眉山仁寿半程马拉松暨跑遍四川（眉山站）');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027紫金农商银行南京仙林半程马拉松','2027-02-28','08:00','江苏省','南京','半程马拉松','精英标',NULL,'2026-12-02','2026-12-18','https://www.xlmarathon.com','https://www.xlmarathon.com','官网首页标题为2027南京仙林半程马拉松，公告区有2027竞赛规程/报名须知（2026-12-01），正文抓取受限；日期2月28日8:00、半马12000人、报名12月2日10:00至12月18日18:00为转述规程且多源一致。官网规程页：https://www.xlmarathon.com/notice/detail/1968 ，报名须知页：https://www.xlmarathon.com/notice/detail/1967 。','https://www.xlmarathon.com',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027紫金农商银行南京仙林半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027海澜之家无锡马拉松','2027-03-14','07:00','江苏省','无锡','马拉松、半程马拉松',NULL,NULL,'2026-12-08','2026-12-31','https://www.wuximarathon.com','https://www.wuximarathon.com','官网2027届页面及12月7日预报名公告页存在（正文图片）；无锡市政府英文站确认3月14日举办、12月8日开放报名：https://en.wuxi.gov.cn/2026-12/04/c_1233321.htm 。全马27000人、半马9000人、7:00起跑、报名至12月31日17:00、田协技术认证（拟）见新华网江苏频道对组委会信息报道：http://js.news.cn/20261208/d5df3bafb3ea4aa8b0a41c3ee593f309/c.html ，报名渠道含官网/无锡体育/汇跑赛事公众号/参赛助手小程序/DeepRun。','https://www.wuximarathon.com/post-bwkarNB0GE5zDR1LMg4A.html',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027海澜之家无锡马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027南京半程马拉松',NULL,NULL,'江苏省','南京','半程马拉松',NULL,NULL,NULL,NULL,NULL,NULL,'未核到组委会官网/南京市政府/田协原文。非官方转述称2027年3月14日8:00中新南京生态科技岛、报名2026年12月21日10:00至2027年1月4日18:00，均不纳入字段，待官方确认。注意与南京仙林半马为不同赛事。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027南京半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027中国银行武汉马拉松','2027-03-21','07:30','湖北省','武汉','马拉松、半程马拉松',NULL,NULL,'2026-12-14','2026-12-25','https://www.wuhanmarathon.org','https://www.wuhanmarathon.org','武汉市人民政府门户网站（长江日报稿，组委会新闻通气会）：3月21日7:30，全马20000人、半马15000人，三枪起跑，报名12月14日14时至12月25日14时，官网或中国银行/马拉马拉/数字心动App报名。官网域名见报名须知转述www.wuhanmarathon.org，本次文本抓取未成功打开官网首页。','https://www.wuhan.gov.cn/sy/whyw/202612/t20261214_2893727.shtml',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027中国银行武汉马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027成都世遗马拉松（原成都双遗马拉松）',NULL,NULL,'四川省','成都（都江堰市）',NULL,NULL,NULL,NULL,NULL,'https://chengdu.shuzixindong.com',NULL,'未核到2027组委会报名公告/规程原文。非官方对中国田协2027名录转述称3月21日、全程/半程、A类、主办成都市人民政府，不纳入字段，待官方确认。official_url为2026届官方网站（数字心动），2027是否沿用待确认。赛事已由双遗更名世遗（2026届）。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027成都世遗马拉松（原成都双遗马拉松）');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027扬州半程马拉松暨世界田联路跑锦标赛扬州站','2027-03-28','07:00','江苏省','扬州','半程马拉松、5公里',NULL,NULL,NULL,NULL,'http://www.yzmls.com',NULL,'世界田联官网核实锦标赛日程：2027年3月28日周日，女子5km 6:10、男子5km 6:35、女子半马7:00、男子半马7:20；start_time取女子半马首枪。大众扬州鉴真半马的项目规模/起跑/报名起止未核到组委会2027公告，待官方确认，不以2026届或非官方白金标说法填充。official_url为2026届扬州半马官网，2027沿用待确认。','https://www.worldathletics.org/en/news/decisions-made-241st-council-meeting',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027扬州半程马拉松暨世界田联路跑锦标赛扬州站');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027青岛马拉松',NULL,NULL,'山东省','青岛',NULL,NULL,NULL,NULL,NULL,'https://www.qd-mls.com',NULL,'不在2026年12月至2027年3月窗口内的已核实赛事：未核到组委会2027公告，非官方说法互相冲突（4月18日与田协名录转述5月5日），均在3月之后且不纳入字段。official_url为2026届官网域名www.qd-mls.com。待官方确认后再决定是否纳入后续月份种子。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027青岛马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '苏州马拉松（2026年12月至2027年3月届次）',NULL,NULL,'江苏省','苏州',NULL,NULL,NULL,NULL,NULL,'http://www.suzhoucitymarathon.com',NULL,'未核到2026年12月至2027年3月苏州马拉松组委会/苏州市政府公告；非官方信息称2026苏州马拉松仍在规划、苏州另有环金鸡湖等半马申请，均不纳入。official_url为2023届官网域名，是否仍为现行官网待确认。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='苏州马拉松（2026年12月至2027年3月届次）');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '杭州马拉松（2026年12月至2027年3月届次）',NULL,NULL,'浙江省','杭州',NULL,NULL,NULL,NULL,NULL,'https://hm.zhetiyu.cn',NULL,'窗口内无杭州马拉松：杭州市政府英文站核实2026届为11月1日举办（全马22000人、半马14000人，6月23日开放报名），已在窗口前完赛；2027届日期/报名未核到官方公告，待官方确认，不按往年11月推定。official_url为2026届报名须知转述官网。','https://www.ehangzhou.gov.cn/2026-06/23/c_298272.htm',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='杭州马拉松（2026年12月至2027年3月届次）');

-- 马历二期扩充种子（2026-12-21 田协2027名录及官方源核实，查不到标待官方确认）
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027上海嘉定半程马拉松暨蒸蒸日上迎新跑','2027-01-01','09:00','上海市','上海','半程马拉松',NULL,'A',NULL,'2026-12-06','https://www.runthetrack.com','https://www.runthetrack.com','田协名录序号83（1月1日、半程、类别A）；赛事规程转述（主办嘉定区人民政府等）核实1月1日9:00上海国际赛车场、半马7000人、官网www.runthetrack.com报名、12月6日23:59截止；报名开始日未核到原文，置null。','https://www.runthetrack.com',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027上海嘉定半程马拉松暨蒸蒸日上迎新跑');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027粤港澳大湾区女子半程马拉松','2027-01-01','07:30','广东省','广州','女子半程马拉松',NULL,'B','2026-11-02','2026-11-22','https://gba-womenmarathon.sport-china.cn','https://gba-womenmarathon.sport-china.cn','田协名录序号292（1月1日、半程、类别B、主办广州市增城区人民政府）；赛事官方公众号报名公告转述核实1月1日7:30增城、20000人、报名2026-11-02 10:00至11-22 18:00、官方网站gba-womenmarathon.sport-china.cn。','https://gba-womenmarathon.sport-china.cn',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027粤港澳大湾区女子半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027万和顺德容桂马拉松','2027-01-03','07:00','广东省','佛山','马拉松、半程马拉松',NULL,'A','2026-09-08','2026-09-30','http://www.rg-marathon.com','http://www.rg-marathon.com','田协名录序号293（1月3日、全程/半程、类别A）；赛事官网rg-marathon.com规程原文核实1月3日7:00第一枪（第二枪7:10）、全马10000+半马8000人、预报名2026-09-08 14:00至09-30 18:00。','http://www.rg-marathon.com',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027万和顺德容桂马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027渣打香港马拉松','2027-01-17',NULL,'香港特别行政区','香港','马拉松、半程马拉松、10公里',NULL,NULL,'2026-09-11','2026-09-20','https://hkmarathon.com','https://hkmarathon.com','非田协名录赛事（香港田径总会主办）；多家港媒转述大会公布：1月17日、全马18000/半马29000/10K31000人、公众抽签报名2026-09-11 14:00至09-20 19:00、官网hkmarathon.com。首枪时刻非官方说法冲突（5:30/6:00），startTime置null；世界田联金标说法未在官方源核到，levelWa置null待官方确认。','https://hkmarathon.com',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027渣打香港马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027上海苏州河半程马拉松','2027-02-28',NULL,'上海市','上海','半程马拉松',NULL,'C',NULL,NULL,'https://www.shang-ma.com','https://www.shang-ma.com','中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号84）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。officialWebsite为上马系列赛官网（2026届规程所载），2027报名公告未核到，是否沿用待官方确认。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。','https://www.shang-ma.com',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027上海苏州河半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027佛山马拉松','2027-02-28',NULL,'广东省','佛山','马拉松、半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号295）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。佛山马拉松官方公众号转述称首届定档2月28日、报名即将启动，与名录一致。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027佛山马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027重庆铜梁马拉松','2027-02-28','08:00','重庆市','重庆','马拉松、半程马拉松',NULL,'A','2026-12-07','2027-01-24',NULL,NULL,'田协名录序号350（2月28日、全程/半程、类别A、主办铜梁区人民政府）；赛事报名公告转述及最酷赛事页核实2月28日8:00、全马2000+半马6000人、报名2026-12-07至2027-01-24（扫码报名），官网链接未核到，置null。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027重庆铜梁马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027上海女子半程马拉松','2027-03-07',NULL,'上海市','上海','半程马拉松',NULL,'C',NULL,NULL,'https://www.shang-ma.com','https://www.shang-ma.com','中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号85）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。officialWebsite为上马系列赛官网（2026届规程所载），2027报名公告未核到，是否沿用待官方确认。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。','https://www.shang-ma.com',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027上海女子半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027宁波马拉松','2027-03-14',NULL,'浙江省','宁波','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号132）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。非官方消息称报名拟12月下旬启动，未核到组委会公告，不纳入字段。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027宁波马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027上海半程马拉松','2027-03-21',NULL,'上海市','上海','半程马拉松',NULL,'A',NULL,NULL,'https://www.shang-ma.com','https://www.shang-ma.com','中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号86）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。上马官网为系列赛官方站，2027本场报名公告未核到（截至12-19官网无报名信息），报名起止待官方确认。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。','https://www.shang-ma.com',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027上海半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027清远马拉松','2027-03-21',NULL,'广东省','清远','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号296）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027清远马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027石家庄马拉松','2027-03-28',NULL,'河北省','石家庄','马拉松、半程马拉松',NULL,'A',NULL,NULL,'http://www.sjz-marathon.com','http://www.sjz-marathon.com','中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号28）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。officialWebsite为组委会官网域名（2026届报名渠道），2027报名公告未核到。世界田联标牌说法未在官方源核到，levelWa置null。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。','http://www.sjz-marathon.com',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027石家庄马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027盐城马拉松','2027-03-28',NULL,'江苏省','盐城','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号104）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027盐城马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027宿迁马拉松','2027-03-28',NULL,'江苏省','宿迁','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号106）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027宿迁马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027芜湖马拉松','2027-03-28',NULL,'安徽省','芜湖','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号169）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027芜湖马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027九江马拉松','2027-03-28',NULL,'江西省','九江','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号204）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027九江马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027昆明半程马拉松','2027-03-28',NULL,'云南省','昆明','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号413）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027昆明半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027北京国际长跑节-北京半程马拉松','2027-04-11',NULL,'北京市','北京','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号2）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。新京报对田协名录报道亦列4月11日举办；报名公告未核到。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027北京国际长跑节-北京半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027淮安马拉松','2027-04-11',NULL,'江苏省','淮安','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号108）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027淮安马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027杨凌农科城马拉松','2027-04-11',NULL,'陕西省','杨凌','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号430）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027杨凌农科城马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027北京城市副中心马拉松','2027-04-18',NULL,'北京市','北京','马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号3）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027北京城市副中心马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027北京亦庄半程马拉松','2027-04-18',NULL,'北京市','北京','半程马拉松',NULL,'A','2026-12-14',NULL,NULL,NULL,'田协名录序号4（4月18日、半程、类别A）；北京市人民政府门户网站（首都之窗）2026-12-15报道12月14日新闻发布会：2027年4月18日开跑、通明湖至南海子公园南2门21.0975公里、即日起报名通道开启（与人形机器人半马同日人机共跑）。报名截止/起跑时刻/官网链接（亦竞派）未核到原文，置null待官方确认。registrationStart取发布会公布的报名开启日2026-12-14。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027北京亦庄半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027阜阳马拉松','2027-04-18',NULL,'安徽省','阜阳','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号174）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027阜阳马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027大连马拉松','2027-04-25',NULL,'辽宁省','大连','马拉松、半程马拉松',NULL,'A',NULL,NULL,'https://www.dlmls.org','https://www.dlmls.org','中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号57）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。officialWebsite为组委会官网域名（2026届），2027报名公告未核到。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。','https://www.dlmls.org',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027大连马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027密云马拉松','2027-04-25',NULL,'北京市','北京','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号5）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027密云马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027澜沧江-湄公河合作大理马拉松','2027-05-16',NULL,'云南省','大理','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号415）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027澜沧江-湄公河合作大理马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027吉林市马拉松','2027-05-23',NULL,'吉林省','吉林','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号70）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027吉林市马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027兰州马拉松','2027-05-23',NULL,'甘肃省','兰州','马拉松、半程马拉松',NULL,'A',NULL,NULL,'https://www.lzmarathon.com','https://www.lzmarathon.com','中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号444）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。新京报对田协名录报道亦列兰州马拉松5月23日；officialWebsite为组委会官网域名（2026届报名渠道），2027报名公告未核到。世界田联金标说法未在官方源核到，levelWa置null。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。','https://www.lzmarathon.com',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027兰州马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027贵阳马拉松','2027-06-13',NULL,'贵州省','贵阳','马拉松、半程马拉松',NULL,'A',NULL,NULL,'http://www.guiyangmarathon.com','http://www.guiyangmarathon.com','中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号401）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。officialWebsite为2026届规程所载官方网站，2027沿用待官方确认。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。','http://www.guiyangmarathon.com',TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027贵阳马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027西宁半程马拉松','2027-06-27',NULL,'青海省','西宁','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号457）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027西宁半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027嘉峪关长城马拉松','2027-06-27',NULL,'甘肃省','嘉峪关','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'中国田径协会《2027年全国马拉松赛事名录》（2026-12-18公布，共484场）列明本场日期/项目/名录类别（原名录序号448）；组委会2027年公告未核到，起跑时间/报名起止/官网待官方确认，不以非官方说法填充。名录内容经公开转录（2bsmart按名录整理的月份版日历）与多家媒体对田协通知的报道交叉核对，田协官网原文链接本次未检索到。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027嘉峪关长城马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027雄安马拉松',NULL,NULL,'河北省','雄安新区','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协名录序号29列2027年4月举办（具体日期待定）、全程/半程、类别A、主办河北雄安新区管理委员会；具体日期/起跑/报名/官网待官方确认，date置null不猜。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027雄安马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027长春马拉松',NULL,NULL,'吉林省','长春','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协名录序号69列2027年5月举办（具体日期待定）、全程/半程、类别A；非官方说法称5月16日，未核到组委会公告，不纳入字段，date置null待官方确认。',NULL,TIMESTAMP '2026-12-21 00:00:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027长春马拉松');

-- 马历数据补全（2026-12-21 全国逐省排查：田协2027名录+组委会/政府官方源，查不到标待官方确认）
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026横琴人寿保险横琴马拉松','2026-12-27','07:30','广东省','珠海','马拉松、半程马拉松',NULL,'A','2026-08-18','2026-09-12','https://www.hengqinmarathon.com/race-255.html','https://www.hengqinmarathon.com/race-255.html','组委会规程+横琴政府网双源一致，规模全马5000半马15000，预报名抽签缴费。','http://www.hengqin.gov.cn/macao_zh_hans/hzqgl/dtyw/dtxx/content/post_3933793.html',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026横琴人寿保险横琴马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026左海·福州马拉松','2026-12-27','07:30','福建省','福州','马拉松、半程马拉松','精英标','A','2026-09-10','2026-09-19','http://www.fuzhou-marathon.com','http://www.fuzhou-marathon.com','东南网报道报名启动，规程核对一致。','http://fz.fjsen.com/2026-09/10/content_32251313.html',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026左海·福州马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026海口马拉松','2026-12-27','07:00','海南省','海口','马拉松、半程马拉松',NULL,'C','2026-10-28','2026-12-10','https://haikou.sport-china.cn/','https://haikou.sport-china.cn/','海南省政府网确认开跑，报名延长至12-10。等级个别第三方称A1与目录C冲突，以目录为准待确认。','https://www.hainan.gov.cn/hainan/zxxx/202611/47d59318cfb848888cbe069912b67354.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026海口马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026TCL惠州马拉松','2026-12-27','07:30','广东省','惠州','马拉松、半程马拉松',NULL,'A','2026-10-15','2026-11-02',NULL,NULL,'组委会规程转载核对，旧日期11-29已改为12-27。官网待官方确认。','https://news.qq.com/rain/a/20261017A03N5B00',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026TCL惠州马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026河源万绿湖马拉松','2026-12-27','07:30','广东省','河源','马拉松、半程马拉松',NULL,'B','2026-10-26','2026-11-15',NULL,NULL,'新闻发布会报道确认日期规模认证。官网待官方确认。','https://www.sohu.com/a/1117145604_161795',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026河源万绿湖马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026梅州马拉松','2026-12-27','07:30','广东省','梅州','马拉松、半程马拉松',NULL,'A',NULL,'2026-11-26',NULL,NULL,'组委会规程多源一致，报名开始日待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026梅州马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026虎门半程马拉松','2026-12-27','07:30','广东省','东莞','半程马拉松',NULL,'A','2026-10-15','2026-11-16',NULL,NULL,'竞赛规程转载核对，主办虎门镇政府。官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026虎门半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026黄埔马拉松','2026-12-27','07:30','广东省','广州','马拉松、半程马拉松',NULL,'A','2026-11-06','2026-11-16',NULL,NULL,'报名须知转载核对。官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026黄埔马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026玉林马拉松','2026-12-27','07:00','广西壮族自治区','玉林','马拉松、半程马拉松',NULL,'A',NULL,'2026-12-11',NULL,NULL,'广西新闻网确认日期规模；报名截止两说以延长后12-11为准待复核。','https://www.gxnews.com.cn/staticpages/20261219/newgx6b2655c9-22028270.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026玉林马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026重庆半程马拉松','2026-12-27','09:00','重庆市','重庆','半程马拉松',NULL,'A','2026-08-26','2026-09-24',NULL,'https://reg.zuicool.com/79019','竞赛规程发布于报名平台。','https://zuicool.com/news/archives/312809',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026重庆半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026雅安雨城半程马拉松','2026-12-27','09:00','四川省','雅安','半程马拉松',NULL,'A',NULL,'2026-11-20',NULL,NULL,'跑遍四川总决赛，竞赛规程转载核对。','https://www.163.com/dy/article/LE9MI4850514D8NK.html',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026雅安雨城半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026漳州华安土楼半程马拉松','2026-12-27','08:30','福建省','漳州','半程马拉松',NULL,'C','2026-09-27','2026-11-25',NULL,NULL,'组委会规程核对。官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026漳州华安土楼半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027泉州石狮半程马拉松','2027-01-02','07:30','福建省','泉州','半程马拉松',NULL,'C','2026-11-18','2026-12-10',NULL,NULL,'石狮日报定档报道+报名须知。','https://ssrb.fjdaily.com/pc/con/202611/14/content_577655.html',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027泉州石狮半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027中缅瑞丽—木姐跨国半程马拉松','2027-01-02',NULL,'云南省','德宏','半程马拉松',NULL,'C','2026-11-25','2026-12-20',NULL,NULL,'中国日报网发布会报道，起跑时刻待官方确认。','https://yn.chinadaily.com.cn/a/202612/01/WS6b0e6508e4b0e14252fce980.html',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027中缅瑞丽—木姐跨国半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027人民保险茂名马拉松赛','2027-01-10','07:30','广东省','茂名','马拉松、半程马拉松',NULL,'B','2026-11-11','2026-11-30',NULL,NULL,'官方公众号延期公告，报名延长额满即止已关闭，截止日待官方确认。','https://mp.weixin.qq.com/s/QVOupEFZYbTQqGrJgMJQxw',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027人民保险茂名马拉松赛');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027锦辉·普洱思茅马拉松','2027-01-10','08:00','云南省','普洱','马拉松、半程马拉松',NULL,'A','2026-09-10','2026-11-30',NULL,NULL,'组委会答疑转载核对。','https://www.163.com/dy/article/L7CELUPJ05568W0A.html',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027锦辉·普洱思茅马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027攀枝花·盐边半程马拉松','2027-01-17','08:30','四川省','攀枝花','半程马拉松',NULL,'C','2026-12-08','2026-12-18',NULL,NULL,'竞赛规程转载核对。官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027攀枝花·盐边半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027中坝酱油江油马拉松','2027-02-28',NULL,'四川省','绵阳','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027中坝酱油江油马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027广元半程马拉松','2027-03-28',NULL,'四川省','广元','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'已开放预约，正式报名/起跑待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027广元半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027南宁半程马拉松','2027-02-28',NULL,'广西壮族自治区','南宁','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027南宁半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027万峰林马拉松','2027-02-28',NULL,'贵州省','黔西南','马拉松、半程马拉松',NULL,'B',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027万峰林马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027曲靖罗平花海马拉松','2027-02-28',NULL,'云南省','曲靖','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027曲靖罗平花海马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027宜宾马拉松','2027-03-07',NULL,'四川省','宜宾','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027宜宾马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027自贡恐龙半程马拉松','2027-03-07',NULL,'四川省','自贡','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027自贡恐龙半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027重庆垫江马拉松','2027-03-14',NULL,'重庆市','重庆','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027重庆垫江马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027汉源湖半程马拉松','2027-03-20',NULL,'四川省','雅安','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027汉源湖半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027中山（三乡）半程马拉松','2027-03-21',NULL,'广东省','中山','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027中山（三乡）半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027成都世遗马拉松','2027-03-21',NULL,'四川省','成都','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027成都世遗马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027乐山犍为茉莉之乡半程马拉松','2027-03-21',NULL,'四川省','乐山','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027乐山犍为茉莉之乡半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027光泽半程马拉松','2027-03-28',NULL,'福建省','南平','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027光泽半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027连南半程马拉松','2027-03-28',NULL,'广东省','清远','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027连南半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027重庆女子半程马拉松','2027-03-28',NULL,'重庆市','重庆','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027重庆女子半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027贵州·仁怀马拉松','2027-03-28',NULL,'贵州省','遵义','马拉松、半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027贵州·仁怀马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027三江半程马拉松','2027-04-18',NULL,'广西壮族自治区','柳州','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027三江半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027石屏异龙湖马拉松','2027-04-18',NULL,'云南省','红河','马拉松、半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027石屏异龙湖马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027安顺马拉松','2027-05-16',NULL,'贵州省','安顺','马拉松、半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027安顺马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027弥勒半程马拉松','2027-05-23',NULL,'云南省','红河','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027弥勒半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027普洱墨江半程马拉松','2027-06-20',NULL,'云南省','普洱','半程马拉松',NULL,'B',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027普洱墨江半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027南京溧水半程马拉松','2027-03-07','08:00','江苏省','南京','半程马拉松',NULL,'A','2026-12-18',NULL,NULL,NULL,'名录+官宣海报一致，报名截止待官方确认。','https://www.paobuba.com/7328/',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027南京溧水半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027宁海马拉松','2027-03-07','07:30','浙江省','宁波','马拉松、半程马拉松',NULL,'A','2026-12-18','2027-01-05',NULL,NULL,'竞赛规程全文已发布转载。','https://www.malasong5.com/news/20261220794/20794.html',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027宁海马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027南京北岸马拉松','2027-03-21',NULL,'江苏省','南京','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'江北新区官宣定档，报名待公布。','https://feng.ifeng.com/c/8yr8Uqr2Kj3',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027南京北岸马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027奉化马拉松','2027-03-21',NULL,'浙江省','宁波','马拉松、半程马拉松',NULL,'A','2026-12-22',NULL,'https://www.fenghuataohuamarathon.com','https://www.fenghuataohuamarathon.com','组委会官宣转载，报名截止待官方确认。','https://feng.ifeng.com/c/8yyxjaaeUcH',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027奉化马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027济宁银行·济宁马拉松','2027-03-21','07:30','山东省','济宁','马拉松、半程马拉松',NULL,'C','2026-12-16','2027-02-23',NULL,NULL,'组委会海报定档（名录仅3月待定，以海报为准）。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027济宁银行·济宁马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027乐清半程马拉松','2027-03-07',NULL,'浙江省','温州','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027乐清半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027温州龙湾半程马拉松','2027-03-07',NULL,'浙江省','温州','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027温州龙湾半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027桐乡半程马拉松','2027-03-14',NULL,'浙江省','嘉兴','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027桐乡半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027上海长江半程马拉松','2027-03-21',NULL,'上海市','上海','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027上海长江半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027江阴半程马拉松','2027-03-21',NULL,'江苏省','无锡','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027江阴半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027西湖半程马拉松','2027-03-21',NULL,'浙江省','杭州','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027西湖半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027丽水马拉松','2027-03-21',NULL,'浙江省','丽水','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027丽水马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027杭州梦想小镇半程马拉松','2027-03-28',NULL,'浙江省','杭州','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027杭州梦想小镇半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027绍兴上虞半程马拉松','2027-03-28',NULL,'浙江省','绍兴','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027绍兴上虞半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027上海佘山半程马拉松','2027-04-11',NULL,'上海市','上海','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027上海佘山半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027江西永修半程马拉松','2027-04-11',NULL,'江西省','九江','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027江西永修半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027蚌埠马拉松','2027-04-25',NULL,'安徽省','蚌埠','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027蚌埠马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027大觉山半程马拉松','2027-05-09',NULL,'江西省','抚州','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027大觉山半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027岱山海岬半程马拉松','2027-03-21',NULL,'浙江省','舟山','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027岱山海岬半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027鹰潭龙虎山马拉松','2027-03-28',NULL,'江西省','鹰潭','马拉松、半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027鹰潭龙虎山马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027顺义后沙峪人才社区半程马拉松','2027-03-21',NULL,'北京市','北京','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027顺义后沙峪人才社区半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027天津东丽湖半程马拉松','2027-04-11',NULL,'天津市','天津','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027天津东丽湖半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027蓟州半程马拉松','2027-04-18',NULL,'天津市','天津','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027蓟州半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027稷山半程马拉松','2027-04-18',NULL,'山西省','运城','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027稷山半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027北京石景山永定河半程马拉松','2027-04-25',NULL,'北京市','北京','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027北京石景山永定河半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027北京大兴半程马拉松','2027-05-09',NULL,'北京市','北京','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027北京大兴半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027平谷桃花半程马拉松','2027-05-09',NULL,'北京市','北京','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027平谷桃花半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027延庆半程马拉松','2027-05-16',NULL,'北京市','北京','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027延庆半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027阳泉娘子关半程马拉松','2027-05-16',NULL,'山西省','阳泉','半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027阳泉娘子关半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027宝清马拉松','2027-05-30',NULL,'黑龙江省','双鸭山','马拉松、半程马拉松',NULL,'B',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027宝清马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027乌兰察布马拉松','2027-06-13',NULL,'内蒙古自治区','乌兰察布','马拉松、半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027乌兰察布马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027黑河马拉松','2027-06-20',NULL,'黑龙江省','黑河','马拉松、半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027黑河马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '特步·2026橘子洲红色半程马拉松赛','2026-12-26','09:09','湖南省','长沙','半程马拉松',NULL,NULL,'2026-12-08',NULL,NULL,NULL,'湖南省政府英文站确认日期起跑报名开启，报名截止待官方确认。','https://www.enghunan.gov.cn/hneng/News/Localnews/202612/t20261209_34122401.html',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='特步·2026橘子洲红色半程马拉松赛');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2026湖南江永半程马拉松','2026-12-27',NULL,'湖南省','永州','半程马拉松',NULL,NULL,NULL,NULL,NULL,NULL,'日期多源一致但未检索到政府/组委会公告原文，待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2026湖南江永半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027靖和富平半程马拉松','2027-03-28','07:30','陕西省','渭南','半程马拉松',NULL,'B','2026-12-17','2026-12-31',NULL,NULL,'已官宣开报名，先报名后抽签。官网直链待官方确认。','https://m.xa.bendibao.com/news/155296.shtm',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027靖和富平半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027远安半程马拉松','2027-03-14',NULL,'湖北省','宜昌','半程马拉松',NULL,'B',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027远安半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027荆州马拉松','2027-03-21',NULL,'湖北省','荆州','马拉松、半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027荆州马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027安阳马拉松','2027-03-28',NULL,'河南省','安阳','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027安阳马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027咸宁马拉松','2027-03-28',NULL,'湖北省','咸宁','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027咸宁马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027仙桃马拉松','2027-03-28',NULL,'湖北省','仙桃','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027仙桃马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027鄂州梁子湖半程马拉松','2027-04-11',NULL,'湖北省','鄂州','半程马拉松',NULL,'B',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027鄂州梁子湖半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027十堰马拉松','2027-04-18',NULL,'湖北省','十堰','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027十堰马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027潜江返湾湖半程马拉松','2027-04-18',NULL,'湖北省','潜江','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027潜江返湾湖半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027镇安马拉松','2027-04-25',NULL,'陕西省','商洛','马拉松、半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027镇安马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027宁夏贺兰山东麓半程马拉松花季赛','2027-04-25',NULL,'宁夏回族自治区','银川','半程马拉松',NULL,'B',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027宁夏贺兰山东麓半程马拉松花季赛');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027刘家峡半程马拉松','2027-05-16',NULL,'甘肃省','临夏','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027刘家峡半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027可克达拉半程马拉松','2027-05-23',NULL,'新疆维吾尔自治区','可克达拉','半程马拉松',NULL,'B',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027可克达拉半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027天水半程马拉松','2027-05-30',NULL,'甘肃省','天水','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027天水半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027宁夏中卫半程马拉松','2027-05-30',NULL,'宁夏回族自治区','中卫','半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027宁夏中卫半程马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027临夏马拉松','2027-06-13',NULL,'甘肃省','临夏','马拉松、半程马拉松',NULL,'C',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027临夏马拉松');
INSERT INTO race_event(name,race_date,start_time,province,city,events,level_wa,level_caa,registration_start,registration_end,official_website,registration_url,status_note,source_url,source_verified_at) SELECT '2027临泽马拉松','2027-06-20',NULL,'甘肃省','张掖','马拉松、半程马拉松',NULL,'A',NULL,NULL,NULL,NULL,'田协2027名录定档，组委会尚未官宣，起跑/报名/官网待官方确认。','https://finance.sina.com.cn/tech/roll/2026-12-19/doc-inkerrvu0301356.shtml',TIMESTAMP '2026-12-21 16:30:00' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027临泽马拉松');
UPDATE race_event SET race_date='2027-03-14',start_time='08:00',level_caa='A',registration_start='2026-12-21',registration_end='2027-01-04',status_note='名录A类+官宣海报一致，规模约12000，报名抽签候补；官网直链待官方确认。',source_url='https://finance.sina.com.cn/wm/2026-12-20/doc-inkeufmt8208361.shtml',source_verified_at=TIMESTAMP '2026-12-21 16:30:00' WHERE name='2027南京半程马拉松' AND race_date IS NULL;
UPDATE race_event SET race_date='2027-05-05',level_caa='A',status_note='田协名录定档2027-05-05，网传4月18日无官方出处不采用；起跑/报名待组委会官宣。',source_verified_at=TIMESTAMP '2026-12-21 16:30:00' WHERE name='2027青岛马拉松' AND race_date IS NULL;
UPDATE race_event SET race_date='2027-11-21',level_wa='金标',level_caa='A',status_note='田协名录/金标日历2027-11-21，超出未来半年窗口；报名待官方确认。',source_verified_at=TIMESTAMP '2026-12-21 16:30:00' WHERE name LIKE '杭州马拉松%' AND race_date IS NULL;
UPDATE race_event SET status_note='田协名录2027年11月待定（C类），未来半年内苏州仅太湖数字半马3月待定；日期待官方确认不猜。',source_verified_at=TIMESTAMP '2026-12-21 16:30:00' WHERE name LIKE '苏州马拉松%' AND race_date IS NULL;
DELETE FROM race_event WHERE name='2027成都世遗马拉松（原成都双遗马拉松）' AND EXISTS(SELECT 1 FROM (SELECT * FROM race_event) _seed WHERE name='2027成都世遗马拉松');
UPDATE race_event SET name='2027成都世遗马拉松',race_date='2027-03-21',level_caa='A',status_note='田协名录定档2027-03-21 A类，起跑/报名待组委会官宣。',source_verified_at=TIMESTAMP '2026-12-21 16:30:00' WHERE name='2027成都世遗马拉松（原成都双遗马拉松）';
INSERT INTO race_sync_log(trigger_type,checked_count,reachable_count,status_changes,message) SELECT 'MANUAL',89,0,0,'2026-12-21 全国逐省排查补全马历：新增89场定档赛事（含横琴/福州/海口等12-27大赛，南山半马已于12-20完赛不在窗内），来源田协2027名录及组委会/政府官方源，查不到标待官方确认。' WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM race_sync_log) _seed WHERE message LIKE '2026-12-21 全国逐省排查%');

CREATE INDEX idx_impersonation_expires ON ai_impersonation_token(expires_at);

-- V005 AI 用户 GPS 默认开启、只显示纯轨迹（存量刷，见 V005__ai_gps_route_only.sql；新装库无 AI 用户时无操作）。
UPDATE running_data_sharing s
JOIN ai_user_config c ON c.user_id = s.user_id
SET s.share_gps = TRUE, s.gps_display_mode = 'ROUTE_ONLY';
INSERT IGNORE INTO running_data_sharing(user_id,share_activity,share_detail,share_heart_rate,share_running_dynamics,share_gps,share_history,share_history_days,gps_display_mode)
SELECT user_id,TRUE,TRUE,TRUE,TRUE,TRUE,TRUE,30,'ROUTE_ONLY' FROM ai_user_config;

-- V006 工作台跑步目标（见 V006__running_goals.sql）：周/月/年目标 km，NULL=未设置，周默认 30。
ALTER TABLE user_profile ADD COLUMN week_goal_km DECIMAL(8,2) DEFAULT 30;
ALTER TABLE user_profile ADD COLUMN month_goal_km DECIMAL(8,2);
ALTER TABLE user_profile ADD COLUMN year_goal_km DECIMAL(8,2);

-- V007 赛事自动识别与标注（见 V007__race_match.sql）：城市中心坐标 + 活动赛事标注四列。
ALTER TABLE race_event ADD COLUMN city_lat DECIMAL(10,6);
ALTER TABLE race_event ADD COLUMN city_lng DECIMAL(10,6);
ALTER TABLE running_activity ADD COLUMN race_event_id BIGINT;
ALTER TABLE running_activity ADD COLUMN race_category VARCHAR(30);
ALTER TABLE running_activity ADD COLUMN race_match_type VARCHAR(10);
ALTER TABLE running_activity ADD COLUMN race_match_dismissed BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX idx_activity_race ON running_activity(race_event_id);
UPDATE race_event SET city_lat=31.23,city_lng=121.47 WHERE city='上海' AND city_lat IS NULL;
UPDATE race_event SET city_lat=23.02,city_lng=113.75 WHERE city='东莞' AND city_lat IS NULL;
UPDATE race_event SET city_lat=37.51,city_lng=105.19 WHERE city='中卫' AND city_lat IS NULL;
UPDATE race_event SET city_lat=22.52,city_lng=113.39 WHERE city='中山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.6,city_lng=103.21 WHERE city='临夏' AND city_lat IS NULL;
UPDATE race_event SET city_lat=28.47,city_lng=119.92 WHERE city='丽水' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.0,city_lng=113.13 WHERE city='乌兰察布' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.55,city_lng=103.77 WHERE city='乐山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.71,city_lng=116.0 WHERE city='九江' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.36,city_lng=113.45 WHERE city='仙桃' AND city_lat IS NULL;
UPDATE race_event SET city_lat=23.02,city_lng=113.12 WHERE city='佛山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.06,city_lng=103.83 WHERE city='兰州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.9,city_lng=116.4 WHERE city='北京' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.63,city_lng=110.8 WHERE city='十堰' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.06,city_lng=118.8 WHERE city='南京' AND city_lat IS NULL;
UPDATE race_event SET city_lat=22.82,city_lng=108.37 WHERE city='南宁' AND city_lat IS NULL;
UPDATE race_event SET city_lat=26.64,city_lng=118.18 WHERE city='南平' AND city_lat IS NULL;
UPDATE race_event SET city_lat=24.48,city_lng=118.09 WHERE city='厦门' AND city_lat IS NULL;
UPDATE race_event SET city_lat=46.65,city_lng=131.16 WHERE city='双鸭山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=43.96,city_lng=80.83 WHERE city='可克达拉' AND city_lat IS NULL;
UPDATE race_event SET city_lat=43.84,city_lng=126.55 WHERE city='吉林' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.84,city_lng=114.32 WHERE city='咸宁' AND city_lat IS NULL;
UPDATE race_event SET city_lat=33.87,city_lng=109.94 WHERE city='商洛' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.75,city_lng=120.76 WHERE city='嘉兴' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.77,city_lng=98.29 WHERE city='嘉峪关' AND city_lat IS NULL;
UPDATE race_event SET city_lat=25.59,city_lng=100.27 WHERE city='大理' AND city_lat IS NULL;
UPDATE race_event SET city_lat=38.91,city_lng=121.61 WHERE city='大连' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.58,city_lng=105.72 WHERE city='天水' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.34,city_lng=117.36 WHERE city='天津' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.87,city_lng=121.55 WHERE city='宁波' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.1,city_lng=114.39 WHERE city='安阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=26.25,city_lng=105.95 WHERE city='安顺' AND city_lat IS NULL;
UPDATE race_event SET city_lat=28.75,city_lng=104.64 WHERE city='宜宾' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.69,city_lng=111.29 WHERE city='宜昌' AND city_lat IS NULL;
UPDATE race_event SET city_lat=33.96,city_lng=118.28 WHERE city='宿迁' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.44,city_lng=105.84 WHERE city='广元' AND city_lat IS NULL;
UPDATE race_event SET city_lat=23.13,city_lng=113.26 WHERE city='广州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=38.93,city_lng=100.45 WHERE city='张掖' AND city_lat IS NULL;
UPDATE race_event SET city_lat=24.43,city_lng=98.58 WHERE city='德宏' AND city_lat IS NULL;
UPDATE race_event SET city_lat=23.11,city_lng=114.42 WHERE city='惠州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.57,city_lng=104.07 WHERE city='成都' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.0,city_lng=103.62 WHERE city='成都（都江堰市）' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.39,city_lng=119.41 WHERE city='扬州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=27.95,city_lng=116.36 WHERE city='抚州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=26.58,city_lng=101.72 WHERE city='攀枝花' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.49,city_lng=120.31 WHERE city='无锡' AND city_lat IS NULL;
UPDATE race_event SET city_lat=25.04,city_lng=102.71 WHERE city='昆明' AND city_lat IS NULL;
UPDATE race_event SET city_lat=22.78,city_lng=100.97 WHERE city='普洱' AND city_lat IS NULL;
UPDATE race_event SET city_lat=25.49,city_lng=103.8 WHERE city='曲靖' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.27,city_lng=108.07 WHERE city='杨凌' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.27,city_lng=120.15 WHERE city='杭州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=24.33,city_lng=109.43 WHERE city='柳州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=24.29,city_lng=116.12 WHERE city='梅州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.59,city_lng=114.31 WHERE city='武汉' AND city_lat IS NULL;
UPDATE race_event SET city_lat=26.42,city_lng=111.61 WHERE city='永州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=23.74,city_lng=114.7 WHERE city='河源' AND city_lat IS NULL;
UPDATE race_event SET city_lat=24.87,city_lng=118.68 WHERE city='泉州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.41,city_lng=116.59 WHERE city='济宁' AND city_lat IS NULL;
UPDATE race_event SET city_lat=20.04,city_lng=110.32 WHERE city='海口' AND city_lat IS NULL;
UPDATE race_event SET city_lat=33.61,city_lng=119.02 WHERE city='淮安' AND city_lat IS NULL;
UPDATE race_event SET city_lat=22.55,city_lng=114.06 WHERE city='深圳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=23.68,city_lng=113.06 WHERE city='清远' AND city_lat IS NULL;
UPDATE race_event SET city_lat=27.99,city_lng=120.7 WHERE city='温州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.5,city_lng=109.51 WHERE city='渭南' AND city_lat IS NULL;
UPDATE race_event SET city_lat=24.51,city_lng=117.65 WHERE city='漳州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.42,city_lng=112.9 WHERE city='潜江' AND city_lat IS NULL;
UPDATE race_event SET city_lat=22.65,city_lng=110.18 WHERE city='玉林' AND city_lat IS NULL;
UPDATE race_event SET city_lat=22.27,city_lng=113.58 WHERE city='珠海' AND city_lat IS NULL;
UPDATE race_event SET city_lat=33.35,city_lng=120.16 WHERE city='盐城' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.98,city_lng=104.14 WHERE city='眉山（仁寿县）' AND city_lat IS NULL;
UPDATE race_event SET city_lat=38.04,city_lng=114.51 WHERE city='石家庄' AND city_lat IS NULL;
UPDATE race_event SET city_lat=26.08,city_lng=119.3 WHERE city='福州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=23.36,city_lng=103.37 WHERE city='红河' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.03,city_lng=120.58 WHERE city='绍兴' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.47,city_lng=104.68 WHERE city='绵阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.34,city_lng=104.78 WHERE city='自贡' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.99,city_lng=122.21 WHERE city='舟山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.35,city_lng=118.43 WHERE city='芜湖' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.3,city_lng=120.58 WHERE city='苏州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=21.66,city_lng=110.93 WHERE city='茂名' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.33,city_lng=112.24 WHERE city='荆州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.92,city_lng=117.36 WHERE city='蚌埠' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.62,city_lng=101.78 WHERE city='西宁' AND city_lat IS NULL;
UPDATE race_event SET city_lat=26.65,city_lng=106.63 WHERE city='贵阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.03,city_lng=111.01 WHERE city='运城' AND city_lat IS NULL;
UPDATE race_event SET city_lat=27.73,city_lng=106.93 WHERE city='遵义' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.39,city_lng=114.88 WHERE city='鄂州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.56,city_lng=106.55 WHERE city='重庆' AND city_lat IS NULL;
UPDATE race_event SET city_lat=38.49,city_lng=106.23 WHERE city='银川' AND city_lat IS NULL;
UPDATE race_event SET city_lat=43.89,city_lng=125.32 WHERE city='长春' AND city_lat IS NULL;
UPDATE race_event SET city_lat=28.23,city_lng=112.94 WHERE city='长沙' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.89,city_lng=115.81 WHERE city='阜阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=37.86,city_lng=113.58 WHERE city='阳泉' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.05,city_lng=115.97 WHERE city='雄安新区' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.98,city_lng=103.01 WHERE city='雅安' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.07,city_lng=120.38 WHERE city='青岛' AND city_lat IS NULL;
UPDATE race_event SET city_lat=22.32,city_lng=114.17 WHERE city='香港' AND city_lat IS NULL;
UPDATE race_event SET city_lat=28.26,city_lng=117.07 WHERE city='鹰潭' AND city_lat IS NULL;
UPDATE race_event SET city_lat=50.25,city_lng=127.53 WHERE city='黑河' AND city_lat IS NULL;
UPDATE race_event SET city_lat=25.09,city_lng=104.9 WHERE city='黔西南' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.34,city_lng=108.94 WHERE city='西安' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.75,city_lng=113.63 WHERE city='郑州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.81,city_lng=123.43 WHERE city='沈阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=45.8,city_lng=126.53 WHERE city='哈尔滨' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.65,city_lng=117.12 WHERE city='济南' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.82,city_lng=117.23 WHERE city='合肥' AND city_lat IS NULL;
UPDATE race_event SET city_lat=37.87,city_lng=112.55 WHERE city='太原' AND city_lat IS NULL;
UPDATE race_event SET city_lat=28.68,city_lng=115.86 WHERE city='南昌' AND city_lat IS NULL;
UPDATE race_event SET city_lat=40.84,city_lng=111.75 WHERE city='呼和浩特' AND city_lat IS NULL;
UPDATE race_event SET city_lat=43.83,city_lng=87.62 WHERE city='乌鲁木齐' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.65,city_lng=91.1 WHERE city='拉萨' AND city_lat IS NULL;
UPDATE race_event SET city_lat=25.27,city_lng=110.29 WHERE city='桂林' AND city_lat IS NULL;
UPDATE race_event SET city_lat=23.35,city_lng=116.68 WHERE city='汕头' AND city_lat IS NULL;
UPDATE race_event SET city_lat=21.27,city_lng=110.36 WHERE city='湛江' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.62,city_lng=112.45 WHERE city='洛阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.63,city_lng=118.18 WHERE city='唐山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.94,city_lng=119.6 WHERE city='秦皇岛' AND city_lat IS NULL;
UPDATE race_event SET city_lat=37.74,city_lng=115.67 WHERE city='衡水' AND city_lat IS NULL;
UPDATE race_event SET city_lat=38.87,city_lng=115.46 WHERE city='保定' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.2,city_lng=117.2 WHERE city='徐州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.78,city_lng=119.97 WHERE city='常州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.98,city_lng=120.89 WHERE city='南通' AND city_lat IS NULL;
UPDATE race_event SET city_lat=28.66,city_lng=121.42 WHERE city='台州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.08,city_lng=119.65 WHERE city='金华' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.31,city_lng=120.07 WHERE city='义乌' AND city_lat IS NULL;
UPDATE race_event SET city_lat=37.51,city_lng=122.12 WHERE city='威海' AND city_lat IS NULL;
UPDATE race_event SET city_lat=37.46,city_lng=121.45 WHERE city='烟台' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.71,city_lng=119.16 WHERE city='潍坊' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.1,city_lng=118.36 WHERE city='临沂' AND city_lat IS NULL;
UPDATE race_event SET city_lat=25.83,city_lng=114.93 WHERE city='赣州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=28.45,city_lng=117.94 WHERE city='上饶' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.37,city_lng=113.13 WHERE city='岳阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=27.83,city_lng=113.13 WHERE city='株洲' AND city_lat IS NULL;
UPDATE race_event SET city_lat=27.83,city_lng=112.94 WHERE city='湘潭' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.01,city_lng=112.12 WHERE city='襄阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.2,city_lng=115.04 WHERE city='黄石' AND city_lat IS NULL;
UPDATE race_event SET city_lat=27.8,city_lng=114.42 WHERE city='宜春' AND city_lat IS NULL;
UPDATE race_event SET city_lat=27.11,city_lng=114.99 WHERE city='吉安' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.27,city_lng=117.18 WHERE city='景德镇' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.95,city_lng=117.81 WHERE city='铜陵' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.53,city_lng=117.06 WHERE city='安庆' AND city_lat IS NULL;
UPDATE race_event SET city_lat=33.84,city_lng=115.78 WHERE city='亳州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=33.65,city_lng=116.96 WHERE city='宿州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.6,city_lng=119.22 WHERE city='连云港' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.63,city_lng=117.02 WHERE city='淮南' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.73,city_lng=116.52 WHERE city='六安' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.3,city_lng=118.32 WHERE city='滁州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.66,city_lng=117.49 WHERE city='池州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.94,city_lng=118.76 WHERE city='宣城' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.67,city_lng=118.51 WHERE city='马鞍山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.8,city_lng=114.31 WHERE city='开封' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.3,city_lng=113.93 WHERE city='新乡' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.22,city_lng=113.24 WHERE city='焦作' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.99,city_lng=112.53 WHERE city='南阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.41,city_lng=115.66 WHERE city='商丘' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.15,city_lng=114.09 WHERE city='信阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=33.63,city_lng=114.7 WHERE city='周口' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.98,city_lng=114.02 WHERE city='驻马店' AND city_lat IS NULL;
UPDATE race_event SET city_lat=33.77,city_lng=113.19 WHERE city='平顶山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.04,city_lng=113.85 WHERE city='许昌' AND city_lat IS NULL;
UPDATE race_event SET city_lat=33.58,city_lng=114.02 WHERE city='漯河' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.77,city_lng=111.2 WHERE city='三门峡' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.75,city_lng=114.3 WHERE city='鹤壁' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.76,city_lng=115.03 WHERE city='濮阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.49,city_lng=112.85 WHERE city='晋城' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.09,city_lng=111.52 WHERE city='临汾' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.2,city_lng=113.12 WHERE city='长治' AND city_lat IS NULL;
UPDATE race_event SET city_lat=37.68,city_lng=112.74 WHERE city='晋中' AND city_lat IS NULL;
UPDATE race_event SET city_lat=38.42,city_lng=112.73 WHERE city='忻州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=40.08,city_lng=113.3 WHERE city='大同' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.33,city_lng=112.43 WHERE city='朔州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=37.52,city_lng=111.14 WHERE city='吕梁' AND city_lat IS NULL;
UPDATE race_event SET city_lat=40.66,city_lng=109.84 WHERE city='包头' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.61,city_lng=109.78 WHERE city='鄂尔多斯' AND city_lat IS NULL;
UPDATE race_event SET city_lat=42.26,city_lng=118.89 WHERE city='赤峰' AND city_lat IS NULL;
UPDATE race_event SET city_lat=43.65,city_lng=122.24 WHERE city='通辽' AND city_lat IS NULL;
UPDATE race_event SET city_lat=49.21,city_lng=119.77 WHERE city='呼伦贝尔' AND city_lat IS NULL;
UPDATE race_event SET city_lat=40.76,city_lng=107.39 WHERE city='巴彦淖尔' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.66,city_lng=106.79 WHERE city='乌海' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.11,city_lng=122.99 WHERE city='鞍山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.88,city_lng=123.96 WHERE city='抚顺' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.29,city_lng=123.77 WHERE city='本溪' AND city_lat IS NULL;
UPDATE race_event SET city_lat=40.13,city_lng=124.35 WHERE city='丹东' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.1,city_lng=121.13 WHERE city='锦州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=40.67,city_lng=122.24 WHERE city='营口' AND city_lat IS NULL;
UPDATE race_event SET city_lat=42.02,city_lng=121.67 WHERE city='阜新' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.27,city_lng=123.24 WHERE city='辽阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.12,city_lng=122.07 WHERE city='盘锦' AND city_lat IS NULL;
UPDATE race_event SET city_lat=42.22,city_lng=123.73 WHERE city='铁岭' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.57,city_lng=120.45 WHERE city='朝阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=40.71,city_lng=120.84 WHERE city='葫芦岛' AND city_lat IS NULL;
UPDATE race_event SET city_lat=47.35,city_lng=123.92 WHERE city='齐齐哈尔' AND city_lat IS NULL;
UPDATE race_event SET city_lat=44.55,city_lng=129.63 WHERE city='牡丹江' AND city_lat IS NULL;
UPDATE race_event SET city_lat=46.8,city_lng=130.32 WHERE city='佳木斯' AND city_lat IS NULL;
UPDATE race_event SET city_lat=46.59,city_lng=125.1 WHERE city='大庆' AND city_lat IS NULL;
UPDATE race_event SET city_lat=45.3,city_lng=130.97 WHERE city='鸡西' AND city_lat IS NULL;
UPDATE race_event SET city_lat=47.35,city_lng=130.28 WHERE city='鹤岗' AND city_lat IS NULL;
UPDATE race_event SET city_lat=47.73,city_lng=128.84 WHERE city='伊春' AND city_lat IS NULL;
UPDATE race_event SET city_lat=46.65,city_lng=126.97 WHERE city='绥化' AND city_lat IS NULL;
UPDATE race_event SET city_lat=43.17,city_lng=124.35 WHERE city='四平' AND city_lat IS NULL;
UPDATE race_event SET city_lat=42.89,city_lng=125.14 WHERE city='辽源' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.73,city_lng=125.94 WHERE city='通化' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.94,city_lng=126.42 WHERE city='白山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=45.14,city_lng=124.83 WHERE city='松原' AND city_lat IS NULL;
UPDATE race_event SET city_lat=45.62,city_lng=122.84 WHERE city='白城' AND city_lat IS NULL;
UPDATE race_event SET city_lat=42.89,city_lng=129.51 WHERE city='延边' AND city_lat IS NULL;
UPDATE race_event SET city_lat=18.25,city_lng=109.51 WHERE city='三亚' AND city_lat IS NULL;
UPDATE race_event SET city_lat=26.88,city_lng=100.23 WHERE city='丽江' AND city_lat IS NULL;
UPDATE race_event SET city_lat=22.01,city_lng=100.8 WHERE city='西双版纳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.59,city_lng=109.49 WHERE city='延安' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.36,city_lng=107.24 WHERE city='宝鸡' AND city_lat IS NULL;
UPDATE race_event SET city_lat=34.33,city_lng=108.71 WHERE city='咸阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=33.07,city_lng=107.02 WHERE city='汉中' AND city_lat IS NULL;
UPDATE race_event SET city_lat=32.68,city_lng=109.03 WHERE city='安康' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.84,city_lng=106.11 WHERE city='南充' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.21,city_lng=107.47 WHERE city='达州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.13,city_lng=104.4 WHERE city='德阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.58,city_lng=105.06 WHERE city='内江' AND city_lat IS NULL;
UPDATE race_event SET city_lat=28.87,city_lng=105.44 WHERE city='泸州' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.46,city_lng=106.63 WHERE city='广安' AND city_lat IS NULL;
UPDATE race_event SET city_lat=31.87,city_lng=106.75 WHERE city='巴中' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.08,city_lng=103.85 WHERE city='眉山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.12,city_lng=104.63 WHERE city='资阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=30.53,city_lng=105.59 WHERE city='遂宁' AND city_lat IS NULL;
UPDATE race_event SET city_lat=26.59,city_lng=104.83 WHERE city='六盘水' AND city_lat IS NULL;
UPDATE race_event SET city_lat=27.72,city_lng=109.19 WHERE city='铜仁' AND city_lat IS NULL;
UPDATE race_event SET city_lat=27.3,city_lng=105.29 WHERE city='毕节' AND city_lat IS NULL;
UPDATE race_event SET city_lat=26.58,city_lng=107.98 WHERE city='凯里' AND city_lat IS NULL;
UPDATE race_event SET city_lat=26.26,city_lng=107.52 WHERE city='都匀' AND city_lat IS NULL;
UPDATE race_event SET city_lat=25.04,city_lng=101.55 WHERE city='楚雄' AND city_lat IS NULL;
UPDATE race_event SET city_lat=24.35,city_lng=102.55 WHERE city='玉溪' AND city_lat IS NULL;
UPDATE race_event SET city_lat=27.34,city_lng=103.72 WHERE city='昭通' AND city_lat IS NULL;
UPDATE race_event SET city_lat=25.11,city_lng=99.17 WHERE city='保山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=23.88,city_lng=100.09 WHERE city='临沧' AND city_lat IS NULL;
UPDATE race_event SET city_lat=23.37,city_lng=104.22 WHERE city='文山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=33.4,city_lng=104.92 WHERE city='陇南' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.54,city_lng=106.67 WHERE city='平凉' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.71,city_lng=107.64 WHERE city='庆阳' AND city_lat IS NULL;
UPDATE race_event SET city_lat=35.58,city_lng=104.63 WHERE city='定西' AND city_lat IS NULL;
UPDATE race_event SET city_lat=37.93,city_lng=102.63 WHERE city='武威' AND city_lat IS NULL;
UPDATE race_event SET city_lat=38.52,city_lng=102.19 WHERE city='金昌' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.73,city_lng=98.49 WHERE city='酒泉' AND city_lat IS NULL;
UPDATE race_event SET city_lat=40.14,city_lng=94.66 WHERE city='敦煌' AND city_lat IS NULL;
UPDATE race_event SET city_lat=37.99,city_lng=106.2 WHERE city='吴忠' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.02,city_lng=106.24 WHERE city='固原' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.01,city_lng=106.38 WHERE city='石嘴山' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.5,city_lng=102.1 WHERE city='海东' AND city_lat IS NULL;
UPDATE race_event SET city_lat=36.41,city_lng=94.91 WHERE city='格尔木' AND city_lat IS NULL;
UPDATE race_event SET city_lat=45.58,city_lng=84.87 WHERE city='克拉玛依' AND city_lat IS NULL;
UPDATE race_event SET city_lat=42.95,city_lng=89.19 WHERE city='吐鲁番' AND city_lat IS NULL;
UPDATE race_event SET city_lat=42.82,city_lng=93.51 WHERE city='哈密' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.17,city_lng=80.26 WHERE city='阿克苏' AND city_lat IS NULL;
UPDATE race_event SET city_lat=39.47,city_lng=75.99 WHERE city='喀什' AND city_lat IS NULL;
UPDATE race_event SET city_lat=43.98,city_lng=81.32 WHERE city='伊宁' AND city_lat IS NULL;
UPDATE race_event SET city_lat=41.73,city_lng=86.57 WHERE city='库尔勒' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.27,city_lng=88.88 WHERE city='日喀则' AND city_lat IS NULL;
UPDATE race_event SET city_lat=29.65,city_lng=94.36 WHERE city='林芝' AND city_lat IS NULL;
UPDATE race_event SET city_lat=22.2,city_lng=113.54 WHERE city='澳门' AND city_lat IS NULL;
UPDATE race_event SET city_lat=25.03,city_lng=121.57 WHERE city='台北' AND city_lat IS NULL;
UPDATE race_event SET city_lat=22.62,city_lng=120.31 WHERE city='高雄' AND city_lat IS NULL;

-- V008 马历详情轨迹（见 V008__race_route.sql）：实测轨迹样本 + 按组别官方路线图。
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
CREATE INDEX idx_race_route_sample_race ON race_route_sample(race_id, category, status);
CREATE INDEX idx_race_route_sample_status ON race_route_sample(status, created_at);
CREATE INDEX idx_race_route_sample_user ON race_route_sample(user_id, race_id);
CREATE TABLE IF NOT EXISTS race_route_official (
  race_id BIGINT NOT NULL,
  category VARCHAR(30) NOT NULL,
  image_url LONGTEXT NOT NULL,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (race_id, category),
  CONSTRAINT fk_race_route_official_race FOREIGN KEY (race_id) REFERENCES race_event(id) ON DELETE CASCADE
);

-- V009 赛道档案字段（见 V009__race_course_profile.sql）：赛道介绍/累计爬升/关门时间。
ALTER TABLE race_event ADD COLUMN course_intro VARCHAR(1000);
ALTER TABLE race_event ADD COLUMN elevation_gain VARCHAR(50);
ALTER TABLE race_event ADD COLUMN cutoff_time VARCHAR(50);
ALTER TABLE race_event ADD COLUMN series_key VARCHAR(100);

-- V011 AI 赛事助手（见 V011__ai_race_assistant.sql）：补全方案与 AI 写入审计日志。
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

-- V012 AI 对话记忆（见 V012__ai_conversation.sql）：会话与消息持久化。
CREATE TABLE IF NOT EXISTS ai_conversation (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  actor_id BIGINT NOT NULL,
  title VARCHAR(200) NOT NULL DEFAULT '新对话',
  summary LONGTEXT,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY idx_ai_conversation_actor (actor_id, updated_at)
);
CREATE TABLE IF NOT EXISTS ai_conversation_message (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  conversation_id BIGINT NOT NULL,
  role VARCHAR(20) NOT NULL,
  kind VARCHAR(20) NOT NULL DEFAULT 'text',
  tool_name VARCHAR(80),
  content LONGTEXT,
  detail LONGTEXT,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY idx_ai_conv_msg (conversation_id, id)
);

-- V013 赛事简介（见 V013__race_intro.sql）：详情顶部简介，AI 联网提取或手填。
ALTER TABLE race_event ADD COLUMN intro VARCHAR(1000);

-- V014 运动分享海报模板（见 V014__share_poster.sql）。
CREATE TABLE IF NOT EXISTS share_poster_template (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  code VARCHAR(64) NOT NULL,
  name VARCHAR(100) NOT NULL,
  category VARCHAR(50),
  description VARCHAR(500),
  width INT NOT NULL DEFAULT 1080,
  height INT NOT NULL DEFAULT 1440,
  background_url VARCHAR(500),
  cover_url VARCHAR(500),
  config_json LONGTEXT NOT NULL,
  sort_order INT NOT NULL DEFAULT 0,
  enabled TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_share_poster_template_code (code),
  KEY idx_share_poster_template_enabled (enabled, sort_order)
);
INSERT IGNORE INTO sys_role_permission(role_code,permission_code) VALUES('ADMIN','poster:admin');
INSERT IGNORE INTO share_poster_template(code,name,category,description,width,height,config_json,sort_order,enabled) VALUES('preset-sport','晨光冲刺','专业运动','日出城市跑道风，适合比赛与长距离',1080,1440,'{"width": 1080, "height": 1440, "background": {"type": "gradient", "from": "#1b2a4a", "to": "#b34700", "angle": 160, "overlay": 0.25}, "elements": [{"elementId": "brand", "elementType": "TEXT", "x": 80, "y": 70, "width": 920, "height": 60, "fontSize": 34, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFB35C", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "text": "跑虫 PAOCHONG"}, {"elementId": "date", "elementType": "DATA", "x": 80, "y": 140, "width": 920, "height": 50, "fontSize": 32, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFD9B0", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "sportDate"}, {"elementId": "distance", "elementType": "DATA", "x": 80, "y": 300, "width": 920, "height": 210, "fontSize": 170, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "运动距离", "labelSize": 30, "labelColor": "#FFD9B0", "showUnit": true, "unitSize": 54, "lineWidth": 6, "fieldCode": "distance"}, {"elementId": "route", "elementType": "ROUTE", "x": 80, "y": 600, "width": 920, "height": 380, "fontSize": 40, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFB35C", "textAlign": "left", "opacity": 1, "zIndex": 1, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 7}, {"elementId": "duration", "elementType": "DATA", "x": 80, "y": 1040, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "总用时", "labelSize": 26, "labelColor": "#FFD9B0", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "duration"}, {"elementId": "pace", "elementType": "DATA", "x": 570, "y": 1040, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均配速", "labelSize": 26, "labelColor": "#FFD9B0", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "avgPace"}, {"elementId": "hr", "elementType": "DATA", "x": 80, "y": 1180, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均心率", "labelSize": 26, "labelColor": "#FFD9B0", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fieldCode": "avgHeartRate"}, {"elementId": "cal", "elementType": "DATA", "x": 570, "y": 1180, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "消耗热量", "labelSize": 26, "labelColor": "#FFD9B0", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fieldCode": "calories"}, {"elementId": "slogan", "elementType": "TEXT", "x": 80, "y": 1340, "width": 920, "height": 50, "fontSize": 30, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFD9B0", "textAlign": "center", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "text": "小小跑虫，坚持向前。每一步都算数。"}]}',1,1);
INSERT IGNORE INTO share_poster_template(code,name,category,description,width,height,config_json,sort_order,enabled) VALUES('preset-nature','山野清晨','自然摄影','森林山径风，适合越野与晨跑',1080,1440,'{"width": 1080, "height": 1440, "background": {"type": "gradient", "from": "#0d2b1d", "to": "#3d7a4d", "angle": 150, "overlay": 0.2}, "elements": [{"elementId": "brand", "elementType": "TEXT", "x": 80, "y": 70, "width": 920, "height": 60, "fontSize": 34, "fontFamily": "sans", "fontWeight": "bold", "color": "#8FE3A8", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "text": "跑虫 PAOCHONG"}, {"elementId": "date", "elementType": "DATA", "x": 80, "y": 140, "width": 920, "height": 50, "fontSize": 32, "fontFamily": "sans", "fontWeight": "normal", "color": "#CDE8D2", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "sportDate"}, {"elementId": "distance", "elementType": "DATA", "x": 80, "y": 300, "width": 920, "height": 210, "fontSize": 170, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "运动距离", "labelSize": 30, "labelColor": "#CDE8D2", "showUnit": true, "unitSize": 54, "lineWidth": 6, "fieldCode": "distance"}, {"elementId": "route", "elementType": "ROUTE", "x": 80, "y": 600, "width": 920, "height": 380, "fontSize": 40, "fontFamily": "sans", "fontWeight": "normal", "color": "#8FE3A8", "textAlign": "left", "opacity": 1, "zIndex": 1, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 7}, {"elementId": "duration", "elementType": "DATA", "x": 80, "y": 1040, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "总用时", "labelSize": 26, "labelColor": "#CDE8D2", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "duration"}, {"elementId": "pace", "elementType": "DATA", "x": 570, "y": 1040, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均配速", "labelSize": 26, "labelColor": "#CDE8D2", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "avgPace"}, {"elementId": "hr", "elementType": "DATA", "x": 80, "y": 1180, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均心率", "labelSize": 26, "labelColor": "#CDE8D2", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fieldCode": "avgHeartRate"}, {"elementId": "cal", "elementType": "DATA", "x": 570, "y": 1180, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "消耗热量", "labelSize": 26, "labelColor": "#CDE8D2", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fieldCode": "calories"}, {"elementId": "slogan", "elementType": "TEXT", "x": 80, "y": 1340, "width": 920, "height": 50, "fontSize": 30, "fontFamily": "sans", "fontWeight": "normal", "color": "#CDE8D2", "textAlign": "center", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "text": "小小跑虫，坚持向前。每一步都算数。"}]}',2,1);
INSERT IGNORE INTO share_poster_template(code,name,category,description,width,height,config_json,sort_order,enabled) VALUES('preset-minimal','极简留白','极简风格','米白浅绿留白，数据一目了然',1080,1440,'{"width": 1080, "height": 1440, "background": {"type": "gradient", "from": "#f5f1e6", "to": "#cfe0c3", "angle": 140, "overlay": 0}, "elements": [{"elementId": "brand", "elementType": "TEXT", "x": 80, "y": 70, "width": 920, "height": 60, "fontSize": 34, "fontFamily": "sans", "fontWeight": "bold", "color": "#2e7d46", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "text": "跑虫 PAOCHONG"}, {"elementId": "date", "elementType": "DATA", "x": 80, "y": 140, "width": 920, "height": 50, "fontSize": 32, "fontFamily": "sans", "fontWeight": "normal", "color": "#5a6b5a", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "sportDate"}, {"elementId": "distance", "elementType": "DATA", "x": 80, "y": 300, "width": 920, "height": 210, "fontSize": 170, "fontFamily": "sans", "fontWeight": "bold", "color": "#1d2b1d", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "运动距离", "labelSize": 30, "labelColor": "#5a6b5a", "showUnit": true, "unitSize": 54, "lineWidth": 6, "fieldCode": "distance"}, {"elementId": "route", "elementType": "ROUTE", "x": 80, "y": 600, "width": 920, "height": 380, "fontSize": 40, "fontFamily": "sans", "fontWeight": "normal", "color": "#2e7d46", "textAlign": "left", "opacity": 1, "zIndex": 1, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 7}, {"elementId": "duration", "elementType": "DATA", "x": 80, "y": 1040, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#1d2b1d", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "总用时", "labelSize": 26, "labelColor": "#5a6b5a", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "duration"}, {"elementId": "pace", "elementType": "DATA", "x": 570, "y": 1040, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#1d2b1d", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均配速", "labelSize": 26, "labelColor": "#5a6b5a", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "avgPace"}, {"elementId": "hr", "elementType": "DATA", "x": 80, "y": 1180, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#1d2b1d", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均心率", "labelSize": 26, "labelColor": "#5a6b5a", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fieldCode": "avgHeartRate"}, {"elementId": "cal", "elementType": "DATA", "x": 570, "y": 1180, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#1d2b1d", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "消耗热量", "labelSize": 26, "labelColor": "#5a6b5a", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fieldCode": "calories"}, {"elementId": "slogan", "elementType": "TEXT", "x": 80, "y": 1340, "width": 920, "height": 50, "fontSize": 30, "fontFamily": "sans", "fontWeight": "normal", "color": "#5a6b5a", "textAlign": "center", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "text": "小小跑虫，坚持向前。每一步都算数。"}]}',3,1);
INSERT IGNORE INTO share_poster_template(code,name,category,description,width,height,config_json,sort_order,enabled) VALUES('preset-tech','荧光轨迹','科技运动','深蓝荧光绿 HUD 风',1080,1440,'{"width": 1080, "height": 1440, "background": {"type": "gradient", "from": "#050d1f", "to": "#0a2a3a", "angle": 150, "overlay": 0.15}, "elements": [{"elementId": "brand", "elementType": "TEXT", "x": 80, "y": 70, "width": 920, "height": 60, "fontSize": 34, "fontFamily": "sans", "fontWeight": "bold", "color": "#39ff6a", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "text": "跑虫 PAOCHONG"}, {"elementId": "date", "elementType": "DATA", "x": 80, "y": 140, "width": 920, "height": 50, "fontSize": 32, "fontFamily": "sans", "fontWeight": "normal", "color": "#9fd8c9", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "sportDate"}, {"elementId": "distance", "elementType": "DATA", "x": 80, "y": 300, "width": 920, "height": 210, "fontSize": 170, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "运动距离", "labelSize": 30, "labelColor": "#9fd8c9", "showUnit": true, "unitSize": 54, "lineWidth": 6, "fieldCode": "distance"}, {"elementId": "route", "elementType": "ROUTE", "x": 80, "y": 600, "width": 920, "height": 380, "fontSize": 40, "fontFamily": "sans", "fontWeight": "normal", "color": "#39ff6a", "textAlign": "left", "opacity": 1, "zIndex": 1, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 7}, {"elementId": "duration", "elementType": "DATA", "x": 80, "y": 1040, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "总用时", "labelSize": 26, "labelColor": "#9fd8c9", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "duration"}, {"elementId": "pace", "elementType": "DATA", "x": 570, "y": 1040, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均配速", "labelSize": 26, "labelColor": "#9fd8c9", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "avgPace"}, {"elementId": "hr", "elementType": "DATA", "x": 80, "y": 1180, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均心率", "labelSize": 26, "labelColor": "#9fd8c9", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fieldCode": "avgHeartRate"}, {"elementId": "cal", "elementType": "DATA", "x": 570, "y": 1180, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "消耗热量", "labelSize": 26, "labelColor": "#9fd8c9", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fieldCode": "calories"}, {"elementId": "slogan", "elementType": "TEXT", "x": 80, "y": 1340, "width": 920, "height": 50, "fontSize": 30, "fontFamily": "sans", "fontWeight": "normal", "color": "#9fd8c9", "textAlign": "center", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "text": "小小跑虫，坚持向前。每一步都算数。"}]}',4,1);
INSERT IGNORE INTO share_poster_template(code,name,category,description,width,height,config_json,sort_order,enabled) VALUES('preset-sunset','晚霞纪念','复古纪念','暖橙晚霞，适合纪念日跑',1080,1440,'{"width": 1080, "height": 1440, "background": {"type": "gradient", "from": "#3a1c4d", "to": "#e2703a", "angle": 160, "overlay": 0.2}, "elements": [{"elementId": "brand", "elementType": "TEXT", "x": 80, "y": 70, "width": 920, "height": 60, "fontSize": 34, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFC46B", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "text": "跑虫 PAOCHONG"}, {"elementId": "date", "elementType": "DATA", "x": 80, "y": 140, "width": 920, "height": 50, "fontSize": 32, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFE3C2", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "sportDate"}, {"elementId": "distance", "elementType": "DATA", "x": 80, "y": 300, "width": 920, "height": 210, "fontSize": 170, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFF7ED", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "运动距离", "labelSize": 30, "labelColor": "#FFE3C2", "showUnit": true, "unitSize": 54, "lineWidth": 6, "fieldCode": "distance"}, {"elementId": "route", "elementType": "ROUTE", "x": 80, "y": 600, "width": 920, "height": 380, "fontSize": 40, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFC46B", "textAlign": "left", "opacity": 1, "zIndex": 1, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 7}, {"elementId": "duration", "elementType": "DATA", "x": 80, "y": 1040, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFF7ED", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "总用时", "labelSize": 26, "labelColor": "#FFE3C2", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "duration"}, {"elementId": "pace", "elementType": "DATA", "x": 570, "y": 1040, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFF7ED", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均配速", "labelSize": 26, "labelColor": "#FFE3C2", "showUnit": true, "unitSize": 30, "lineWidth": 6, "fieldCode": "avgPace"}, {"elementId": "hr", "elementType": "DATA", "x": 80, "y": 1180, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFF7ED", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均心率", "labelSize": 26, "labelColor": "#FFE3C2", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fieldCode": "avgHeartRate"}, {"elementId": "cal", "elementType": "DATA", "x": 570, "y": 1180, "width": 430, "height": 110, "fontSize": 58, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFF7ED", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "消耗热量", "labelSize": 26, "labelColor": "#FFE3C2", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fieldCode": "calories"}, {"elementId": "slogan", "elementType": "TEXT", "x": 80, "y": 1340, "width": 920, "height": 50, "fontSize": 30, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFE3C2", "textAlign": "center", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#FFFFFF", "showUnit": true, "unitSize": 30, "lineWidth": 6, "text": "小小跑虫，坚持向前。每一步都算数。"}]}',5,1);
-- V015 海报 AI 预置模板（见 V015__poster_ai_presets.sql）。
INSERT IGNORE INTO share_poster_template(code,name,category,description,width,height,config_json,sort_order,enabled) VALUES('preset-male-runner','城市日出·男跑者','专业运动','AI 背景：男跑者城市日出，超大粗斜距离+指标网格',1080,1440,'{"width": 1080, "height": 1440, "background": {"type": "image", "url": "preset:poster-male", "overlay": 0.08}, "elements": [{"elementId": "brand", "elementType": "TEXT", "x": 64, "y": 54, "width": 700, "height": 64, "fontSize": 42, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true, "text": "跑虫 PAOCHONG"}, {"elementId": "slogan-top", "elementType": "TEXT", "x": 64, "y": 132, "width": 760, "height": 110, "fontSize": 44, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "text": "小小跑虫，坚持向前。"}, {"elementId": "route", "elementType": "ROUTE", "x": 64, "y": 520, "width": 440, "height": 140, "fontSize": 40, "fontFamily": "sans", "fontWeight": "bold", "color": "#A6FF00", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 7, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true}, {"elementId": "distance", "elementType": "DATA", "x": 56, "y": 700, "width": 980, "height": 250, "fontSize": 205, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": true, "label": "运动距离", "labelSize": 30, "labelColor": "#A6FF00", "showUnit": true, "unitSize": 72, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "distance", "unitColor": "#A6FF00"}, {"elementId": "line1", "elementType": "LINE", "x": 64, "y": 972, "width": 952, "height": 4, "fontSize": 40, "fontFamily": "sans", "fontWeight": "bold", "color": "#A6FF00", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 4, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true}, {"elementId": "duration", "elementType": "DATA", "x": 64, "y": 992, "width": 300, "height": 110, "fontSize": 54, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "运动时间", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 26, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "duration", "unitColor": "#FFFFFF"}, {"elementId": "pace", "elementType": "DATA", "x": 396, "y": 992, "width": 300, "height": 110, "fontSize": 54, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均配速", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 26, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgPace", "unitColor": "#FFFFFF"}, {"elementId": "cal", "elementType": "DATA", "x": 728, "y": 992, "width": 288, "height": 110, "fontSize": 54, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "消耗热量", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 26, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "calories", "unitColor": "#FFFFFF"}, {"elementId": "line2", "elementType": "LINE", "x": 64, "y": 1132, "width": 952, "height": 2, "fontSize": 40, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 0.35, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 2, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true}, {"elementId": "hr", "elementType": "DATA", "x": 64, "y": 1150, "width": 220, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均心率", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgHeartRate", "unitColor": "#FFFFFF"}, {"elementId": "cad", "elementType": "DATA", "x": 316, "y": 1150, "width": 220, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均步频", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgCadence", "unitColor": "#FFFFFF"}, {"elementId": "stride", "elementType": "DATA", "x": 568, "y": 1150, "width": 220, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均步幅", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgStride", "unitColor": "#FFFFFF"}, {"elementId": "elev", "elementType": "DATA", "x": 820, "y": 1150, "width": 196, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "累计爬升", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "elevationGain", "unitColor": "#FFFFFF"}, {"elementId": "slogan", "elementType": "TEXT", "x": 64, "y": 1296, "width": 700, "height": 64, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "text": "每一步都算数。"}, {"elementId": "date", "elementType": "DATA", "x": 64, "y": 1372, "width": 320, "height": 44, "fontSize": 30, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": false, "unitSize": 28, "lineWidth": 6, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true, "fieldCode": "sportDate"}, {"elementId": "loc", "elementType": "DATA", "x": 420, "y": 1372, "width": 420, "height": 44, "fontSize": 30, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": false, "unitSize": 28, "lineWidth": 6, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true, "fieldCode": "location"}]}',6,1);
INSERT IGNORE INTO share_poster_template(code,name,category,description,width,height,config_json,sort_order,enabled) VALUES('preset-female-runner','晨光背影·女跑者','专业运动','AI 背景：女跑者背影奔向日出，超大粗斜距离+指标网格',1080,1440,'{"width": 1080, "height": 1440, "background": {"type": "image", "url": "preset:poster-female", "overlay": 0.08}, "elements": [{"elementId": "brand", "elementType": "TEXT", "x": 64, "y": 54, "width": 700, "height": 64, "fontSize": 42, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true, "text": "跑虫 PAOCHONG"}, {"elementId": "slogan-top", "elementType": "TEXT", "x": 64, "y": 132, "width": 760, "height": 110, "fontSize": 44, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "text": "小小跑虫，坚持向前。每一步都算数。"}, {"elementId": "route", "elementType": "ROUTE", "x": 64, "y": 560, "width": 440, "height": 140, "fontSize": 40, "fontFamily": "sans", "fontWeight": "bold", "color": "#A6FF00", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 7, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true}, {"elementId": "distance", "elementType": "DATA", "x": 56, "y": 700, "width": 980, "height": 250, "fontSize": 205, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": true, "label": "运动距离", "labelSize": 30, "labelColor": "#A6FF00", "showUnit": true, "unitSize": 72, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "distance", "unitColor": "#A6FF00"}, {"elementId": "line1", "elementType": "LINE", "x": 64, "y": 972, "width": 952, "height": 4, "fontSize": 40, "fontFamily": "sans", "fontWeight": "bold", "color": "#A6FF00", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 4, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true}, {"elementId": "duration", "elementType": "DATA", "x": 64, "y": 992, "width": 300, "height": 110, "fontSize": 54, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "运动时间", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 26, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "duration", "unitColor": "#FFFFFF"}, {"elementId": "pace", "elementType": "DATA", "x": 396, "y": 992, "width": 300, "height": 110, "fontSize": 54, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均配速", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 26, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgPace", "unitColor": "#FFFFFF"}, {"elementId": "cal", "elementType": "DATA", "x": 728, "y": 992, "width": 288, "height": 110, "fontSize": 54, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "消耗热量", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 26, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "calories", "unitColor": "#FFFFFF"}, {"elementId": "line2", "elementType": "LINE", "x": 64, "y": 1132, "width": 952, "height": 2, "fontSize": 40, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 0.35, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 2, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true}, {"elementId": "hr", "elementType": "DATA", "x": 64, "y": 1150, "width": 220, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均心率", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgHeartRate", "unitColor": "#FFFFFF"}, {"elementId": "cad", "elementType": "DATA", "x": 316, "y": 1150, "width": 220, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均步频", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgCadence", "unitColor": "#FFFFFF"}, {"elementId": "stride", "elementType": "DATA", "x": 568, "y": 1150, "width": 220, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均步幅", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgStride", "unitColor": "#FFFFFF"}, {"elementId": "elev", "elementType": "DATA", "x": 820, "y": 1150, "width": 196, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "累计爬升", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "elevationGain", "unitColor": "#FFFFFF"}, {"elementId": "slogan", "elementType": "TEXT", "x": 64, "y": 1296, "width": 700, "height": 64, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "text": "每一步都算数。"}, {"elementId": "date", "elementType": "DATA", "x": 64, "y": 1372, "width": 320, "height": 44, "fontSize": 30, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": false, "unitSize": 28, "lineWidth": 6, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true, "fieldCode": "sportDate"}, {"elementId": "loc", "elementType": "DATA", "x": 420, "y": 1372, "width": 420, "height": 44, "fontSize": 30, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": false, "unitSize": 28, "lineWidth": 6, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true, "fieldCode": "location"}]}',7,1);
INSERT IGNORE INTO share_poster_template(code,name,category,description,width,height,config_json,sort_order,enabled) VALUES('preset-cartoon-bug','卡通跑虫','卡通趣味','AI 背景：卡通跑虫与女跑者湖边奔跑，超大粗斜距离+指标网格',1080,1440,'{"width": 1080, "height": 1440, "background": {"type": "image", "url": "preset:poster-cartoon", "overlay": 0.08}, "elements": [{"elementId": "brand", "elementType": "TEXT", "x": 64, "y": 54, "width": 700, "height": 64, "fontSize": 42, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true, "text": "跑虫 PAOCHONG"}, {"elementId": "slogan-top", "elementType": "TEXT", "x": 64, "y": 132, "width": 760, "height": 110, "fontSize": 44, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "text": "小小跑虫，坚持向前。每一步都算数。"}, {"elementId": "route", "elementType": "ROUTE", "x": 64, "y": 600, "width": 440, "height": 140, "fontSize": 40, "fontFamily": "sans", "fontWeight": "bold", "color": "#A6FF00", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 7, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true}, {"elementId": "distance", "elementType": "DATA", "x": 56, "y": 700, "width": 980, "height": 250, "fontSize": 205, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": true, "label": "运动距离", "labelSize": 30, "labelColor": "#A6FF00", "showUnit": true, "unitSize": 72, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "distance", "unitColor": "#A6FF00"}, {"elementId": "line1", "elementType": "LINE", "x": 64, "y": 972, "width": 952, "height": 4, "fontSize": 40, "fontFamily": "sans", "fontWeight": "bold", "color": "#A6FF00", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 4, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true}, {"elementId": "duration", "elementType": "DATA", "x": 64, "y": 992, "width": 300, "height": 110, "fontSize": 54, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "运动时间", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 26, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "duration", "unitColor": "#FFFFFF"}, {"elementId": "pace", "elementType": "DATA", "x": 396, "y": 992, "width": 300, "height": 110, "fontSize": 54, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均配速", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 26, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgPace", "unitColor": "#FFFFFF"}, {"elementId": "cal", "elementType": "DATA", "x": 728, "y": 992, "width": 288, "height": 110, "fontSize": 54, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "消耗热量", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 26, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "calories", "unitColor": "#FFFFFF"}, {"elementId": "line2", "elementType": "LINE", "x": 64, "y": 1132, "width": 952, "height": 2, "fontSize": 40, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 0.35, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 2, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true}, {"elementId": "hr", "elementType": "DATA", "x": 64, "y": 1150, "width": 220, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均心率", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgHeartRate", "unitColor": "#FFFFFF"}, {"elementId": "cad", "elementType": "DATA", "x": 316, "y": 1150, "width": 220, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均步频", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgCadence", "unitColor": "#FFFFFF"}, {"elementId": "stride", "elementType": "DATA", "x": 568, "y": 1150, "width": 220, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "平均步幅", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "avgStride", "unitColor": "#FFFFFF"}, {"elementId": "elev", "elementType": "DATA", "x": 820, "y": 1150, "width": 196, "height": 110, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": true, "label": "累计爬升", "labelSize": 25, "labelColor": "#DCE8DC", "showUnit": true, "unitSize": 22, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "fieldCode": "elevationGain", "unitColor": "#FFFFFF"}, {"elementId": "slogan", "elementType": "TEXT", "x": 64, "y": 1296, "width": 700, "height": 64, "fontSize": 46, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 28, "lineWidth": 6, "fontStyle": "italic", "letterSpacing": 0, "textShadow": true, "text": "每一步都算数。"}, {"elementId": "date", "elementType": "DATA", "x": 64, "y": 1372, "width": 320, "height": 44, "fontSize": 30, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": false, "unitSize": 28, "lineWidth": 6, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true, "fieldCode": "sportDate"}, {"elementId": "loc", "elementType": "DATA", "x": 420, "y": 1372, "width": 420, "height": 44, "fontSize": 30, "fontFamily": "sans", "fontWeight": "normal", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 2, "showLabel": false, "label": "", "labelSize": 26, "labelColor": "#E8F5E9", "showUnit": false, "unitSize": 28, "lineWidth": 6, "fontStyle": "normal", "letterSpacing": 0, "textShadow": true, "fieldCode": "location"}]}',8,1);
