-- V002 查询性能索引（2026-12-24 审计，见审计报告）。
-- CREATE INDEX IF NOT EXISTS 由 MysqlSchemaInitializer 查 information_schema 兜底，
-- 新装库 master 已含同名索引时跳过，不重复执行报错。MySQL 5.6/5.7/8.0 通用。
-- 大表加索引需扫描全表，启动首次执行可能耗时（活动表量级最大），属一次性成本。

-- 全站排行榜/跑团统计聚合：按 deleted+sport_type+start_time 范围扫，覆盖 user_id/distance/duration，
-- 避免回表；旧写法无此索引必全表扫描（5 万活动实测月榜聚合 89ms -> 50ms）。
CREATE INDEX IF NOT EXISTS idx_activity_ranking ON running_activity(deleted,sport_type,start_time,user_id,distance_m,duration_s);
-- 我的跑团/成员关系：user -> club 覆盖索引（旧 idx_club_member_user 只有 user_id,status）。
CREATE INDEX IF NOT EXISTS idx_club_member_user_club ON running_club_member(user_id,status,club_id);
-- 高驰快照按工具取最新：旧索引缺 tool_name，过滤+排序走 filesort。
CREATE INDEX IF NOT EXISTS idx_snapshot_tool ON coros_data_snapshot(user_id,device_config_id,tool_name,captured_at);
-- 设备卡片同步日志按 operation_kind 取最新：旧索引缺 operation_kind/ended_at。
CREATE INDEX IF NOT EXISTS idx_sync_log_op ON provider_sync_log(user_id,device_config_id,operation_kind,started_at,ended_at);
-- AI 用户定时任务只扫 running 的、列表按 last_active_at 排序。
CREATE INDEX IF NOT EXISTS idx_ai_config_running ON ai_user_config(running,last_active_at);
-- 记住我令牌过期清理按 expires_at。
CREATE INDEX IF NOT EXISTS idx_remember_expires ON auth_remember_token(expires_at);
-- 赛事公告按 race+category+published_at 排序（旧索引只有 race_id）。
CREATE INDEX IF NOT EXISTS idx_race_announcement_cat ON race_announcement(race_id,category,published_at);
-- 过期清理/通知/轮询：邀请过期更新、模拟登录 token 清理、申请结果通知、被移除通知、高驰 5 秒轮询。
CREATE INDEX IF NOT EXISTS idx_invitation_expire ON running_club_invitation(status,expires_at);
CREATE INDEX IF NOT EXISTS idx_impersonation_expires ON ai_impersonation_token(expires_at);
CREATE INDEX IF NOT EXISTS idx_club_application_reviewed ON running_club_application(user_id,status,reviewed_at);
CREATE INDEX IF NOT EXISTS idx_club_log_target ON running_club_operation_log(target_user_id,operation_type,created_at);
CREATE INDEX IF NOT EXISTS idx_device_provider_poll ON user_device_config(provider_code,deleted,enabled,user_id);
