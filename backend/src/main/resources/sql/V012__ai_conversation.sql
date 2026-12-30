-- V012 AI 对话记忆（2026-12-30）：会话与消息后端持久化，刷新/隔天回来恢复同一对话；
-- 工具调用与结果、确认卡、错误原文都进消息表，上下文由后端按历史+摘要拼装。
-- 启动自动执行、无需手动跑（登记于 schema_migration）；CREATE TABLE IF NOT EXISTS 幂等，
-- MySQL 5.6/5.7/8.0 通用。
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
