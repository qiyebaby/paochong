package com.running.studio.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** 模型脏 JSON 容错解析：代码块/说明/截断/单引号/尾逗号/final 包装。 */
class AiJsonParseTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void markdownFenceAndChatter() {
        var node = AiModelService.parseJsonText("好的，结果如下：\n```json\n{\"name\":\"横琴马拉松\",\"scale\":20000}\n```\n以上。", json);
        assertEquals("横琴马拉松", node.path("name").asText());
        assertEquals(20000, node.path("scale").asInt());
    }

    @Test void trailingCommaAndSingleQuotes() {
        var node = AiModelService.parseJsonText("{'name':'横琴','events':['全程马拉松','半程马拉松',],}", json);
        assertEquals("横琴", node.path("name").asText());
        assertEquals(2, node.path("events").size());
    }

    @Test void truncatedObjectAndString() {
        var node = AiModelService.parseJsonText("{\"name\":\"横琴马拉松\",\"intro\":\"环岛赛道", json);
        assertEquals("横琴马拉松", node.path("name").asText());
        assertEquals("环岛赛道", node.path("intro").asText());
    }

    @Test void truncatedAfterComma() {
        var node = AiModelService.parseJsonText("{\"name\":\"横琴\",\"scale\":20000,", json);
        assertEquals(20000, node.path("scale").asInt());
    }

    @Test void bareKeys() {
        var node = AiModelService.parseJsonText("{name:\"横琴\",scale:20000}", json);
        assertEquals("横琴", node.path("name").asText());
    }

    @Test void finalWrapperWithJsonText() {
        var node = AiModelService.parseJsonText("{\"final\":\"{\\\"name\\\":\\\"横琴\\\",\\\"scale\\\":20000}\"}", json);
        assertEquals("横琴", node.path("name").asText());
    }

    @Test void finalWrapperPlainTextKeptForAgentUnwrap() {
        var node = AiModelService.parseJsonText("{\"final\":\"本次未完成\"}", json);
        assertEquals("本次未完成", node.path("final").asText());
    }

    @Test void controlCharsInString() {
        var node = AiModelService.parseJsonText("{\"intro\":\"第一行\n第二行\"}", json);
        assertEquals("第一行\n第二行", node.path("intro").asText());
    }

    @Test void unparseableReturnsNull() {
        assertNull(AiModelService.parseJsonText("抱歉，我查不到相关信息。", json));
        assertNull(AiModelService.parseJsonText("", json));
        assertNull(AiModelService.parseJsonText(null, json));
    }
}
