package com.running.studio.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.running.studio.ai.AiConversationService.StoredMessage;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 对话记忆：旧消息摘要保留要点与工具结论，超长上下文不丢记忆。 */
class AiConversationServiceTest {
    @Test void summarizeKeepsUserToolAndAssistantPoints() {
        String summary = AiConversationService.summarize(List.of(
            new StoredMessage("1", "user", "text", null, "横琴马拉松你看看", null, null),
            new StoredMessage("2", "assistant", "tool", "list_races", "调用工具：查询赛事列表", "{}", null),
            new StoredMessage("3", "tool", "tool_result", "list_races", "查到 2 场赛事", "{}", null),
            new StoredMessage("4", "assistant", "text", null, "2026 横琴报名时间缺失", null, null)));
        assertTrue(summary.contains("用户：横琴马拉松你看看"));
        assertTrue(summary.contains("工具结果 list_races：查到 2 场赛事"));
        assertTrue(summary.contains("AI：2026 横琴报名时间缺失"));
    }

    @Test void summarizeCapsLength() {
        var many = new java.util.ArrayList<StoredMessage>();
        for (int i = 0; i < 200; i++)
            many.add(new StoredMessage(String.valueOf(i), "user", "text", null,
                "第" + i + "条很长的问题".repeat(20), null, null));
        String summary = AiConversationService.summarize(many);
        assertTrue(summary.length() <= AiConversationService.SUMMARY_CHARS + 50);
        assertTrue(summary.contains("更早内容已省略"));
    }
}
