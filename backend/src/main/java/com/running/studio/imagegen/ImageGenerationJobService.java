package com.running.studio.imagegen;

import com.running.studio.common.ApiException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.stereotype.Service;

/**
 * 生图异步任务：提交后立即返回任务 id，前端轮询状态看进度，
 * 生成数分钟也不会卡死请求。任务只存内存（重启即失效，重新生成即可），保留 1 小时。
 */
@Service
public class ImageGenerationJobService {
    public record GroupInput(String prompt, List<Long> raceIds) {}
    public record GroupResult(List<Long> raceIds, String status, String message, List<String> imageUrls) {}
    public record Job(String id, String kind, String status, String message,
                      List<String> imageUrls, List<Long> raceIds, Instant createdAt,
                      List<GroupResult> groups, int totalGroups, int completedGroups) {}

    private final ImageGenerationService generation;
    private final GeneratedImageStore store;
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "image-generation");
        thread.setDaemon(true);
        return thread;
    });

    public ImageGenerationJobService(ImageGenerationService generation, GeneratedImageStore store) {
        this.generation = generation;
        this.store = store;
    }

    /** 单张生成：结果 1 个 URL，前端预览确认后自行保存到目标（如赛事图）。 */
    public Job submitSingle(String prompt) {
        return submit("SINGLE", prompt, List.of(), bytes -> List.of(store.save(bytes)));
    }

    /** 四宫格一组（1~4 场，最后一组可不足 4 场）：裁剪后按 raceIds 顺序取图，确认后再入库。 */
    public Job submitQuad(String prompt, List<Long> raceIds) {
        validateGroup(prompt, raceIds);
        int count = raceIds.size();
        return submit("QUAD", prompt, List.copyOf(raceIds),
            bytes -> store.saveQuadrants(bytes).subList(0, count));
    }

    /**
     * 批量队列：任意多场按每 4 场一组（前端已分组），后端单线程逐组调用生图，
     * 每组生成后裁剪；单组失败记录后继续后续组，不中断整批。前端轮询看 groups 进度，
     * 失败组可单独用 submitQuad 重试。已有图不覆盖由入库 assign 保证。
     */
    public Job submitQuadBatch(List<GroupInput> groups) {
        if (groups == null || groups.isEmpty()) throw new ApiException(400, "请至少选择 1 场赛事");
        if (groups.size() > 50) throw new ApiException(400, "单批最多 50 组（200 场），请分批生成");
        groups.forEach(g -> validateGroup(g.prompt(), g.raceIds()));
        cleanup();
        List<GroupResult> initial = groups.stream()
            .map(g -> new GroupResult(List.copyOf(g.raceIds()), "PENDING", "排队中…", List.of())).toList();
        List<Long> allIds = groups.stream().flatMap(g -> g.raceIds().stream()).toList();
        Job pending = new Job(UUID.randomUUID().toString(), "QUAD_BATCH", "PENDING",
            "排队中，共 " + groups.size() + " 组", List.of(), allIds, Instant.now(), initial, groups.size(), 0);
        jobs.put(pending.id(), pending);
        executor.execute(() -> {
            List<GroupResult> results = new java.util.ArrayList<>(initial);
            int done = 0, failed = 0;
            for (int i = 0; i < groups.size(); i++) {
                GroupInput group = groups.get(i);
                results.set(i, new GroupResult(results.get(i).raceIds(), "RUNNING",
                    "正在生成第 " + (i + 1) + "/" + groups.size() + " 组…", List.of()));
                jobs.put(pending.id(), batchJob(pending, "RUNNING",
                    "正在生成第 " + (i + 1) + "/" + groups.size() + " 组，已完成 " + done + " 组", results, done));
                try {
                    byte[] bytes = generation.generate(group.prompt().trim());
                    List<String> urls = store.saveQuadrants(bytes).subList(0, group.raceIds().size());
                    results.set(i, new GroupResult(results.get(i).raceIds(), "SUCCEEDED", "生成完成", urls));
                } catch (ApiException e) {
                    failed++;
                    results.set(i, new GroupResult(results.get(i).raceIds(), "FAILED", e.getMessage(), List.of()));
                } catch (Exception e) {
                    failed++;
                    results.set(i, new GroupResult(results.get(i).raceIds(), "FAILED", "生图失败，可重试本组", List.of()));
                }
                done++;
                jobs.put(pending.id(), batchJob(pending, done == groups.size() ? "SUCCEEDED" : "RUNNING",
                    "已完成 " + done + "/" + groups.size() + " 组" + (failed > 0 ? "，失败 " + failed + " 组可重试" : ""),
                    results, done));
            }
        });
        return pending;
    }

    private static void validateGroup(String prompt, List<Long> raceIds) {
        if (prompt == null || prompt.isBlank()) throw new ApiException(400, "提示词不能为空");
        if (raceIds == null || raceIds.isEmpty() || raceIds.size() > 4)
            throw new ApiException(400, "每组四宫格需要 1~4 场赛事");
    }

    private static Job batchJob(Job base, String status, String message, List<GroupResult> groups, int completed) {
        List<String> urls = groups.stream().flatMap(g -> g.imageUrls().stream()).toList();
        return new Job(base.id(), base.kind(), status, message, urls, base.raceIds(), base.createdAt(),
            List.copyOf(groups), base.totalGroups(), completed);
    }

    public Job job(String id) {
        Job job = jobs.get(id);
        if (job == null) throw new ApiException(404, "生图任务不存在或已过期，请重新生成");
        return job;
    }

    private Job submit(String kind, String prompt, List<Long> raceIds,
                       java.util.function.Function<byte[], List<String>> saver) {
        if (prompt == null || prompt.isBlank()) throw new ApiException(400, "提示词不能为空");
        cleanup();
        Job pending = new Job(UUID.randomUUID().toString(), kind, "PENDING", "排队中…",
            List.of(), raceIds, Instant.now(), List.of(), 0, 0);
        jobs.put(pending.id(), pending);
        executor.execute(() -> {
            jobs.put(pending.id(), withStatus(pending, "RUNNING", "正在生成图片，可能需要几分钟…", List.of()));
            try {
                byte[] bytes = generation.generate(prompt);
                List<String> urls = saver.apply(bytes);
                jobs.put(pending.id(), withStatus(pending, "SUCCEEDED", "生成完成", urls));
            } catch (ApiException e) {
                jobs.put(pending.id(), withStatus(pending, "FAILED", e.getMessage(), List.of()));
            } catch (Exception e) {
                jobs.put(pending.id(), withStatus(pending, "FAILED", "生图失败，请稍后重试", List.of()));
            }
        });
        return pending;
    }

    private static Job withStatus(Job job, String status, String message, List<String> urls) {
        return new Job(job.id(), job.kind(), status, message, urls, job.raceIds(), job.createdAt(),
            job.groups(), job.totalGroups(), job.completedGroups());
    }

    private void cleanup() {
        Instant cutoff = Instant.now().minusSeconds(3600);
        jobs.values().removeIf(job -> job.createdAt().isBefore(cutoff));
    }
}
