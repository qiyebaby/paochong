package com.running.studio.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.ai.AiAgentService.AgentEvent;
import com.running.studio.ai.AiModelService.Message;
import com.running.studio.ai.AiModelService.Response;
import com.running.studio.ai.AiModelSettingsService.Config;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Agent 工具循环：function calling 查库、JSON 协议降级、事件流。 */
class AiAgentServiceTest {
    private final ObjectMapper json = new ObjectMapper();

    private AiRaceService stubRace() {
        return new AiRaceService(null, json, null, null, null) {
            @Override public Map<String, Object> overview() {
                return Map.of("total", 136, "withMissingFields", 40);
            }
            @Override public List<Map<String, Object>> listRaces(String keyword, Integer year,
                                                                String province, int limit) {
                return List.of(Map.of("raceId", 7L, "name", "2026横琴马拉松",
                    "raceDate", "2026-12-27", "missing", List.of("报名开始")));
            }
        };
    }

    private Config responses() {
        return new Config("RESPONSES", "https://relay.example.com/v1", "sk-test", "gpt-6.1-sol", 30, 0, 0.2);
    }

    @Test void functionCallingLoopQueriesDatabase() {
        AtomicInteger calls = new AtomicInteger();
        AiModelService model = new AiModelService(this::responses, json, request -> {
            if (calls.incrementAndGet() == 1) {
                assertTrue(request.body().contains("\"tools\""), "Responses 请求应带工具定义");
                return new Response(200, "event: response.output_item.done\n"
                    + "data: {\"type\":\"response.output_item.done\",\"item\":{\"type\":\"function_call\","
                    + "\"call_id\":\"c1\",\"name\":\"list_races\",\"arguments\":\"{\\\"keyword\\\":\\\"横琴\\\"}\"}}\n\n");
            }
            assertTrue(request.body().contains("2026横琴马拉松"), "工具结果应喂回模型");
            return new Response(200,
                "data: {\"type\":\"response.output_text.delta\",\"delta\":\"库中有2026横琴马拉松，缺报名开始。\"}\n\n");
        });
        List<AgentEvent> events = new ArrayList<>();
        new AiAgentService(model, stubRace(), json).run(
            List.of(Message.user("查一下横琴马拉松")), 1L, null, events::add);
        assertTrue(events.stream().anyMatch(e -> e.type().equals("tool") && "list_races".equals(e.tool())));
        assertTrue(events.stream().anyMatch(e -> e.type().equals("tool_result")
            && e.summary().contains("查到 1 场")));
        String text = events.stream().filter(e -> e.type().equals("text"))
            .map(AgentEvent::text).reduce("", String::concat);
        assertTrue(text.contains("2026横琴马拉松"));
        assertEquals("done", events.get(events.size() - 1).type());
    }

    @Test void jsonProtocolFallbackWhenToolsUnsupported() {
        AtomicInteger calls = new AtomicInteger();
        AiModelService model = new AiModelService(this::responses, json, request -> {
            int n = calls.incrementAndGet();
            // 中转拒绝全部 tools（含 web_search 与 function）：去掉 web_search 重试仍 400，才降级 JSON 协议。
            if (request.body().contains("\"type\":\"function\""))
                return new Response(400, "{\"error\":{\"message\":\"tools not supported\"}}");
            if (n <= 3) return new Response(200,
                "data: {\"type\":\"response.output_text.delta\",\"delta\":\"{\\\"tool\\\":\\\"list_races\\\",\\\"args\\\":{\\\"keyword\\\":\\\"横琴\\\"}}\"}\n\n");
            return new Response(200,
                "data: {\"type\":\"response.output_text.delta\",\"delta\":\"{\\\"final\\\":\\\"查到了横琴马拉松。\\\"}\"}\n\n");
        });
        List<AgentEvent> events = new ArrayList<>();
        new AiAgentService(model, stubRace(), json).run(
            List.of(Message.user("补全横琴")), 1L, null, events::add);
        assertTrue(events.stream().anyMatch(e -> e.type().equals("step")
            && e.text().contains("JSON 工具协议")));
        assertTrue(events.stream().anyMatch(e -> e.type().equals("tool")));
        String text = events.stream().filter(e -> e.type().equals("text"))
            .map(AgentEvent::text).reduce("", String::concat);
        assertTrue(text.contains("查到了横琴马拉松"));
    }

    @Test void parseToolCallsFromCompletedEvent() {
        String body = "data: {\"type\":\"response.completed\",\"response\":{\"output\":["
            + "{\"type\":\"function_call\",\"call_id\":\"x\",\"name\":\"race_detail\",\"arguments\":\"{}\"}]}}\n\n";
        var calls = AiModelService.parseToolCalls(body, json);
        assertEquals(1, calls.size());
        assertEquals("race_detail", calls.get(0).name());
    }
}
