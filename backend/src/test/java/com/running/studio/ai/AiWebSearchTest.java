package com.running.studio.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.ai.AiModelService.Message;
import com.running.studio.ai.AiModelService.Request;
import com.running.studio.ai.AiModelService.Response;
import com.running.studio.ai.AiModelSettingsService.Config;
import com.running.studio.race.RaceImageDownloader;
import com.running.studio.race.RaceSearchService;
import com.running.studio.race.RaceService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** AI 自带联网：web_search 工具构造/与 function calling 并存、400 降级记住、过程事件与引用解析、联网优先与后端兜底。 */
class AiWebSearchTest {
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach void clearOptionCache() { AiModelService.clearUnsupportedOptions(); }

    private Config responses(String model) {
        return new Config("RESPONSES", "https://relay-web.example.com", "sk-test", model, 900, 0, null);
    }

    private static final String WEB_SSE =
        "data: {\"type\":\"response.output_item.done\",\"item\":{\"type\":\"web_search_call\",\"id\":\"ws1\","
        + "\"action\":{\"type\":\"search\",\"queries\":[\"2027横琴马拉松 官网\",\"横琴马拉松 报名\"]}}}\n"
        + "data: {\"type\":\"response.output_item.done\",\"item\":{\"type\":\"web_search_call\",\"id\":\"ws2\","
        + "\"action\":{\"type\":\"open_page\",\"url\":\"https://www.hengqin-marathon.example.cn/\"}}}\n"
        + "data: {\"type\":\"response.output_text.delta\",\"delta\":\"{\\\"ok\\\":true}\"}\n"
        + "data: {\"type\":\"response.completed\",\"response\":{\"output\":[{\"type\":\"message\",\"content\":["
        + "{\"type\":\"output_text\",\"text\":\"{\\\"ok\\\":true}\",\"annotations\":["
        + "{\"type\":\"url_citation\",\"url\":\"https://www.hengqin-marathon.example.cn/\",\"title\":\"横琴马拉松官网\"}]}]}]}}\n"
        + "data: [DONE]\n";

    @Test void webSearchToolSentAndEventsParsed() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(() -> responses("gpt-web"), json,
            request -> { sent.add(request); return new Response(200, WEB_SSE); });
        List<AiModelService.WebEvent> events = new ArrayList<>();
        var result = service.chatJsonWeb(List.of(Message.user("查横琴马拉松")), null, events::add);
        assertTrue(result.webSearchUsed());
        assertTrue(result.node().path("ok").asBoolean());
        var tools = json.readTree(sent.get(0).body()).path("tools");
        assertEquals(1, tools.size());
        assertEquals("web_search", tools.path(0).path("type").asText());
        assertEquals(List.of("search|2027横琴马拉松 官网", "search|横琴马拉松 报名",
                "open_page|https://www.hengqin-marathon.example.cn/"),
            events.stream().map(e -> e.kind() + "|" + e.text()).toList(),
            "过程事件：搜索关键词与打开页面");
        assertEquals(1, result.citations().size());
        assertEquals("横琴马拉松官网", result.citations().get(0).title());
    }

    @Test void webSearchCoexistsWithFunctionTools() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(() -> responses("gpt-web-fn"), json,
            request -> { sent.add(request); return new Response(200, WEB_SSE); });
        var tools = json.createArrayNode();
        tools.addObject().put("type", "function").put("name", "list_races");
        var reply = service.chatAgent(List.of(Message.user("hi")), tools, null, e -> {});
        assertTrue(reply.webSearchUsed());
        var sentTools = json.readTree(sent.get(0).body()).path("tools");
        assertEquals(2, sentTools.size(), "function tools 与 web_search 并存");
        assertEquals("function", sentTools.path(0).path("type").asText());
        assertEquals("web_search", sentTools.path(1).path("type").asText());
    }

    @Test void webSearch400DowngradesAndRemembers() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(() -> responses("gpt-no-web"), json,
            request -> {
                sent.add(request);
                if (request.body().contains("web_search"))
                    return new Response(400,
                        "{\"error\":{\"message\":\"Unsupported tool type: web_search\"}}");
                return new Response(200,
                    "data: {\"type\":\"response.output_text.delta\",\"delta\":\"{\\\"ok\\\":true}\"}\ndata: [DONE]\n");
            });
        var first = service.chatJsonWeb(List.of(Message.user("hi")), null, null);
        assertFalse(first.webSearchUsed(), "中转拒绝 web_search 后降级，调用方走后端检索兜底");
        assertEquals(2, sent.size());
        assertFalse(json.readTree(sent.get(1).body()).has("tools"), "降级重试不带 web_search");
        var second = service.chatJsonWeb(List.of(Message.user("again")), null, null);
        assertFalse(second.webSearchUsed());
        assertEquals(3, sent.size(), "记住不支持后直接不带，不再先吃 400");
        assertFalse(sent.get(2).body().contains("web_search"));
    }

    @Test void genericTools400DropsWebSearchBeforeFunctionCalling() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(() -> responses("gpt-tools-vague"), json,
            request -> {
                sent.add(request);
                if (request.body().contains("web_search"))
                    return new Response(400, "{\"error\":{\"message\":\"tools are not supported\"}}");
                return new Response(200,
                    "data: {\"type\":\"response.output_text.delta\",\"delta\":\"ok\"}\ndata: [DONE]\n");
            });
        var tools = json.createArrayNode();
        tools.addObject().put("type", "function").put("name", "list_races");
        var reply = service.chatAgent(List.of(Message.user("hi")), tools, null, null);
        assertFalse(reply.toolsUnsupported(), "先去掉 web_search 保住 function calling");
        assertFalse(reply.webSearchUsed());
        assertEquals("ok", reply.text());
        assertTrue(sent.get(1).body().contains("list_races"), "重试仍带 function tools");
        assertFalse(sent.get(1).body().contains("web_search"));
    }

    @Test void nonResponsesFormatNeverSendsWebSearch() throws Exception {
        List<Request> sent = new ArrayList<>();
        AiModelService service = new AiModelService(
            () -> new Config("OPENAI", "https://relay-web.example.com", "sk-test", "gpt-x", 30, 0, null),
            json,
            request -> { sent.add(request); return new Response(200,
                "{\"choices\":[{\"message\":{\"content\":\"{\\\"ok\\\":true}\"}}]}"); });
        var result = service.chatJsonWeb(List.of(Message.user("hi")), null, null);
        assertFalse(result.webSearchUsed(), "非 Responses 形式不带 web_search，走后端兜底");
        assertFalse(sent.get(0).body().contains("web_search"));
    }

    @Test void parseWebEventsNonStreaming() {
        String body = "{\"output\":["
            + "{\"type\":\"web_search_call\",\"action\":{\"type\":\"search\",\"query\":\"上海马拉松 官网\"}},"
            + "{\"type\":\"web_search_call\",\"action\":{\"type\":\"open_page\",\"url\":\"https://www.shang-ma.com\"}},"
            + "{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"hi\",\"annotations\":["
            + "{\"type\":\"url_citation\",\"url\":\"https://www.shang-ma.com\",\"title\":\"上海马拉松\"}]}]}]}";
        var events = AiModelService.parseWebEvents(body, json);
        assertEquals(2, events.size());
        assertEquals("search", events.get(0).kind());
        assertEquals("open_page", events.get(1).kind());
        assertEquals(1, AiModelService.parseCitations(body, json).size());
    }

    @Test void validateKeepsIntroAndImagesDropsBadLinks() {
        var validated = AiRaceService.validate(Map.of(
            "name", "2027横琴马拉松",
            "intro", "横琴马拉松是粤港澳大湾区特色赛事，赛道沿海风光秀丽。",
            "imageUrl", "https://www.example.cn/poster.jpg",
            "routeMapUrl", "https://www.example.cn/route.png"), null, null, null, null, false);
        assertEquals("横琴马拉松是粤港澳大湾区特色赛事，赛道沿海风光秀丽。", validated.fields().get("intro"));
        assertEquals("https://www.example.cn/poster.jpg", validated.fields().get("imageUrl"));
        assertEquals("https://www.example.cn/route.png", validated.fields().get("routeMapUrl"));

        var bad = AiRaceService.validate(Map.of(
            "name", "2027横琴马拉松", "imageUrl", "javascript:alert(1)",
            "routeMapUrl", "不是链接"), null, null, null, null, false);
        assertFalse(bad.fields().containsKey("imageUrl"), "非法图片链接丢弃不编造");
        assertFalse(bad.fields().containsKey("routeMapUrl"));
    }

    @Test void validateFormatsCutoffFeeIntroAndDropsCourseIntro() {
        var validated = AiRaceService.validate(Map.of(
            "name", "2026横琴马拉松",
            "cutoffTime", "全程马拉松关门时间为分枪发令后6小时，半程马拉松关门时间为分枪发令后3小时，终点关门13:30/11:00",
            "entryFee", "全程马拉松200元/人，半程马拉松150元/人",
            "intro", "横琴马拉松创办于2018年，以环岛赛道和琴澳融合特色展现横琴的城市发展与生态风貌。本届设置全程、半程两个项目，计划规模两万人，起终点均位于横琴金融岛中央公园。赛道平坦开阔，串联横琴口岸、澳门大学横琴校区、天沐琴台、湿地公园和花海长廊。",
            "courseIntro", "本届沿用经典环岛赛道。"), null, null, null, null, false);
        assertEquals("全马：6小时\n半马：3小时", validated.fields().get("cutoffTime"));
        assertEquals("全马：200元/人\n半马：150元/人", validated.fields().get("entryFee"));
        assertTrue(validated.fields().get("intro").length() <= 120);
        assertFalse(validated.fields().containsKey("courseIntro"), "赛道介绍已下线，AI 不再生成");
    }

    @Test void fieldMappingCoversFormatAndLength() {
        String mapping = AiRaceService.FIELD_MAPPING;
        assertTrue(mapping.contains("全马：6小时") && mapping.contains("半马：3小时"));
        assertTrue(mapping.contains("全马：200元/人") && mapping.contains("半马：150元/人"));
        assertTrue(mapping.contains("80-120字"));
        assertTrue(mapping.contains("不要输出 courseIntro"));
        assertTrue(mapping.contains("yyyy-MM-dd") && mapping.contains("HH:mm"));
        assertTrue(mapping.contains("≤200字") && mapping.contains("≤50字"));
    }

    @Test void prepareImagesStoresDataUriOrKeepsUrlOnFailure() {
        RaceImageDownloader okDownloader = new RaceImageDownloader() {
            @Override public Result download(String url, String referer) {
                return new Result(true, "data:image/jpeg;base64,/9j/2Q==", "image/jpeg", 2048, null);
            }
        };
        AiRaceService service = new AiRaceService(null, json, null, null, null, null, okDownloader);
        List<String> notes = new ArrayList<>();
        var prep = service.prepareImages(
            Map.of("imageUrl", "https://www.example.cn/poster.jpg",
                   "routeMapUrl", "https://www.example.cn/route.png"),
            Set.of("imageUrl", "routeMapUrl"), notes);
        assertTrue(prep.imageValue().startsWith("data:image/jpeg;base64,"));
        assertTrue(prep.routeOfficialValue().startsWith("data:image/jpeg;base64,"));
        assertEquals(2, notes.size());

        RaceImageDownloader failDownloader = new RaceImageDownloader() {
            @Override public Result download(String url, String referer) {
                return new Result(false, null, null, 0, "图片下载失败（HTTP 404），已保留原链接");
            }
        };
        AiRaceService failing = new AiRaceService(null, json, null, null, null, null, failDownloader);
        List<String> failNotes = new ArrayList<>();
        var failPrep = failing.prepareImages(
            Map.of("imageUrl", "https://www.example.cn/poster.jpg"),
            Set.of("imageUrl"), failNotes);
        assertEquals("https://www.example.cn/poster.jpg", failPrep.imageValue(),
            "下载失败保留原 URL 不阻断入库");
        assertTrue(failNotes.get(0).contains("保留原链接"));
    }

    @Test void searchPrefersAiWebAndExtractsIntroAndImages() {
        String reply = "{\"races\":[{\"fields\":{\"name\":\"2027横琴马拉松\",\"raceDate\":\"2027-12-26\","
            + "\"province\":\"广东\",\"city\":\"珠海\",\"events\":\"全程马拉松、半程马拉松\","
            + "\"intro\":\"横琴马拉松沿海赛道风光秀丽，是大湾区特色赛事。\","
            + "\"imageUrl\":\"https://www.example.cn/poster.jpg\","
            + "\"routeMapUrl\":\"https://www.example.cn/route.png\","
            + "\"officialWebsite\":\"https://www.example.cn\"},"
            + "\"fieldSources\":{\"name\":{\"sourceUrl\":\"https://www.example.cn\",\"confidence\":\"官方确认\"}},"
            + "\"conflicts\":[],\"announced\":true}]}";
        String sse = "data: {\"type\":\"response.output_item.done\",\"item\":{\"type\":\"web_search_call\","
            + "\"action\":{\"type\":\"search\",\"queries\":[\"2027横琴马拉松 官网\"]}}}\n"
            + "data: {\"type\":\"response.output_text.delta\",\"delta\":"
            + json.valueToTree(reply).toString() + "}\ndata: [DONE]\n";
        AiModelService model = new AiModelService(() -> responses("gpt-web-search"), json,
            request -> new Response(200, sse));
        RaceService races = new RaceService(null) {
            @Override public List<RaceService.Race> adminList(String keyword) { return List.of(); }
        };
        // raceSearch 传 null：AI 联网成功时不应触碰后端检索。
        AiRaceService service = new AiRaceService(null, json, model, races, null);
        List<AiModelService.WebEvent> events = new ArrayList<>();
        var outcome = service.search("2027年横琴马拉松", null, events::add);
        assertEquals(1, outcome.total());
        var fields = outcome.races().get(0).fields();
        assertEquals("横琴马拉松沿海赛道风光秀丽，是大湾区特色赛事。", fields.get("intro"));
        assertEquals("https://www.example.cn/poster.jpg", fields.get("imageUrl"));
        assertEquals("https://www.example.cn/route.png", fields.get("routeMapUrl"));
        assertEquals(1, events.size());
        assertTrue(outcome.message().contains("AI 联网"));
    }

    @Test void adminSearchCheckFallsBackToBackendWithoutAiConfig() {
        AiModelService unconfigured = new AiModelService(() -> null, json,
            request -> { throw new AssertionError("未配置不应发请求"); });
        RaceSearchService backend = new RaceSearchService() {
            @Override public SearchResult search(SearchInput in) {
                return new SearchResult(Map.of("name", in.name()), List.of(), List.of(),
                    "后端检索结果", "2026-12-30", List.of(), "");
            }
        };
        AiRaceService service = new AiRaceService(null, json, unconfigured, null, backend);
        var result = service.adminSearchCheck(
            new RaceSearchService.SearchInput("2027横琴马拉松", "珠海", "广东", 2027), null);
        assertEquals("后端检索结果", result.message(), "无 AI 配置保持后端检索逻辑");
    }

    @Test void adminSearchCheckPrefersAiWeb() {
        String reply = "{\"fields\":{\"name\":\"2027横琴马拉松\",\"raceDate\":\"2027-12-26\","
            + "\"intro\":\"横琴马拉松简介。\",\"imageUrl\":\"https://www.example.cn/poster.jpg\"},"
            + "\"fieldSources\":{},\"conflicts\":[]}";
        String sse = "data: {\"type\":\"response.output_text.delta\",\"delta\":"
            + json.valueToTree(reply).toString() + "}\ndata: [DONE]\n";
        AiModelService model = new AiModelService(() -> responses("gpt-web-check"), json,
            request -> new Response(200, sse));
        RaceSearchService backend = new RaceSearchService() {
            @Override public SearchResult search(SearchInput in) {
                throw new AssertionError("AI 联网成功不应走后端检索");
            }
        };
        AiRaceService service = new AiRaceService(null, json, model, null, backend);
        var result = service.adminSearchCheck(
            new RaceSearchService.SearchInput("2027横琴马拉松", "珠海", "广东", 2027), null);
        assertEquals("横琴马拉松简介。", result.fields().get("intro"));
        assertEquals("https://www.example.cn/poster.jpg", result.fields().get("imageUrl"));
        assertEquals("AI联网", result.engines().get(0).engine());
    }

    @Test void taskProgressIsSingleCurrentLine() {
        assertEquals("中转返回 HTTP 429，第 1/3 次重试中",
            AiController.progressText(new AiModelService.WebEvent("retry", "中转返回 HTTP 429，第 1/3 次重试中")));
        assertTrue(AiController.progressText(new AiModelService.WebEvent("search", "2027 清远马拉松"))
            .startsWith("正在联网检索："));
        assertEquals("正在打开官方页面核验…",
            AiController.progressText(new AiModelService.WebEvent("open_page", "https://example.com")));
    }

    @Test void legacyTimeoutMigratesTo900() {
        assertEquals(900, AiModelSettingsService.migrateTimeout(150));
        assertEquals(900, AiModelSettingsService.migrateTimeout(180));
        assertEquals(600, AiModelSettingsService.migrateTimeout(600));
    }
}
