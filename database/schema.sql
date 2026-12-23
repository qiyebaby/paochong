CREATE TABLE IF NOT EXISTS sys_user (
  id BIGINT PRIMARY KEY,
  username VARCHAR(64) NOT NULL,
  nickname VARCHAR(100) NOT NULL,
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_sys_user_username UNIQUE (username)
);
CREATE TABLE IF NOT EXISTS sys_setting (
  id BIGINT PRIMARY KEY,
  setting_key VARCHAR(100) NOT NULL,
  setting_value VARCHAR(8000) NOT NULL,
  updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_sys_setting_key UNIQUE (setting_key)
);
ALTER TABLE sys_setting ALTER COLUMN setting_value VARCHAR(8000);
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS password_hash VARCHAR(100);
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
  created_at TIMESTAMP(3) NOT NULL,
  updated_at TIMESTAMP(3) NOT NULL,
  deleted_at TIMESTAMP(3),
  CONSTRAINT fk_device_user FOREIGN KEY (user_id) REFERENCES sys_user(id),
  CONSTRAINT uq_device_owner UNIQUE (id,user_id),
  CONSTRAINT ck_device_provider CHECK (provider_code IN ('COROS','GARMIN','HUAWEI','XIAOMI','FIT_FILE','LOCAL_IMPORT'))
);
CREATE INDEX IF NOT EXISTS idx_device_owner ON user_device_config(user_id,deleted,provider_code,updated_at);
CREATE TABLE IF NOT EXISTS device_authorization (
  id BIGINT PRIMARY KEY,
  device_config_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  provider_code VARCHAR(32) NOT NULL,
  authorization_status VARCHAR(32) NOT NULL DEFAULT 'NOT_AUTHORIZED',
  platform_account_id VARCHAR(200),
  account_label VARCHAR(200),
  access_token_ciphertext CLOB,
  refresh_token_ciphertext CLOB,
  key_id VARCHAR(64),
  crypto_version INTEGER,
  expires_at TIMESTAMP(3),
  scopes CLOB,
  created_at TIMESTAMP(3) NOT NULL,
  updated_at TIMESTAMP(3) NOT NULL,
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
  started_at TIMESTAMP(3) NOT NULL,
  ended_at TIMESTAMP(3),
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
CREATE INDEX IF NOT EXISTS idx_sync_owner ON provider_sync_log(user_id,device_config_id,started_at);
CREATE TABLE IF NOT EXISTS running_activity (
  id BIGINT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  provider_code VARCHAR(32) NOT NULL,
  external_activity_id VARCHAR(128) NOT NULL,
  sport_type VARCHAR(32) NOT NULL,
  activity_name VARCHAR(100) NOT NULL,
  start_time TIMESTAMP(3) NOT NULL,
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
  created_at TIMESTAMP(3) NOT NULL,
  updated_at TIMESTAMP(3) NOT NULL,
  deleted_at TIMESTAMP(3),
  CONSTRAINT fk_activity_user FOREIGN KEY(user_id) REFERENCES sys_user(id),
  CONSTRAINT uq_activity_source UNIQUE(user_id,provider_code,external_activity_id),
  CONSTRAINT ck_activity_distance CHECK(distance_m>=0),
  CONSTRAINT ck_activity_duration CHECK(duration_s>=0 AND moving_duration_s>=0)
);
CREATE INDEX IF NOT EXISTS idx_activity_user_time ON running_activity(user_id,deleted,start_time,id);
CREATE INDEX IF NOT EXISTS idx_activity_user_source ON running_activity(user_id,provider_code,start_time);
ALTER TABLE device_authorization ADD COLUMN IF NOT EXISTS client_id VARCHAR(200);
ALTER TABLE device_authorization ADD COLUMN IF NOT EXISTS issuer VARCHAR(200);
ALTER TABLE device_authorization ADD COLUMN IF NOT EXISTS mcp_url VARCHAR(300);
CREATE TABLE IF NOT EXISTS coros_login_session (
  id VARCHAR(64) PRIMARY KEY,user_id BIGINT NOT NULL,device_config_id BIGINT NOT NULL,
  encrypted_payload CLOB,browser_login_url VARCHAR(4000),expires_at TIMESTAMP(3) NOT NULL,
  interval_seconds INTEGER NOT NULL,status VARCHAR(32) NOT NULL,message VARCHAR(500),
  created_at TIMESTAMP(3) NOT NULL,updated_at TIMESTAMP(3) NOT NULL,
  CONSTRAINT fk_coros_login_owner FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id)
);
CREATE INDEX IF NOT EXISTS idx_coros_login_owner ON coros_login_session(user_id,device_config_id,expires_at);
CREATE TABLE IF NOT EXISTS coros_data_snapshot (
  id VARCHAR(64) PRIMARY KEY,user_id BIGINT NOT NULL,device_config_id BIGINT NOT NULL,
  tool_name VARCHAR(100) NOT NULL,arguments_json CLOB NOT NULL,response_json CLOB NOT NULL,
  mapping_status VARCHAR(32) NOT NULL,captured_at TIMESTAMP(3) NOT NULL,
  CONSTRAINT fk_coros_snapshot_owner FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id)
);
CREATE INDEX IF NOT EXISTS idx_coros_snapshot_owner ON coros_data_snapshot(user_id,device_config_id,captured_at);
ALTER TABLE running_activity ADD COLUMN IF NOT EXISTS device_config_id BIGINT;
ALTER TABLE running_activity ADD COLUMN IF NOT EXISTS external_sport_type INTEGER;
ALTER TABLE running_activity ADD CONSTRAINT IF NOT EXISTS uq_activity_owner UNIQUE(id,user_id);
CREATE INDEX IF NOT EXISTS idx_activity_device ON running_activity(user_id,device_config_id,deleted,start_time);
CREATE TABLE IF NOT EXISTS coros_sync_state (
  device_config_id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,auto_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  interval_minutes INTEGER NOT NULL DEFAULT 15,history_days INTEGER NOT NULL DEFAULT 90,
  state_json CLOB NOT NULL,status VARCHAR(32) NOT NULL,next_run_at TIMESTAMP(3),
  revision INTEGER NOT NULL DEFAULT 0,updated_at TIMESTAMP(3) NOT NULL,
  CONSTRAINT fk_coros_sync_owner FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id)
);
CREATE TABLE IF NOT EXISTS coros_activity_detail (
  activity_id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,device_config_id BIGINT NOT NULL,
  payload_json CLOB NOT NULL,status VARCHAR(32) NOT NULL,fetched_at TIMESTAMP(3) NOT NULL,
  next_attempt_at TIMESTAMP(3),
  CONSTRAINT fk_coros_detail_activity FOREIGN KEY(activity_id,user_id) REFERENCES running_activity(id,user_id) ON DELETE CASCADE,
  CONSTRAINT fk_coros_detail_device FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id)
);

-- schema6: independent administration and user roles. Existing owners stay unchanged.
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS role VARCHAR(16) NOT NULL DEFAULT 'USER';
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS auth_version INTEGER NOT NULL DEFAULT 0;
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS permissions_custom BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS last_login_at TIMESTAMP(3);
ALTER TABLE sys_user ADD CONSTRAINT IF NOT EXISTS ck_user_role CHECK(role IN ('ADMIN','USER'));
CREATE INDEX IF NOT EXISTS idx_user_admin ON sys_user(role,enabled,created_at);
CREATE TABLE IF NOT EXISTS sys_role_permission(role_code VARCHAR(16) NOT NULL,permission_code VARCHAR(64) NOT NULL,PRIMARY KEY(role_code,permission_code));
CREATE TABLE IF NOT EXISTS sys_user_permission(user_id BIGINT NOT NULL,permission_code VARCHAR(64) NOT NULL,PRIMARY KEY(user_id,permission_code),CONSTRAINT fk_user_permission FOREIGN KEY(user_id) REFERENCES sys_user(id));
CREATE TABLE IF NOT EXISTS sys_platform(code VARCHAR(32) PRIMARY KEY,name VARCHAR(100) NOT NULL,enabled BOOLEAN NOT NULL,version INTEGER NOT NULL DEFAULT 0,updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS sys_admin_audit(id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,actor_id BIGINT NOT NULL,operation VARCHAR(64) NOT NULL,target VARCHAR(100) NOT NULL,created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,CONSTRAINT fk_admin_actor FOREIGN KEY(actor_id) REFERENCES sys_user(id));

-- schema7: normalized training labels and persistent route/supplement queue.
ALTER TABLE running_activity ADD COLUMN IF NOT EXISTS training_code VARCHAR(40);
ALTER TABLE running_activity ADD COLUMN IF NOT EXISTS training_kind VARCHAR(12);
ALTER TABLE running_activity ADD COLUMN IF NOT EXISTS training_label VARCHAR(80);
ALTER TABLE running_activity ADD COLUMN IF NOT EXISTS training_label_en VARCHAR(80);
ALTER TABLE running_activity ADD COLUMN IF NOT EXISTS route_status VARCHAR(32) DEFAULT 'NOT_FETCHED' NOT NULL;
CREATE TABLE IF NOT EXISTS running_activity_route (
  activity_id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,status VARCHAR(32) NOT NULL,
  payload_json CLOB NOT NULL,point_count INTEGER NOT NULL DEFAULT 0,
  fetched_at TIMESTAMP(3),next_attempt_at TIMESTAMP(3),attempts INTEGER NOT NULL DEFAULT 0,
  CONSTRAINT fk_route_activity FOREIGN KEY(activity_id,user_id) REFERENCES running_activity(id,user_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_route_retry ON running_activity_route(user_id,status,next_attempt_at);

-- schema8: private personal profiles, manual preferences, and per-device refresh leases.
CREATE TABLE IF NOT EXISTS user_profile (
  user_id BIGINT PRIMARY KEY,avatar CLOB,age INTEGER,birth_date DATE,weight_kg DECIMAL(6,2),signature VARCHAR(200),
  manual_fields CLOB NOT NULL DEFAULT '[]',sources_json CLOB NOT NULL DEFAULT '{}',
  version INTEGER NOT NULL DEFAULT 0,last_prompt_date DATE,updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_profile_owner FOREIGN KEY(user_id) REFERENCES sys_user(id) ON DELETE CASCADE,
  CONSTRAINT ck_profile_age CHECK(age BETWEEN 1 AND 120),CONSTRAINT ck_profile_weight CHECK(weight_kg BETWEEN 20 AND 500)
);
ALTER TABLE user_profile ADD COLUMN IF NOT EXISTS max_heart_rate INTEGER;
ALTER TABLE user_profile ADD COLUMN IF NOT EXISTS resting_heart_rate INTEGER;
CREATE TABLE IF NOT EXISTS user_profile_sync (
  device_config_id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
  next_attempt_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_profile_sync_owner FOREIGN KEY(device_config_id,user_id) REFERENCES user_device_config(id,user_id) ON DELETE CASCADE
);

-- schema8: Xiaomi Mi Fitness experimental source (unofficial QR sync).
ALTER TABLE user_device_config DROP CONSTRAINT IF EXISTS ck_device_provider;
ALTER TABLE user_device_config ADD CONSTRAINT ck_device_provider CHECK (provider_code IN ('COROS','GARMIN','HUAWEI','XIAOMI','FIT_FILE','LOCAL_IMPORT'));

-- 手动导入（FIT/TCX/GPX）记录：一次确认导入一行。schema.sql 每次启动以 mode=always 执行，
-- CREATE TABLE IF NOT EXISTS 使已有数据库启动时自动补建。
CREATE TABLE IF NOT EXISTS manual_import_log (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  user_id BIGINT NOT NULL,
  username VARCHAR(64) NOT NULL,
  file_name VARCHAR(500) NOT NULL,
  format VARCHAR(64) NOT NULL,
  success_count INTEGER NOT NULL DEFAULT 0,
  skipped_count INTEGER NOT NULL DEFAULT 0,
  failed_count INTEGER NOT NULL DEFAULT 0,
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_manual_import_user FOREIGN KEY(user_id) REFERENCES sys_user(id)
);
CREATE INDEX IF NOT EXISTS idx_manual_import_user ON manual_import_log(user_id,created_at,id);
ALTER TABLE manual_import_log ADD COLUMN IF NOT EXISTS activity_id BIGINT;
ALTER TABLE manual_import_log ADD COLUMN IF NOT EXISTS activity_start_time TIMESTAMP(3);

-- 跑团中心 Batch 002：跑友唯一编码（存 user_profile）、跑团相关表、数据共享设置。
-- schema.sql 每次启动以 mode=always 幂等执行，存量库自动补建；编码由后端生成回填。
ALTER TABLE user_profile ADD COLUMN IF NOT EXISTS runner_code VARCHAR(16);
ALTER TABLE user_profile ADD COLUMN IF NOT EXISTS runner_code_created_at TIMESTAMP(3);
CREATE UNIQUE INDEX IF NOT EXISTS uq_user_profile_runner_code ON user_profile(runner_code);
CREATE TABLE IF NOT EXISTS running_club (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  club_code VARCHAR(16) NOT NULL,
  club_name VARCHAR(100) NOT NULL,
  club_logo CLOB,
  description VARCHAR(500),
  region VARCHAR(100),
  club_type VARCHAR(32) NOT NULL DEFAULT 'GENERAL',
  join_type VARCHAR(16) NOT NULL DEFAULT 'APPROVAL',
  announcement VARCHAR(1000),
  owner_user_id BIGINT NOT NULL,
  member_count INTEGER NOT NULL DEFAULT 1,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  deleted BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_running_club_code UNIQUE (club_code),
  CONSTRAINT fk_running_club_owner FOREIGN KEY (owner_user_id) REFERENCES sys_user(id),
  CONSTRAINT ck_running_club_join CHECK (join_type IN ('PUBLIC','APPROVAL','INVITE')),
  CONSTRAINT ck_running_club_status CHECK (status IN ('ACTIVE','DISSOLVED'))
);
CREATE INDEX IF NOT EXISTS idx_running_club_owner ON running_club(owner_user_id,deleted,status);
CREATE INDEX IF NOT EXISTS idx_running_club_browse ON running_club(deleted,status,created_at);
CREATE TABLE IF NOT EXISTS running_club_member (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  club_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  role VARCHAR(16) NOT NULL DEFAULT 'MEMBER',
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  joined_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_club_member UNIQUE (club_id,user_id),
  CONSTRAINT fk_club_member_club FOREIGN KEY (club_id) REFERENCES running_club(id),
  CONSTRAINT fk_club_member_user FOREIGN KEY (user_id) REFERENCES sys_user(id),
  CONSTRAINT ck_club_member_role CHECK (role IN ('OWNER','ADMIN','MEMBER')),
  CONSTRAINT ck_club_member_status CHECK (status IN ('ACTIVE','LEFT','REMOVED'))
);
CREATE INDEX IF NOT EXISTS idx_club_member_user ON running_club_member(user_id,status);
CREATE INDEX IF NOT EXISTS idx_club_member_club ON running_club_member(club_id,status,user_id);
CREATE TABLE IF NOT EXISTS running_club_application (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  club_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  application_message VARCHAR(500),
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  reviewed_by BIGINT,
  reviewed_at TIMESTAMP(3),
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_club_application_club FOREIGN KEY (club_id) REFERENCES running_club(id),
  CONSTRAINT fk_club_application_user FOREIGN KEY (user_id) REFERENCES sys_user(id),
  CONSTRAINT ck_club_application_status CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED'))
);
CREATE INDEX IF NOT EXISTS idx_club_application_club ON running_club_application(club_id,status,created_at);
CREATE INDEX IF NOT EXISTS idx_club_application_user ON running_club_application(user_id,status);
CREATE TABLE IF NOT EXISTS running_club_invitation (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  club_id BIGINT NOT NULL,
  inviter_user_id BIGINT NOT NULL,
  invitee_user_id BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  expires_at TIMESTAMP(3),
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_club_invitation_club FOREIGN KEY (club_id) REFERENCES running_club(id),
  CONSTRAINT fk_club_invitation_inviter FOREIGN KEY (inviter_user_id) REFERENCES sys_user(id),
  CONSTRAINT fk_club_invitation_invitee FOREIGN KEY (invitee_user_id) REFERENCES sys_user(id),
  CONSTRAINT ck_club_invitation_status CHECK (status IN ('PENDING','ACCEPTED','REJECTED','EXPIRED','CANCELLED'))
);
CREATE INDEX IF NOT EXISTS idx_club_invitation_invitee ON running_club_invitation(invitee_user_id,status,created_at);
CREATE INDEX IF NOT EXISTS idx_club_invitation_club ON running_club_invitation(club_id,status);
CREATE TABLE IF NOT EXISTS running_data_sharing (
  user_id BIGINT PRIMARY KEY,
  share_activity BOOLEAN NOT NULL DEFAULT TRUE,
  share_detail BOOLEAN NOT NULL DEFAULT FALSE,
  share_heart_rate BOOLEAN NOT NULL DEFAULT FALSE,
  share_running_dynamics BOOLEAN NOT NULL DEFAULT FALSE,
  share_gps BOOLEAN NOT NULL DEFAULT FALSE,
  share_history BOOLEAN NOT NULL DEFAULT TRUE,
  share_history_days INTEGER NOT NULL DEFAULT 30,
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_data_sharing_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
ALTER TABLE running_data_sharing ADD COLUMN IF NOT EXISTS share_history_days INTEGER NOT NULL DEFAULT 30;
-- 跑友主页可见开关（默认开启，关闭后他人搜得到人但看不了主页）。
ALTER TABLE running_data_sharing ADD COLUMN IF NOT EXISTS homepage_visible BOOLEAN NOT NULL DEFAULT TRUE;
-- 跑团信息可见范围：MEMBER=全部成员，MANAGER=仅团长/副团长，默认全部成员。
ALTER TABLE running_club ADD COLUMN IF NOT EXISTS member_list_visibility VARCHAR(16) NOT NULL DEFAULT 'MEMBER';
ALTER TABLE running_club ADD COLUMN IF NOT EXISTS feed_visibility VARCHAR(16) NOT NULL DEFAULT 'MEMBER';
ALTER TABLE running_club ADD COLUMN IF NOT EXISTS leaderboard_visibility VARCHAR(16) NOT NULL DEFAULT 'MEMBER';
ALTER TABLE running_club ADD COLUMN IF NOT EXISTS compare_visibility VARCHAR(16) NOT NULL DEFAULT 'MEMBER';
-- 管理端跑团运营：置顶与热度值，影响跑团广场推荐排序（置顶优先，其次热度，再活跃度）。
ALTER TABLE running_club ADD COLUMN IF NOT EXISTS pinned BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE running_club ADD COLUMN IF NOT EXISTS pinned_at TIMESTAMP(3);
ALTER TABLE running_club ADD COLUMN IF NOT EXISTS heat_value INTEGER NOT NULL DEFAULT 0;
CREATE TABLE IF NOT EXISTS running_club_operation_log (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  club_id BIGINT,
  operator_user_id BIGINT NOT NULL,
  operation_type VARCHAR(64) NOT NULL,
  target_user_id BIGINT,
  operation_detail VARCHAR(1000),
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_club_log_club FOREIGN KEY (club_id) REFERENCES running_club(id),
  CONSTRAINT fk_club_log_operator FOREIGN KEY (operator_user_id) REFERENCES sys_user(id),
  CONSTRAINT fk_club_log_target FOREIGN KEY (target_user_id) REFERENCES sys_user(id)
);
CREATE INDEX IF NOT EXISTS idx_club_log_club ON running_club_operation_log(club_id,created_at);

-- 跑团中心 Batch 005：单次运动对跑团隐藏标记（仅所有者可设置，他人动态/详情均不可见）。
CREATE TABLE IF NOT EXISTS running_activity_visibility (
  activity_id BIGINT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  hidden BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_activity_visibility_activity FOREIGN KEY (activity_id) REFERENCES running_activity(id) ON DELETE CASCADE,
  CONSTRAINT fk_activity_visibility_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_activity_visibility_user ON running_activity_visibility(user_id,hidden);

-- AI 用户管理：is_ai 为内部标记，前台不展示徽章；行为配置与行为日志独立存表。
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS is_ai BOOLEAN NOT NULL DEFAULT FALSE;
CREATE TABLE IF NOT EXISTS ai_user_config (
  user_id BIGINT PRIMARY KEY,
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
  last_active_at TIMESTAMP(3),
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_ai_config_user FOREIGN KEY(user_id) REFERENCES sys_user(id) ON DELETE CASCADE,
  CONSTRAINT ck_ai_level CHECK(level IN ('BEGINNER','NORMAL','ADVANCED','LONG')),
  CONSTRAINT ck_ai_probability CHECK(probability BETWEEN 0 AND 100)
);
CREATE TABLE IF NOT EXISTS ai_user_log (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  user_id BIGINT NOT NULL,
  action VARCHAR(40) NOT NULL,
  detail VARCHAR(500),
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_ai_log_user FOREIGN KEY(user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_ai_log_user ON ai_user_log(user_id,created_at);
CREATE INDEX IF NOT EXISTS idx_ai_log_created ON ai_user_log(created_at);

CREATE TABLE IF NOT EXISTS ai_impersonation_token (
  token_hash VARCHAR(64) PRIMARY KEY,
  user_id BIGINT NOT NULL,
  admin_id BIGINT,
  expires_at TIMESTAMP(3) NOT NULL,
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_ai_impersonate_user FOREIGN KEY(user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);

-- 我的跑团生态改版：成员动态已读状态（未读数按上次阅读时间计算）
CREATE TABLE IF NOT EXISTS running_club_read_state (
  club_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  last_read_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (club_id,user_id),
  CONSTRAINT fk_club_read_club FOREIGN KEY (club_id) REFERENCES running_club(id),
  CONSTRAINT fk_club_read_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);

-- 个人中心跑友关系：单向申请、双向好友；一行一对，拒绝后可复用行重新申请。
CREATE TABLE IF NOT EXISTS running_runner_friend (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  requester_id BIGINT NOT NULL,
  addressee_id BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_runner_friend_pair UNIQUE (requester_id,addressee_id),
  CONSTRAINT ck_runner_friend_self CHECK (requester_id<>addressee_id),
  CONSTRAINT ck_runner_friend_status CHECK (status IN ('PENDING','ACCEPTED','REJECTED')),
  CONSTRAINT fk_runner_friend_requester FOREIGN KEY (requester_id) REFERENCES sys_user(id) ON DELETE CASCADE,
  CONSTRAINT fk_runner_friend_addressee FOREIGN KEY (addressee_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_runner_friend_addressee ON running_runner_friend(addressee_id,status);
CREATE INDEX IF NOT EXISTS idx_runner_friend_requester ON running_runner_friend(requester_id,status);

-- 记住我：7 天滑动续期 token（只存哈希），勾选时后端重启不掉登录；旧 30 天存量启动时截断到 7 天。
CREATE TABLE IF NOT EXISTS auth_remember_token (
  token_hash VARCHAR(64) PRIMARY KEY,
  user_id BIGINT NOT NULL,
  auth_version INT NOT NULL DEFAULT 0,
  expires_at TIMESTAMP(3) NOT NULL,
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_remember_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_remember_user ON auth_remember_token(user_id);

-- 马拉松赛事日历（马历）一期：赛事库只认官方源，查不到标待官方确认。
CREATE TABLE IF NOT EXISTS race_event (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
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
  status_note VARCHAR(500),
  source_url VARCHAR(500),
  image_url CLOB,
  landmark VARCHAR(100),
  source_verified_at TIMESTAMP(3),
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_race_date ON race_event(race_date);
CREATE TABLE IF NOT EXISTS race_announcement (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  race_id BIGINT NOT NULL,
  category VARCHAR(30) NOT NULL,
  title VARCHAR(300) NOT NULL,
  url VARCHAR(500),
  source_name VARCHAR(100),
  published_at DATE,
  is_official BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_race_announcement_race FOREIGN KEY (race_id) REFERENCES race_event(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_race_announcement_race ON race_announcement(race_id);
CREATE TABLE IF NOT EXISTS user_race_favorite (
  user_id BIGINT NOT NULL,
  race_id BIGINT NOT NULL,
  kind VARCHAR(20) NOT NULL DEFAULT 'FAVORITE',
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, race_id),
  CONSTRAINT fk_race_favorite_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE,
  CONSTRAINT fk_race_favorite_race FOREIGN KEY (race_id) REFERENCES race_event(id) ON DELETE CASCADE
);

-- 马历二期（schema 20）：收藏只保留布尔语义（想跑/已报名旧 kind 行在 data.sql 一次性迁为 FAVORITE，
-- 行存在即已收藏）；赛事同步核查日志。自动同步只核查官方链接可达性与报名状态推导，
-- 赛事内容更新走人工/AI 检索录入，不由同步抓取改写。
ALTER TABLE user_race_favorite DROP CONSTRAINT IF EXISTS ck_race_favorite_kind;
ALTER TABLE user_race_favorite ALTER COLUMN kind SET DEFAULT 'FAVORITE';
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS last_status VARCHAR(20);
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS last_link_ok BOOLEAN;
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS last_checked_at TIMESTAMP(3);
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS image_url CLOB;
ALTER TABLE race_event ADD COLUMN IF NOT EXISTS landmark VARCHAR(100);
CREATE TABLE IF NOT EXISTS race_sync_log (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  triggered_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  trigger_type VARCHAR(20) NOT NULL,
  checked_count INTEGER NOT NULL DEFAULT 0,
  reachable_count INTEGER NOT NULL DEFAULT 0,
  status_changes INTEGER NOT NULL DEFAULT 0,
  message VARCHAR(1000),
  CONSTRAINT ck_race_sync_trigger CHECK (trigger_type IN ('MANUAL','WEEKLY'))
);
CREATE INDEX IF NOT EXISTS idx_race_sync_log_time ON race_sync_log(triggered_at DESC, id DESC);

-- 心率分区引擎：乳酸阈值心率、参数历史快照、可配置分区比例规则。
ALTER TABLE user_profile ADD COLUMN IF NOT EXISTS lactate_threshold_heart_rate INTEGER;
CREATE TABLE IF NOT EXISTS user_hr_param_history (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  user_id BIGINT NOT NULL,age INTEGER,max_heart_rate INTEGER,resting_heart_rate INTEGER,
  lactate_threshold_heart_rate INTEGER,zone_model VARCHAR(20),source VARCHAR(32),
  data_confidence VARCHAR(20),effective_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_hr_history_owner FOREIGN KEY(user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_hr_history_user_time ON user_hr_param_history(user_id,effective_at DESC);
CREATE TABLE IF NOT EXISTS heart_rate_zone_rule (
  zone_model VARCHAR(20) NOT NULL,zone_count INTEGER NOT NULL,zone_number INTEGER NOT NULL,
  zone_name VARCHAR(64) NOT NULL,lower_ratio DECIMAL(6,4),upper_ratio DECIMAL(6,4),
  display_order INTEGER NOT NULL DEFAULT 0,enabled BOOLEAN NOT NULL DEFAULT TRUE,
  PRIMARY KEY(zone_model,zone_count,zone_number)
);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',5,1,'恢复区',NULL,0.741,1 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=5 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',5,2,'有氧基础区',0.741,0.806,2 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=5 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',5,3,'有氧动力区',0.806,0.871,3 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=5 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',5,4,'无氧阈值区',0.871,0.935,4 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=5 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',5,5,'最大摄氧量区',0.935,NULL,5 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=5 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,1,'积极恢复区',NULL,0.79,1 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,2,'有氧耐力区',0.79,0.89,2 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,3,'有氧动力区',0.89,0.93,3 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,4,'乳酸阈区',0.93,0.96,4 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,5,'速度耐力区',0.96,1.0,5 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',6,6,'无氧动力区',1.0,NULL,6 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=6 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,1,'恢复/热身 (W)',NULL,0.73,1 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,2,'轻松跑 (E)',0.73,0.83,2 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,3,'马拉松配速 (M)',0.83,0.89,3 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,4,'乳酸阈值 (T)',0.89,0.92,4 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,5,'无氧耐力 (A)',0.92,0.96,5 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,6,'最大摄氧 (I)',0.96,1.0,6 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRMAX',7,7,'爆发力训练 (R)',1.0,NULL,7 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRMAX' AND zone_count=7 AND zone_number=7);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',5,1,'恢复区',NULL,0.6,1 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=5 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',5,2,'有氧基础区',0.6,0.7,2 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=5 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',5,3,'有氧动力区',0.7,0.8,3 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=5 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',5,4,'无氧阈值区',0.8,0.9,4 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=5 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',5,5,'最大摄氧量区',0.9,NULL,5 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=5 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,1,'积极恢复区',NULL,0.6,1 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=6 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,2,'有氧耐力区',0.6,0.7,2 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=6 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,3,'有氧动力区',0.7,0.8,3 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=6 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,4,'乳酸阈区',0.8,0.88,4 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=6 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,5,'速度耐力区',0.88,0.94,5 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=6 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',6,6,'无氧动力区',0.94,NULL,6 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=6 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,1,'恢复/热身 (W)',NULL,0.55,1 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=7 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,2,'轻松跑 (E)',0.55,0.65,2 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=7 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,3,'马拉松配速 (M)',0.65,0.75,3 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=7 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,4,'乳酸阈值 (T)',0.75,0.82,4 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=7 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,5,'无氧耐力 (A)',0.82,0.88,5 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=7 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,6,'最大摄氧 (I)',0.88,0.94,6 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=7 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'HRR',7,7,'爆发力训练 (R)',0.94,NULL,7 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='HRR' AND zone_count=7 AND zone_number=7);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',5,1,'恢复区',NULL,0.85,1 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=5 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',5,2,'有氧基础区',0.85,0.9,2 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=5 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',5,3,'有氧动力区',0.9,0.95,3 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=5 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',5,4,'无氧阈值区',0.95,1.02,4 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=5 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',5,5,'最大摄氧量区',1.02,NULL,5 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=5 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,1,'积极恢复区',NULL,0.85,1 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,2,'有氧耐力区',0.85,0.9,2 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,3,'有氧动力区',0.9,0.95,3 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,4,'乳酸阈区',0.95,1.0,4 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,5,'速度耐力区',1.0,1.06,5 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',6,6,'无氧动力区',1.06,NULL,6 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=6 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,1,'恢复/热身 (W)',NULL,0.82,1 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=1);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,2,'轻松跑 (E)',0.82,0.88,2 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=2);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,3,'马拉松配速 (M)',0.88,0.92,3 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=3);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,4,'乳酸阈值 (T)',0.92,0.97,4 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=4);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,5,'无氧耐力 (A)',0.97,1.0,5 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=5);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,6,'最大摄氧 (I)',1.0,1.05,6 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=6);
INSERT INTO heart_rate_zone_rule(zone_model,zone_count,zone_number,zone_name,lower_ratio,upper_ratio,display_order) SELECT 'LTHR',7,7,'爆发力训练 (R)',1.05,NULL,7 WHERE NOT EXISTS(SELECT 1 FROM heart_rate_zone_rule WHERE zone_model='LTHR' AND zone_count=7 AND zone_number=7);

-- 出生年月：年龄改为动态计算，不再每年手改。存量 age 迁移为近似出生年（标注 birth_approx），
-- 已有 birth_date 的拆年月。保存出生年月时会清空旧 age 列，迁移不会复活已清除的值。
ALTER TABLE user_profile ADD COLUMN IF NOT EXISTS birth_year INTEGER;
ALTER TABLE user_profile ADD COLUMN IF NOT EXISTS birth_month INTEGER;
ALTER TABLE user_profile ADD COLUMN IF NOT EXISTS birth_approx BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE user_profile SET birth_year=YEAR(birth_date),birth_month=MONTH(birth_date) WHERE birth_year IS NULL AND birth_date IS NOT NULL;
UPDATE user_profile SET birth_year=YEAR(CURRENT_DATE)-age,birth_approx=TRUE WHERE birth_year IS NULL AND age IS NOT NULL AND age>=1 AND age<=120;
