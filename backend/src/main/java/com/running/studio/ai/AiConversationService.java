package com.running.studio.ai;

import com.running.studio.ai.AiModelService.Message;
import com.running.studio.common.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 对话记忆：会话与消息后端持久化（V012），刷新/隔天回来恢复同一对话，黑窗口一直聊。
 * 每轮请求由后端拼完整历史上下文：超长时旧消息压成摘要（存 summary 列）+ 近期原文，
 * 工具调用与结果、确认卡、错误原文都进消息表并参与上下文，不靠前端 localStorage。
 */
@Service
public class AiConversationService {
    /** 上下文总字符预算：超过则旧消息摘要化，只保留近期原文。 */
    static final int CONTEXT_CHARS = 24000;
    static final int RECENT_CHARS = 16000;
    static final int SUMMARY_CHARS = 4000;

    public record ConversationSummary(String id, String title, Instant updatedAt, int messageCount) {}
    public record StoredMessage(String id, String role, String kind, String toolName,
                                String content, String detail, Instant createdAt) {}
    public record ConversationDetail(String id, String title, Instant updatedAt,
                                     List<StoredMessage> messages) {}

    private final JdbcTemplate jdbc;

    public AiConversationService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<ConversationSummary> list(long actor, int limit) {
        int capped = Math.max(1, Math.min(limit, 100));
        return jdbc.query(
            "SELECT c.id, c.title, c.updated_at, COUNT(m.id) FROM ai_conversation c "
                + "LEFT JOIN ai_conversation_message m ON m.conversation_id = c.id "
                + "WHERE c.actor_id = ? GROUP BY c.id, c.title, c.updated_at "
                + "ORDER BY c.updated_at DESC, c.id DESC LIMIT ?",
            (row, i) -> new ConversationSummary(String.valueOf(row.getLong(1)), row.getString(2),
                instant(row.getTimestamp(3)), row.getInt(4)),
            actor, capped);
    }

    public ConversationDetail get(long actor, long conversationId) {
        var rows = jdbc.query(
            "SELECT title, updated_at FROM ai_conversation WHERE id = ? AND actor_id = ?",
            (row, i) -> new Object[] { row.getString(1), instant(row.getTimestamp(2)) },
            conversationId, actor);
        if (rows.isEmpty()) throw new ApiException(404, "对话不存在或不属于你");
        List<StoredMessage> messages = jdbc.query(
            "SELECT id, role, kind, tool_name, content, detail, created_at "
                + "FROM ai_conversation_message WHERE conversation_id = ? ORDER BY id",
            (row, i) -> new StoredMessage(String.valueOf(row.getLong(1)), row.getString(2),
                row.getString(3), row.getString(4), row.getString(5), row.getString(6),
                instant(row.getTimestamp(7))),
            conversationId);
        return new ConversationDetail(String.valueOf(conversationId),
            String.valueOf(rows.get(0)[0]), (Instant) rows.get(0)[1], messages);
    }

    public long create(long actor, String title) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement(
                "INSERT INTO ai_conversation(actor_id, title) VALUES(?, ?)",
                java.sql.Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, actor);
            ps.setString(2, title == null || title.isBlank() ? "新对话" : abbreviate(title.trim(), 60));
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    @Transactional
    public void delete(long actor, long conversationId) {
        if (jdbc.update("DELETE FROM ai_conversation WHERE id = ? AND actor_id = ?",
                conversationId, actor) == 0)
            throw new ApiException(404, "对话不存在或不属于你");
        jdbc.update("DELETE FROM ai_conversation_message WHERE conversation_id = ?", conversationId);
    }

    /** 校验归属并返回标题；不存在/不属于该管理员直接 404。 */
    public void requireOwned(long actor, long conversationId) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM ai_conversation WHERE id = ? AND actor_id = ?",
            Integer.class, conversationId, actor);
        if (count == null || count == 0) throw new ApiException(404, "对话不存在或不属于你");
    }

    public void append(long conversationId, String role, String kind, String toolName,
                       String content, String detail) {
        jdbc.update("INSERT INTO ai_conversation_message(conversation_id, role, kind, tool_name, content, detail) "
                + "VALUES(?, ?, ?, ?, ?, ?)",
            conversationId, role, kind == null ? "text" : kind, toolName,
            content == null ? "" : content, detail);
        jdbc.update("UPDATE ai_conversation SET updated_at = CURRENT_TIMESTAMP(3) WHERE id = ?",
            conversationId);
        if ("user".equals(role) && content != null && !content.isBlank())
            jdbc.update("UPDATE ai_conversation SET title = ? WHERE id = ? AND title = '新对话'",
                abbreviate(content.trim(), 60), conversationId);
    }

    /**
     * 拼本轮上下文：完整历史（用户/助手原文 + 工具调用与结果）；
     * 超预算时旧消息压成摘要存回 summary 列，上下文 = 摘要 + 近期原文，隔天回来也不丢记忆。
     */
    public List<Message> contextMessages(long actor, long conversationId) {
        requireOwned(actor, conversationId);
        ConversationDetail detail = get(actor, conversationId);
        List<StoredMessage> all = detail.messages().stream()
            .filter(m -> !"error".equals(m.kind()))
            .toList();
        int total = all.stream().mapToInt(m -> length(m.content()) + length(m.detail())).sum();
        if (total <= CONTEXT_CHARS) return toMessages(all);

        // 从尾部保留近期原文，旧消息摘要化。
        List<StoredMessage> recent = new ArrayList<>();
        int used = 0;
        for (int i = all.size() - 1; i >= 0; i--) {
            StoredMessage m = all.get(i);
            int len = Math.min(length(m.content()), 4000) + Math.min(length(m.detail()), 2000);
            if (!recent.isEmpty() && used + len > RECENT_CHARS) break;
            used += len;
            recent.add(0, m);
        }
        List<StoredMessage> older = all.subList(0, all.size() - recent.size());
        String summary = summarize(older);
        jdbc.update("UPDATE ai_conversation SET summary = ? WHERE id = ?", summary, conversationId);
        List<Message> out = new ArrayList<>();
        out.add(Message.system("以下是本对话较早内容的摘要（完整原文已存档，摘要供你保持记忆连续）：\n" + summary));
        out.addAll(toMessages(recent));
        return out;
    }

    /** 旧消息抽取式摘要：逐条保留角色与要点，工具结果保留结论行，不编造。 */
    static String summarize(List<StoredMessage> older) {
        StringBuilder out = new StringBuilder();
        for (StoredMessage m : older) {
            String label = switch (m.kind() == null ? "text" : m.kind()) {
                case "tool" -> "调用工具" + (m.toolName() == null ? "" : " " + m.toolName());
                case "tool_result" -> "工具结果" + (m.toolName() == null ? "" : " " + m.toolName());
                case "proposal" -> "生成补全确认卡";
                case "search" -> "联网检索候选";
                case "batch" -> "批量更新清单";
                default -> "user".equals(m.role()) ? "用户" : "AI";
            };
            String text = m.content() == null ? "" : m.content().replaceAll("\\s+", " ").trim();
            if (text.isBlank() && m.detail() != null)
                text = m.detail().replaceAll("\\s+", " ").trim();
            if (text.isBlank()) continue;
            String line = "- " + label + "：" + abbreviate(text, 160) + "\n";
            if (out.length() + line.length() > SUMMARY_CHARS) {
                out.append("- …（更早内容已省略）\n");
                break;
            }
            out.append(line);
        }
        return out.toString().trim();
    }

    private static List<Message> toMessages(List<StoredMessage> stored) {
        List<Message> out = new ArrayList<>();
        for (StoredMessage m : stored) {
            String content = m.content() == null ? "" : m.content();
            switch (m.kind() == null ? "text" : m.kind()) {
                case "tool" -> out.add(Message.assistant(
                    "调用工具 " + m.toolName() + "，参数 " + abbreviate(m.detail(), 1000)));
                case "tool_result" -> out.add(Message.user(
                    "工具 " + m.toolName() + " 的真实执行结果：" + abbreviate(
                        content.isBlank() ? m.detail() : content, 4000)));
                case "proposal" -> out.add(Message.assistant(
                    "已生成补全确认卡：" + abbreviate(content, 1000)));
                case "search" -> out.add(Message.assistant(
                    "已联网检索并展示候选：" + abbreviate(content, 1000)));
                case "batch" -> out.add(Message.assistant(
                    "已生成批量更新清单卡：" + abbreviate(content, 1000)));
                default -> {
                    if (!content.isBlank())
                        out.add("user".equals(m.role()) ? Message.user(content) : Message.assistant(content));
                }
            }
        }
        return out;
    }

    private static int length(String s) { return s == null ? 0 : s.length(); }
    private static Instant instant(Timestamp ts) { return ts == null ? null : ts.toInstant(); }
    static String abbreviate(String text, int max) {
        if (text == null) return "";
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
