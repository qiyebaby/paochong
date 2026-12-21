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
    public record Job(String id, String kind, String status, String message,
                      List<String> imageUrls, List<Long> raceIds, Instant createdAt) {}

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

    /** 四宫格批量：生成后自动四等分裁 16:9，结果 4 个 URL 与 raceIds 一一对应，确认后再入库。 */
    public Job submitQuad(String prompt, List<Long> raceIds) {
        if (raceIds == null || raceIds.size() != 4)
            throw new ApiException(400, "四宫格批量配图需要正好选择 4 场赛事");
        return submit("QUAD", prompt, List.copyOf(raceIds), store::saveQuadrants);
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
            List.of(), raceIds, Instant.now());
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
        return new Job(job.id(), job.kind(), status, message, urls, job.raceIds(), job.createdAt());
    }

    private void cleanup() {
        Instant cutoff = Instant.now().minusSeconds(3600);
        jobs.values().removeIf(job -> job.createdAt().isBefore(cutoff));
    }
}
