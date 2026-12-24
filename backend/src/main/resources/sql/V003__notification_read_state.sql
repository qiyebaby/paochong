-- V003 站内通知已读状态（2026-12-24）：好友申请等通知统一进通知列表，
-- 未读红点按上次打开通知列表的时间计算。master 已含同表时 IF NOT EXISTS 跳过。
CREATE TABLE IF NOT EXISTS running_notification_read_state (
  user_id BIGINT NOT NULL PRIMARY KEY,
  last_read_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_notification_read_user FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
