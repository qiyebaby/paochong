package com.running.studio.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.running.studio.ai.AiModelService.AgentReply;
import com.running.studio.ai.AiModelService.Message;
import com.running.studio.ai.AiModelService.ToolCall;
import com.running.studio.common.ApiException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * AI 接管循环：模型自主决定调用工具（查库/分析/联网检索/生成补全方案），
 * 后端执行后把结果喂回继续推理，直到给出最终回复或达到轮次上限。
 * Responses 形式走 function calling，中转不支持时降级 JSON 工具协议。
 * 铁律：未实际调用工具不得声称已查询/已提交；写入只生成确认卡，确认才落库。
 */
@Service
public class AiAgentService {
    private static final Logger log = LoggerFactory.getLogger(AiAgentService.class);
    static final int MAX_ROUNDS = 8;

    /** 流式事件：step/tool/tool_result/text/proposal（每场一张独立确认卡）/search/batch（批量更新清单卡）/error/done。 */
    public record AgentEvent(String type, String text, String tool, String summary,
                             String detail, Object proposal, Object search, Object batch,
                             String conversationId) {
        static AgentEvent of(String type, String text) {
            return new AgentEvent(type, text, null, null, null, null, null, null, null);
        }
        static AgentEvent conversation(long id) {
            return new AgentEvent("conversation", null, null, null, null, null, null, null, String.valueOf(id));
        }
    }

    private final AiModelService model;
    private final AiRaceService aiRace;
    private final ObjectMapper json;
    private final AiConversationService conversations;

    public AiAgentService(AiModelService model, AiRaceService aiRace, ObjectMapper json) {
        this(model, aiRace, json, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AiAgentService(AiModelService model, AiRaceService aiRace, ObjectMapper json,
                          AiConversationService conversations) {
        this.model = model;
        this.aiRace = aiRace;
        this.json = json;
        this.conversations = conversations;
    }

    public void run(List<Message> messages, long actor, String modelOverride,
                    Consumer<AgentEvent> emit) {
        run(messages, actor, modelOverride, null, emit);
    }

    /**
     * 带对话记忆运行：会话与消息后端持久化，每轮上下文 = 后端完整历史（超长摘要+近期）
     * + 本轮新消息；工具调用/结果、确认卡、检索候选、错误原文全部落库，刷新/隔天恢复。
     * conversationId 为空新建会话（前端传来的历史一并导入，兼容旧本地会话迁移）。
     */
    public void run(List<Message> messages, long actor, String modelOverride,
                    Long conversationId, Consumer<AgentEvent> emit) {
        long convId = -1;
        Consumer<AgentEvent> out = emit;
        try {
            List<Message> contextInput = messages;
            if (conversations != null) {
                boolean created = conversationId == null;
                convId = created ? conversations.create(actor, firstUserText(messages)) : conversationId;
                if (!created) conversations.requireOwned(actor, convId);
                emit.accept(AgentEvent.conversation(convId));
                if (created) {
                    for (Message m : messages == null ? List.<Message>of() : messages)
                        if (m != null && m.content() != null && !m.content().isBlank()
                                && ("user".equals(m.role()) || "assistant".equals(m.role())))
                            conversations.append(convId, m.role(), "text", null, m.content(), null);
                } else {
                    String latest = lastUserText(messages);
                    if (latest == null || latest.isBlank()) throw new ApiException(400, "请先输入问题");
                    conversations.append(convId, "user", "text", null, latest, null);
                }
                contextInput = conversations.contextMessages(actor, convId);
                final long persistId = convId;
                out = event -> { persist(persistId, event); emit.accept(event); };
            }
            String finalText = runLoop(contextInput, actor, modelOverride, out);
            if (conversations != null && finalText != null && !finalText.isBlank())
                conversations.append(convId, "assistant", "text", null, finalText, null);
        } catch (ApiException error) {
            if (error.getStatus() == 499 || Thread.currentThread().isInterrupted()) {
                log.info("AI Agent 已取消（页面关闭或闲置断开），停止执行并释放中转连接");
                return;
            }
            out.accept(AgentEvent.of("error", error.getMessage()));
        } catch (Exception error) {
            log.error("AI Agent 执行异常", error);
            out.accept(AgentEvent.of("error", "AI 执行异常\n异常原文：" + AiModelService.exceptionChain(error)));
        } finally {
            emit.accept(AgentEvent.of("done", ""));
        }
    }

    /** 事件落库：工具/结果/确认卡/候选/错误进消息表，恢复时原样重现并参与后续上下文。 */
    private void persist(long convId, AgentEvent event) {
        try {
            switch (event.type()) {
                case "tool" -> conversations.append(convId, "assistant", "tool", event.tool(),
                    event.text(), event.detail());
                case "tool_result" -> conversations.append(convId, "tool", "tool_result", event.tool(),
                    event.summary(), event.detail());
                case "proposal" -> conversations.append(convId, "assistant", "proposal", event.tool(),
                    event.summary(), json.writeValueAsString(event.proposal()));
                case "search" -> conversations.append(convId, "assistant", "search", event.tool(),
                    event.summary(), json.writeValueAsString(event.search()));
                case "batch" -> conversations.append(convId, "assistant", "batch", event.tool(),
                    event.summary(), json.writeValueAsString(event.batch()));
                case "error" -> conversations.append(convId, "assistant", "error", null,
                    event.text(), null);
                default -> { /* step/text/done 不落库：过程行恢复时由工具消息重现，正文单独存 */ }
            }
        } catch (Exception error) {
            log.warn("AI 对话消息落库失败（不阻断对话）: {}", AiModelService.exceptionChain(error));
        }
    }

    private static String firstUserText(List<Message> messages) {
        if (messages != null) for (Message m : messages)
            if (m != null && "user".equals(m.role()) && m.content() != null && !m.content().isBlank())
                return m.content();
        return "新对话";
    }

    private static String lastUserText(List<Message> messages) {
        if (messages != null) for (int i = messages.size() - 1; i >= 0; i--) {
            Message m = messages.get(i);
            if (m != null && "user".equals(m.role())) return m.content();
        }
        return null;
    }

    private String runLoop(List<Message> messages, long actor, String modelOverride,
                         Consumer<AgentEvent> emit) throws Exception {
        if (messages == null || messages.isEmpty()) throw new ApiException(400, "请先输入问题");
        List<Message> context = AiModelService.truncate(messages, 12, 24000);
        Map<String, Object> overview = aiRace.overview();
        emit.accept(AgentEvent.of("step", "已连接赛事库：共 " + overview.get("total")
            + " 场，其中 " + overview.get("withMissingFields") + " 场有字段缺失"));

        List<Message> prompt = new ArrayList<>();
        prompt.add(Message.system(systemPrompt(overview)));
        prompt.addAll(context);

        boolean nativeTools = true;
        boolean usedTool = false;
        java.util.Set<String> failedCalls = new java.util.HashSet<>();
        // 一次处理同场只出一张确认卡：模型多轮重复调用 propose_complete 同场时跳过（截图双卡根源）
        java.util.Set<Long> proposedRaceIds = new java.util.HashSet<>();
        for (int round = 1; round <= MAX_ROUNDS; round++) {
            if (Thread.currentThread().isInterrupted())
                throw new ApiException(499, "AI 请求已取消");
            emit.accept(AgentEvent.of("step", round == 1 ? "AI 正在思考…" : "AI 根据工具结果继续处理（第 " + round + " 轮）…"));
            AgentReply reply = model.chatAgent(prompt, nativeTools ? toolDefinitions() : null, modelOverride,
                event -> emit.accept(webEvent(event)));
            if (reply.toolsUnsupported() && nativeTools) {
                nativeTools = false;
                emit.accept(AgentEvent.of("step", "中转不支持 function calling，切换 JSON 工具协议继续"));
                continue;
            }
            List<ToolCall> calls = new ArrayList<>(reply.toolCalls());
            String text = reply.text() == null ? "" : reply.text().trim();
            if (calls.isEmpty()) {
                // JSON 协议/包装容错：{"tool":...} 或 {"final":"..."}，原生工具模式下模型偶尔也这样回，一律解包不原样显示。
                JsonNode node = parseJson(text);
                if (node != null && node.hasNonNull("tool")) {
                    calls.add(new ToolCall(node.path("tool").asText(),
                        node.has("args") ? json.writeValueAsString(node.get("args")) : "{}"));
                    text = "";
                } else if (node != null && node.hasNonNull("final")) {
                    text = node.path("final").asText("");
                }
            }
            if (calls.isEmpty()) {
                if (text.isBlank()) text = "（模型未返回内容）";
                emitText(text, emit);
                return text;
            }
            for (ToolCall call : calls) {
                usedTool = true;
                String callKey = call.name() + "|" + String.valueOf(call.arguments()).replaceAll("\\s+", "");
                Object result;
                if (failedCalls.contains(callKey)) {
                    // 同一工具同参数已失败过：不重复调用浪费额度，提示换路径或停止说明。
                    emit.accept(AgentEvent.of("step", "工具 " + call.name() + " 同参数此前已失败，跳过重复调用"));
                    result = Map.of("error", "同一工具同参数此前已失败，未重复调用以免浪费额度。"
                        + "请换一种路径（如先 list_races/race_detail 核对，或缩小范围），"
                        + "仍不行就停止并向管理员说明失败原因，不要再次调用同一工具。");
                } else {
                    result = executeTool(call, actor, modelOverride, emit, proposedRaceIds);
                    if (isToolFailure(result)) failedCalls.add(callKey);
                }
                String resultText = json.writeValueAsString(result);
                if (resultText.length() > 12000) resultText = resultText.substring(0, 12000) + "…（已截断）";
                prompt.add(Message.assistant("调用工具 " + call.name() + "，参数 " + call.arguments()));
                prompt.add(Message.user("工具 " + call.name() + " 的真实执行结果（JSON）：\n" + resultText
                    + "\n请基于此结果继续：需要更多数据就再调用工具；已足够就直接给出最终回复"
                    + (nativeTools ? "（不要再输出工具调用 JSON）。" : "，最终回复用 {\"final\":\"...\"} 或纯文本。")));
            }
        }
        emit.accept(AgentEvent.of("step", "已达到工具调用轮次上限（" + MAX_ROUNDS + " 轮），停止继续调用"));
        String finalText = usedTool ? "已完成多轮工具查询，细节见上方过程。如需继续，请再发一条指令。"
            : "未能完成处理，请换个说法重试。";
        emitText(finalText, emit);
        return finalText;
    }

    /** 最终文本分段推送，前端逐段追加（终端式）。 */
    private void emitText(String text, Consumer<AgentEvent> emit) {
        int chunk = 24;
        for (int i = 0; i < text.length(); i += chunk)
            emit.accept(AgentEvent.of("text", text.substring(i, Math.min(text.length(), i + chunk))));
    }

    /** 工具结果是否失败：error 字段，或补全全失败（proposals 空且 failures 非空）。 */
    static boolean isToolFailure(Object result) {
        if (!(result instanceof Map<?, ?> map)) return false;
        if (map.containsKey("error")) return true;
        Object proposals = map.get("proposals"), failures = map.get("failures");
        return proposals instanceof java.util.Collection<?> p && p.isEmpty()
            && failures instanceof java.util.Collection<?> f && !f.isEmpty();
    }

    private Object executeTool(ToolCall call, long actor, String modelOverride,
                               Consumer<AgentEvent> emit, java.util.Set<Long> proposedRaceIds) {
        JsonNode args = parseJson(call.arguments());
        if (args == null) args = json.createObjectNode();
        String label = toolLabel(call.name());
        emit.accept(new AgentEvent("tool", "调用工具：" + label, call.name(), null,
            call.arguments(), null, null, null, null));
        Object result;
        String summary;
        try {
            switch (call.name()) {
                case "list_races" -> {
                    var rows = aiRace.listRaces(text(args, "keyword"), intOrNull(args, "year"),
                        text(args, "province"), args.path("limit").asInt(20));
                    result = rows;
                    summary = "查到 " + rows.size() + " 场赛事";
                }
                case "race_detail" -> {
                    long raceId = resolveRaceId(args);
                    result = aiRace.raceDetail(raceId);
                    summary = "已读取赛事 #" + raceId + " 详情";
                }
                case "stats", "missing", "duplicates", "anomalies", "visibility" -> {
                    Map<String, Object> data = aiRace.queryData(call.name(), args);
                    result = data;
                    summary = String.valueOf(data.getOrDefault("summary", "")).lines().findFirst().orElse("查询完成");
                }
                case "web_search" -> {
                    String promptText = text(args, "prompt");
                    if (promptText == null || promptText.isBlank())
                        throw new ApiException(400, "web_search 需要 prompt 参数");
                    AiRaceService.SearchOutcome outcome = aiRace.search(promptText, modelOverride,
                        event -> emit.accept(webEvent(event)));
                    result = Map.of("message", outcome.message(), "total", outcome.total(),
                        "newCount", outcome.newCount(), "existingCount", outcome.existingCount(),
                        "races", outcome.races());
                    summary = outcome.message();
                    emit.accept(new AgentEvent("search", null, call.name(), summary, null, null, outcome, null, null));
                }
                case "propose_complete" -> {
                    // 支持多场：raceIds 数组逐场生成独立确认卡（各自 token），单场失败不影响其他场。
                    List<Long> raceIds = new ArrayList<>();
                    JsonNode idsNode = args.get("raceIds");
                    if (idsNode != null && idsNode.isArray())
                        for (JsonNode idNode : idsNode) {
                            long id = idNode.asLong(0);
                            if (id > 0 && !raceIds.contains(id)) raceIds.add(id);
                        }
                    if (raceIds.isEmpty()) raceIds.add(resolveRaceId(args));
                    if (raceIds.size() > AiRaceService.MAX_BATCH_COMPLETE)
                        throw new ApiException(400, "一次最多补全 " + AiRaceService.MAX_BATCH_COMPLETE + " 场，请分批进行");
                    List<Map<String, Object>> done = new ArrayList<>();
                    List<String> failures = new ArrayList<>();
                    List<Long> freshIds = raceIds.stream().filter(id -> !proposedRaceIds.contains(id)).toList();
                    if (freshIds.isEmpty()) {
                        result = Map.of("proposals", done, "failures", failures,
                            "note", "本轮已为该赛事生成过确认卡，不要重复生成，直接基于已有确认卡回复管理员");
                        summary = "已生成过确认卡，跳过重复补全";
                        break;
                    }
                    for (Long raceId : freshIds) {
                        try {
                            AiRaceService.CompleteOutcome proposal = aiRace.complete(raceId, actor, modelOverride,
                                event -> emit.accept(webEvent(event)));
                            proposedRaceIds.add(raceId);
                            emit.accept(new AgentEvent("proposal", null, call.name(), proposal.message(),
                                null, proposal, null, null, null));
                            done.add(Map.of("raceId", raceId, "raceName", proposal.raceName(),
                                "message", proposal.message(), "rows", proposal.rows()));
                        } catch (Exception error) {
                            failures.add("赛事 #" + raceId + " 补全失败：" + AiModelService.abbreviate(String.valueOf(error.getMessage()), 400));
                        }
                    }
                    result = Map.of("proposals", done, "failures", failures,
                        "note", "每场补全方案已生成独立确认卡，管理员逐场勾选确认后才会写入，未确认前不要声称已更新");
                    summary = "已生成 " + done.size() + " 场补全方案"
                        + (failures.isEmpty() ? "" : "，失败 " + failures.size() + " 场");
                }
                case "batch_update" -> {
                    AiRaceService.BatchOutcome outcome = aiRace.batchSearch(text(args, "prompt"),
                        intOrNull(args, "year"), intOrNull(args, "month"), text(args, "province"),
                        modelOverride,
                        event -> emit.accept(webEvent(event)));
                    result = Map.of("message", outcome.message(), "total", outcome.total(),
                        "newCount", outcome.newCount(), "updateCount", outcome.updateCount(),
                        "upToDateCount", outcome.upToDateCount(), "conflictCount", outcome.conflictCount(),
                        "items", outcome.items().stream().map(i -> Map.of(
                            "name", i.name(), "status", i.status(),
                            "raceDate", String.valueOf(i.raceDate()),
                            "defaultSelected", i.defaultSelected())).toList(),
                        "note", "批量更新清单已展示，管理员勾选确认后才逐场执行，未确认前不要声称已入库/已更新");
                    summary = outcome.message();
                    emit.accept(new AgentEvent("batch", null, call.name(), summary, null, null, null, outcome, null));
                }
                default -> {
                    result = Map.of("error", "未知工具 " + call.name());
                    summary = "未知工具 " + call.name();
                }
            }
        } catch (ApiException error) {
            result = Map.of("error", error.getMessage());
            summary = "工具执行失败：" + AiModelService.abbreviate(error.getMessage(), 300);
            emit.accept(new AgentEvent("tool_result", null, call.name(), summary,
                error.getMessage(), null, null, null, null));
            return result;
        }
        String detail;
        try { detail = json.writerWithDefaultPrettyPrinter().writeValueAsString(result); }
        catch (Exception e) { detail = String.valueOf(result); }
        if (detail.length() > 6000) detail = detail.substring(0, 6000) + "…";
        emit.accept(new AgentEvent("tool_result", null, call.name(), summary, detail, null, null, null, null));
        return result;
    }

    private long resolveRaceId(JsonNode args) {
        long raceId = args.path("raceId").asLong(0);
        if (raceId > 0) return raceId;
        String keyword = text(args, "keyword");
        if (keyword == null || keyword.isBlank())
            throw new ApiException(400, "需要 raceId 或赛事名称关键词");
        var matches = aiRace.listRaces(keyword, intOrNull(args, "year"), null, 10);
        if (matches.isEmpty()) throw new ApiException(404, "赛事库中没找到「" + keyword + "」");
        if (matches.size() > 1) {
            // 多场匹配时优先年份最新的一场，并在结果里说明；同名多届是常态。
            matches.sort((a, b) -> String.valueOf(b.get("raceDate")).compareTo(String.valueOf(a.get("raceDate"))));
        }
        return ((Number) matches.get(0).get("raceId")).longValue();
    }

    /** AI 联网过程事件 → 前端过程行文案（搜索关键词 / 打开页面）。 */
    static String webEventText(AiModelService.WebEvent event) {
        return switch (event.kind()) {
            case "open_page" -> "AI 打开页面：" + event.text();
            case "retry", "retry_recovered" -> event.text();
            default -> "AI 搜索：" + event.text();
        };
    }

    /** 重试事件单独 type，前端过程行橙色/绿色标记，与普通步骤区分。 */
    static AgentEvent webEvent(AiModelService.WebEvent event) {
        String type = "retry".equals(event.kind()) || "retry_recovered".equals(event.kind())
            ? event.kind() : "step";
        return AgentEvent.of(type, webEventText(event));
    }

    static String toolLabel(String name) {
        return switch (name) {
            case "list_races" -> "查询赛事列表";
            case "race_detail" -> "读取赛事详情";
            case "stats" -> "赛事库统计";
            case "missing" -> "检查字段缺失";
            case "duplicates" -> "检查疑似重复";
            case "anomalies" -> "检查数据异常";
            case "visibility" -> "检查前台显示";
            case "web_search" -> "联网检索官方信息";
            case "propose_complete" -> "生成补全方案";
            case "batch_update" -> "批量检索更新清单";
            default -> name;
        };
    }

    private String systemPrompt(Map<String, Object> overview) {
        return "你是跑虫管理端的 AI 赛事助手，具备实际操作赛事库的工具能力。管理员已授权你查看全部赛事数据并处理赛事信息。"
            + "当前赛事库概览（真实数据）：" + overview + "。"
            + "铁律：涉及查询、检查、补全、检索时，必须实际调用工具拿到真实结果后再回复；"
            + "未调用工具前，禁止声称已查询、已提交、正在处理、稍后给出结果，也禁止道歉说刚才没查。"
            + "你已启用 AI 自带联网搜索：需要最新官方信息时可自主搜索并打开官网核实；"
            + "但补全/检索入库仍必须走 propose_complete/web_search/batch_update 工具生成确认卡，不许绕过确认直接声称已更新。"
            + "管理员说查某场赛事（如横琴马拉松），先 list_races 或 race_detail 查库展示现有数据；"
            + "说补全/完善某场，只调用一次 propose_complete 生成方案（系统会展示确认卡，管理员确认才写入，不要重复调用同一场），"
            + "你只需基于工具返回说明方案要点，不得声称已写入。"
            + "问候闲聊和通用问题直接自然回复，不必调用工具。"
            + "可用工具：list_races(keyword,year,province,limit) 查赛事列表；"
            + "race_detail(raceId或keyword,year) 读单场全部字段与缺失；"
            + "stats/missing/duplicates/anomalies(year,province,city) 库内分析；"
            + "visibility(raceId或keyword) 查前台不显示原因；"
            + "web_search(prompt) 联网检索官方信息找新赛事；"
            + "propose_complete(raceId或keyword,year，或raceIds数组多场) 生成补全方案，多场时逐场独立确认卡；"
            + "batch_update(prompt或year,month,province) 按月/省份批量检索生成更新清单卡（新赛事入库、已有只补空缺、已最新跳过、冲突不自动合并，管理员勾选确认才执行）。"
            + "管理员要求批量补全多场时，先 list_races 拿到 raceId 列表再一次调用 propose_complete 传 raceIds；"
            + "要求按月/省份批量更新时调用 batch_update。"
            + "若当前接口不支持 function calling，则只输出 JSON 工具协议：{\"tool\":\"工具名\",\"args\":{...}}，"
            + "涉及赛事字段时按字段映射理解与展示：" + AiRaceService.FIELD_MAPPING
            + "最终回复输出 {\"final\":\"回复文本\"}。查不到的数据留空不编造。回复用中文，简洁具体，引用真实数字。";
    }

    /** Responses function calling 工具定义。 */
    ArrayNode toolDefinitions() {
        ArrayNode tools = json.createArrayNode();
        addTool(tools, "list_races", "按关键词/年份/省份查询赛事库列表",
            Map.of("keyword", "string", "year", "integer", "province", "string", "limit", "integer"));
        addTool(tools, "race_detail", "读取单场赛事全部字段与缺失清单",
            Map.of("raceId", "integer", "keyword", "string", "year", "integer"));
        addTool(tools, "stats", "赛事库统计", Map.of("year", "integer", "province", "string", "city", "string"));
        addTool(tools, "missing", "检查关键字段缺失的赛事", Map.of("year", "integer", "province", "string"));
        addTool(tools, "duplicates", "检查疑似重复赛事", Map.of("year", "integer"));
        addTool(tools, "anomalies", "检查规模/日期等数据异常", Map.of("year", "integer", "province", "string"));
        addTool(tools, "visibility", "查某场为何前台不显示", Map.of("raceId", "integer", "keyword", "string"));
        addTool(tools, "web_search", "联网检索官方赛事信息（找新赛事）", Map.of("prompt", "string"));
        addTool(tools, "propose_complete", "为一场或多场赛事生成补全方案（每场独立确认卡，确认才写入）",
            Map.of("raceId", "integer", "raceIds", "array", "keyword", "string", "year", "integer"));
        addTool(tools, "batch_update", "按月/省份批量检索赛事并生成更新清单（新赛事/可更新/已最新/冲突，勾选确认才执行）",
            Map.of("prompt", "string", "year", "integer", "month", "integer", "province", "string"));
        return tools;
    }

    private void addTool(ArrayNode tools, String name, String description, Map<String, String> props) {
        ObjectNode tool = tools.addObject();
        tool.put("type", "function");
        tool.put("name", name);
        tool.put("description", description);
        ObjectNode params = tool.putObject("parameters");
        params.put("type", "object");
        ObjectNode properties = params.putObject("properties");
        props.forEach((k, v) -> {
            ObjectNode prop = properties.putObject(k).put("type", v);
            if ("array".equals(v)) prop.putObject("items").put("type", "integer");
        });
        params.putArray("required");
    }

    private JsonNode parseJson(String text) {
        // 先按原文解析（保留 {"final":...} 包装供上层解包显示文本），脏 JSON 再走容错修复。
        if (text == null || text.isBlank()) return null;
        String extracted = AiModelService.extractJson(text);
        if (extracted != null) {
            try { return json.readTree(extracted); } catch (Exception ignored) { }
        }
        return AiModelService.parseJsonText(text, json);
    }

    private static String text(JsonNode args, String field) {
        JsonNode node = args == null ? null : args.get(field);
        return node == null || node.isNull() ? null : node.asText(null);
    }

    private static Integer intOrNull(JsonNode args, String field) {
        JsonNode node = args == null ? null : args.get(field);
        return node == null || !node.isNumber() ? null : node.asInt();
    }

    private static String firstLine(String text) {
        return text == null ? "" : text.lines().findFirst().orElse("");
    }
}
