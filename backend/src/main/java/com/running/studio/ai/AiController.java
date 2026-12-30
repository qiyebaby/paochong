package com.running.studio.ai;

import com.running.studio.admin.AdminService;
import com.running.studio.ai.AiModelService.Message;
import com.running.studio.common.ApiException;
import com.running.studio.common.ApiResponse;
import com.running.studio.security.StudioPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * AI 赛事助手管理端接口：模型配置（settings:read/write）与赛事 AI 操作（race:admin）。
 * 写入类接口只生成方案/预览，确认后才落库；模型 Key 永不回显。
 */
@RestController
public class AiController {
    private final AiModelSettingsService settings;
    private final AiRaceService aiRace;
    private final AiModelService modelService;
    private final AiAgentService agent;
    private final AiConversationService conversations;

    public AiController(AiModelSettingsService settings, AiRaceService aiRace, AiModelService modelService,
                        AiAgentService agent, AiConversationService conversations) {
        this.settings = settings;
        this.aiRace = aiRace;
        this.modelService = modelService;
        this.agent = agent;
        this.conversations = conversations;
    }

    public record SettingsUpdate(@Size(max = 20) String format, @Size(max = 300) String baseUrl,
                                 @Size(max = 500) String apiKey, Boolean clearKey,
                                 @Size(max = 100) String model, Integer timeoutSeconds,
                                 Integer maxRetries, Double temperature, @Size(max = 300) String userAgent, long revision) {}
    public record SearchInput(@Size(max = 500) String prompt, @Size(max = 100) String model) {}
    public record CompleteInput(Long raceId, @Size(max = 100) String model) {}
    public record ApplyInput(@Size(max = 64) String token, @Size(max = 64) String proposalToken,
                             List<String> fields) {
        String effectiveToken() { return token != null && !token.isBlank() ? token : proposalToken; }
    }
    public record CreateInput(Map<String, String> fields) {}
    public record CompleteBatchInput(List<Long> raceIds, @Size(max = 100) String model) {}
    public record BatchSearchInput(@Size(max = 500) String prompt, Integer year, Integer month,
                                   @Size(max = 20) String province, @Size(max = 100) String model) {}
    public record BatchExecuteInput(List<AiRaceService.BatchExecuteItem> items) {}
    public record ChatInput(List<Message> messages, @Size(max = 100) String model, String conversationId) {}

    private StudioPrincipal admin(Authentication auth, String permission) {
        if (auth == null || !(auth.getPrincipal() instanceof StudioPrincipal actor))
            throw new ApiException(401, "请先登录");
        AdminService.require(actor, permission);
        return actor;
    }

    /** 任一权限即可（模型列表：系统配置页与 AI 助手聊天窗口共用）。 */
    private StudioPrincipal adminAny(Authentication auth, String... permissions) {
        if (auth == null || !(auth.getPrincipal() instanceof StudioPrincipal actor))
            throw new ApiException(401, "请先登录");
        for (String permission : permissions) {
            try { AdminService.require(actor, permission); return actor; }
            catch (ApiException ignored) { /* 继续试下一个权限 */ }
        }
        throw new ApiException(403, "没有此管理操作的权限");
    }

    @GetMapping("/api/admin/settings/ai-model")
    public ApiResponse<AiModelSettingsService.View> settings(Authentication auth) {
        admin(auth, "settings:read");
        return ApiResponse.success(settings.view());
    }

    @PutMapping("/api/admin/settings/ai-model")
    public ApiResponse<AiModelSettingsService.View> updateSettings(
            Authentication auth, @Valid @RequestBody SettingsUpdate input) {
        StudioPrincipal actor = admin(auth, "settings:write");
        if (input == null) throw new ApiException(400, "缺少配置内容");
        return ApiResponse.success(settings.update(actor.getId(), input.format(), input.baseUrl(),
            input.apiKey(), Boolean.TRUE.equals(input.clearKey()), input.model(),
            input.timeoutSeconds(), input.maxRetries(), input.temperature(), input.userAgent(), input.revision()));
    }

    /** 测试 AI 模型连接：真实发最小请求，返回状态/耗时/实际地址/失败原因（不含 Key）。配置保存后立即生效。 */
    @PostMapping("/api/admin/settings/ai-model/test")
    public ApiResponse<AiModelService.TestResult> testModel(Authentication auth) {
        admin(auth, "settings:write");
        return ApiResponse.success(modelService.testConnection());
    }

    /** 拉取中转站模型列表（用已保存地址/Key 调 /v1/models），供配置页与聊天窗口切换选择。 */
    @GetMapping({"/api/admin/settings/ai-model/models", "/api/admin/ai-race/models"})
    public ApiResponse<AiModelService.ModelList> models(Authentication auth) {
        adminAny(auth, "settings:read", "race:admin");
        return ApiResponse.success(modelService.listModels());
    }

    /** 自然语言找赛事：联网检索+模型提取，返回候选（含来源/可信度/是否已入库），不直接入库。 */
    @PostMapping("/api/admin/ai-race/search")
    public ApiResponse<AiRaceService.SearchOutcome> search(
            Authentication auth, @Valid @RequestBody SearchInput input) {
        admin(auth, "race:admin");
        return ApiResponse.success(aiRace.search(input == null ? null : input.prompt(), input == null ? null : input.model()));
    }

    /** 单场补全：生成对比方案（token），管理员勾选字段后调 apply。 */
    @PostMapping("/api/admin/ai-race/complete")
    public ApiResponse<AiRaceService.CompleteOutcome> complete(
            Authentication auth, @RequestBody CompleteInput input) {
        StudioPrincipal actor = admin(auth, "race:admin");
        if (input == null || input.raceId() == null) throw new ApiException(400, "请选择要补全的赛事");
        return ApiResponse.success(aiRace.complete(input.raceId(), actor.getId(), input.model()));
    }

    /** 应用补全方案中勾选的字段（重复提交返回 alreadyApplied，不重复写入）。 */
    @PostMapping("/api/admin/ai-race/apply")
    public ApiResponse<AiRaceService.ApplyOutcome> apply(
            Authentication auth, @Valid @RequestBody ApplyInput input) {
        StudioPrincipal actor = admin(auth, "race:admin");
        if (input == null) throw new ApiException(400, "缺少方案标识");
        return ApiResponse.success(aiRace.apply(input.effectiveToken(), input.fields(), actor.getId()));
    }

    /** 多场批量补全：逐场生成独立确认方案（各自 token），单场失败不影响其他场。 */
    @PostMapping("/api/admin/ai-race/complete-batch")
    public ApiResponse<AiRaceService.CompleteBatchOutcome> completeBatch(
            Authentication auth, @RequestBody CompleteBatchInput input) {
        StudioPrincipal actor = admin(auth, "race:admin");
        return ApiResponse.success(aiRace.completeBatch(
            input == null ? null : input.raceIds(), actor.getId(), input == null ? null : input.model()));
    }

    /** 按月/省份批量检索清单：分类新赛事/可更新/已最新/冲突，不直接写入。 */
    @PostMapping("/api/admin/ai-race/batch-search")
    public ApiResponse<AiRaceService.BatchOutcome> batchSearch(
            Authentication auth, @RequestBody BatchSearchInput input) {
        admin(auth, "race:admin");
        return ApiResponse.success(aiRace.batchSearch(input == null ? null : input.prompt(),
            input == null ? null : input.year(), input == null ? null : input.month(),
            input == null ? null : input.province(), input == null ? null : input.model()));
    }

    /** 赛事数据检索流式进度：只推当前进行中状态一行，结果/错误为终事件，可取消。 */
    @PostMapping(value = "/api/admin/ai-race/search/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter searchStream(Authentication auth, @Valid @RequestBody SearchInput input) {
        admin(auth, "race:admin");
        return taskStream("正在联网检索赛事信息…",
            onEvent -> aiRace.search(input == null ? null : input.prompt(),
                input == null ? null : input.model(), onEvent));
    }

    @PostMapping(value = "/api/admin/ai-race/complete-batch/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter completeBatchStream(Authentication auth, @RequestBody CompleteBatchInput input) {
        StudioPrincipal actor = admin(auth, "race:admin");
        return taskStream("正在联网核验并逐场生成补全方案…",
            onEvent -> aiRace.completeBatch(input == null ? null : input.raceIds(), actor.getId(),
                input == null ? null : input.model(), onEvent));
    }

    @PostMapping(value = "/api/admin/ai-race/batch-search/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter batchSearchStream(Authentication auth, @RequestBody BatchSearchInput input) {
        admin(auth, "race:admin");
        return taskStream("正在批量检索并与库中比对分类…",
            onEvent -> aiRace.batchSearch(input == null ? null : input.prompt(),
                input == null ? null : input.year(), input == null ? null : input.month(),
                input == null ? null : input.province(), input == null ? null : input.model(), onEvent));
    }

    public record TaskEvent(String type, String text, Object result) {}

    /** 非对话任务 SSE：progress 只报当前状态（不堆历史），result/error 收尾；断开即取消任务。 */
    private SseEmitter taskStream(String initial,
            Function<Consumer<AiModelService.WebEvent>, Object> work) {
        SseEmitter emitter = new SseEmitter(960_000L);
        var executor = Executors.newCachedThreadPool();
        java.util.concurrent.Future<?> task = executor.submit(() -> {
            try {
                sendTask(emitter, new TaskEvent("progress", initial, null));
                Object result = work.apply(event -> sendTask(emitter,
                    new TaskEvent("progress", progressText(event), null)));
                sendTask(emitter, new TaskEvent("progress", "正在整理结果…", null));
                sendTask(emitter, new TaskEvent("result", null, result));
                emitter.complete();
            } catch (Exception error) {
                if (!Thread.currentThread().isInterrupted())
                    sendTask(emitter, new TaskEvent("error",
                        error.getMessage() == null ? "请求失败" : error.getMessage(), null));
                emitter.complete();
            } finally { executor.shutdown(); }
        });
        var heartbeat = Executors.newSingleThreadScheduledExecutor();
        heartbeat.scheduleAtFixedRate(() -> {
            try { emitter.send(SseEmitter.event().name("heartbeat").data("")); }
            catch (Exception disconnected) { task.cancel(true); heartbeat.shutdown(); }
        }, 15, 15, java.util.concurrent.TimeUnit.SECONDS);
        Runnable cancel = () -> { task.cancel(true); heartbeat.shutdown(); };
        emitter.onCompletion(cancel); emitter.onTimeout(cancel);
        emitter.onError(error -> cancel.run());
        return emitter;
    }

    private static void sendTask(SseEmitter emitter, TaskEvent event) {
        try { emitter.send(SseEmitter.event().name(event.type()).data(event)); }
        catch (Exception ignored) { /* 前端断开由 onCompletion/心跳取消 */ }
    }

    /** 过程事件压成当前状态一行：重试原样，搜索/打开页面简述，不堆全部过程。 */
    static String progressText(AiModelService.WebEvent event) {
        if (event == null || event.text() == null || event.text().isBlank())
            return "正在联网检索赛事信息…";
        return switch (event.kind() == null ? "" : event.kind()) {
            case "retry", "retry_recovered" -> event.text();
            case "search" -> "正在联网检索：" + event.text();
            case "open_page" -> "正在打开官方页面核验…";
            default -> event.text();
        };
    }

    /** 批量执行清单勾选项：新入库/只补空缺更新/冲突跳过，逐场结果+操作日志。 */
    @PostMapping("/api/admin/ai-race/batch-execute")
    public ApiResponse<AiRaceService.BatchExecuteOutcome> batchExecute(
            Authentication auth, @RequestBody BatchExecuteInput input) {
        StudioPrincipal actor = admin(auth, "race:admin");
        return ApiResponse.success(aiRace.executeBatch(input == null ? null : input.items(), actor.getId()));
    }

    /** 候选赛事确认入库（同名核心+同日期已存在则返回 duplicate，不重复创建）。 */
    @PostMapping("/api/admin/ai-race/create")
    public ApiResponse<AiRaceService.CreateOutcome> create(
            Authentication auth, @RequestBody CreateInput input) {
        StudioPrincipal actor = admin(auth, "race:admin");
        return ApiResponse.success(aiRace.create(input == null ? null : input.fields(), actor.getId()));
    }

    /** 对话：查询类直接执行，补全/检索转对应流程生成方案/候选，写入不直接落库。 */
    @PostMapping("/api/admin/ai-race/chat")
    public ApiResponse<AiRaceService.ChatOutcome> chat(
            Authentication auth, @RequestBody ChatInput input) {
        StudioPrincipal actor = admin(auth, "race:admin");
        return ApiResponse.success(aiRace.chat(input == null ? null : input.messages(), actor.getId(), input == null ? null : input.model()));
    }

    /**
     * AI 接管流式对话（SSE）：工具调用循环全过程实时推送
     * （step/tool/tool_result/text/proposal/search/error/done），长任务持续等待。
     */
    @PostMapping(value = "/api/admin/ai-race/agent/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter agentStream(Authentication auth, @RequestBody ChatInput input) {
        StudioPrincipal actor = admin(auth, "race:admin");
        SseEmitter emitter = new SseEmitter(960_000L);
        var executor = Executors.newCachedThreadPool();
        java.util.concurrent.Future<?> task = executor.submit(() -> {
            try {
                agent.run(input == null ? null : input.messages(), actor.getId(),
                    input == null ? null : input.model(), parseConversationId(input),
                    event -> {
                        try { emitter.send(SseEmitter.event().name(event.type()).data(event)); }
                        catch (Exception ignored) { /* 前端断开由 onCompletion 取消任务 */ }
                    });
                emitter.complete();
            } catch (Exception error) {
                emitter.completeWithError(error);
            } finally {
                executor.shutdown();
            }
        });
        // 心跳探活：长等待中转时前端关窗口，靠心跳发送失败及时发现断开并取消任务。
        var heartbeat = Executors.newSingleThreadScheduledExecutor();
        heartbeat.scheduleAtFixedRate(() -> {
            try { emitter.send(SseEmitter.event().name("heartbeat").data("")); }
            catch (Exception disconnected) { task.cancel(true); heartbeat.shutdown(); }
        }, 20, 20, java.util.concurrent.TimeUnit.SECONDS);
        // 关闭窗口/离开页面/闲置断开：前端断开 SSE 后取消任务，中止中转调用释放连接。
        Runnable cancel = () -> { task.cancel(true); heartbeat.shutdown(); };
        emitter.onCompletion(cancel);
        emitter.onTimeout(cancel);
        emitter.onError(error -> cancel.run());
        return emitter;
    }

    /** 对话记忆：会话列表（后端持久化，刷新/隔天回来恢复同一对话）。 */
    @GetMapping("/api/admin/ai-race/conversations")
    public ApiResponse<List<AiConversationService.ConversationSummary>> conversations(
            Authentication auth, @RequestParam(defaultValue = "30") int limit) {
        StudioPrincipal actor = admin(auth, "race:admin");
        return ApiResponse.success(conversations.list(actor.getId(), limit));
    }

    @GetMapping("/api/admin/ai-race/conversations/{id}")
    public ApiResponse<AiConversationService.ConversationDetail> conversation(
            Authentication auth, @PathVariable long id) {
        StudioPrincipal actor = admin(auth, "race:admin");
        return ApiResponse.success(conversations.get(actor.getId(), id));
    }

    @DeleteMapping("/api/admin/ai-race/conversations/{id}")
    public ApiResponse<Boolean> deleteConversation(Authentication auth, @PathVariable long id) {
        StudioPrincipal actor = admin(auth, "race:admin");
        conversations.delete(actor.getId(), id);
        return ApiResponse.success(true);
    }

    private static Long parseConversationId(ChatInput input) {
        if (input == null || input.conversationId() == null || input.conversationId().isBlank())
            return null;
        try { return Long.parseLong(input.conversationId().trim()); }
        catch (NumberFormatException error) { throw new ApiException(400, "对话标识不合法"); }
    }

    @GetMapping("/api/admin/ai-race/logs")
    public ApiResponse<List<AiRaceService.LogEntry>> logs(
            Authentication auth, @RequestParam(defaultValue = "50") int limit) {
        admin(auth, "race:admin");
        return ApiResponse.success(aiRace.logs(limit));
    }
}
