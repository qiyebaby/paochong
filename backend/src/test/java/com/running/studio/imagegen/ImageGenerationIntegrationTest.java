package com.running.studio.imagegen;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.TestDatabase;
import com.running.studio.common.ApiException;
import com.running.studio.config.DataDirectoryInitializer;
import com.running.studio.race.RaceService;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * AI 生图：进程内 mock 服务商（云端沙箱拦截 Java 出站 TCP，无法起真实 mock server），
 * 按 image.mlgb7.com 实测形态模拟：async 202 + poll_url + items/results、同步 url/b64、错误透传；
 * 另测配置加密、四宫格裁剪与只填无图入库。
 */
@SpringBootTest @ActiveProfiles("test") @ContextConfiguration(initializers = DataDirectoryInitializer.class)
class ImageGenerationIntegrationTest {
    static final Path DIRECTORY = TestDatabase.directory();
    static final String MOCK_BASE = "https://image.example.com";
    static final AtomicReference<String> mode = new AtomicReference<>("async");
    static final AtomicReference<Map<String, String>> lastHeaders = new AtomicReference<>();
    static final AtomicReference<JsonNode> lastBody = new AtomicReference<>();
    static final AtomicInteger pollCount = new AtomicInteger();
    static byte[] pngBytes;

    @DynamicPropertySource static void properties(DynamicPropertyRegistry values) {
        values.add("studio.data-directory", () -> DIRECTORY.toString().replace('\\', '/')); com.running.studio.TestDatabase.register(values, DIRECTORY);
        values.add("STUDIO_CREDENTIAL_KEY",
            () -> Base64.getEncoder().encodeToString(new byte[32]));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired ImageGenerationSettingsService settings;
    @Autowired GeneratedImageStore store;
    @Autowired RaceService races;
    @Autowired ObjectMapper json;

    ImageGenerationService generation;
    ImageGenerationJobService jobs;

    @BeforeAll static void makeImage() throws Exception {
        System.setProperty("studio.imagegen.poll-ms", "10");
        BufferedImage image = new BufferedImage(800, 800, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.RED); g.fillRect(0, 0, 400, 400);
        g.setColor(Color.GREEN); g.fillRect(400, 0, 400, 400);
        g.setColor(Color.BLUE); g.fillRect(0, 400, 400, 400);
        g.setColor(Color.YELLOW); g.fillRect(400, 400, 400, 400);
        g.dispose();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        ImageIO.write(image, "png", buffer);
        pngBytes = buffer.toByteArray();
    }

    /** mock 服务商：按 mode 返回不同形态，并记录请求头/请求体供断言。 */
    private ImageGenerationService.Transport mockTransport() {
        return (method, url, headers, body, timeout) -> {
            if (headers.containsKey("Authorization")) lastHeaders.set(headers);
            try {
                if (url.endsWith("/images/result.png"))
                    return new ImageGenerationService.Transport.Reply(200, pngBytes);
                if (method.equals("GET")) {
                    // poll_url 轮询：第一次 running，之后 success + results.url（b64_json 为空串，实测形态）
                    int count = pollCount.incrementAndGet();
                    String payload = count < 2
                        ? "{\"items\":[{\"status\":\"running\",\"terminal\":false,\"results\":[]}],\"missing_ids\":[]}"
                        : "{\"items\":[{\"status\":\"success\",\"terminal\":true,\"duration_ms\":23000,"
                            + "\"results\":[{\"url\":\"" + MOCK_BASE + "/images/result.png\",\"path\":\"/images/result.png\","
                            + "\"b64_json\":\"\",\"width\":1536,\"height\":1024}]}],\"missing_ids\":[]}";
                    return reply(200, payload);
                }
                lastBody.set(json.readTree(body));
                return switch (mode.get()) {
                    case "async" -> reply(202, "{\"object\":\"image_task\",\"id\":\"task-1\",\"task_id\":\"task-1\","
                        + "\"status\":\"queued\",\"poll_url\":\"" + MOCK_BASE + "/api/image-tasks?ids=task-1\"}");
                    case "b64" -> reply(200, "{\"data\":[{\"b64_json\":\""
                        + Base64.getEncoder().encodeToString(pngBytes) + "\"}]}");
                    case "url" -> reply(200, "{\"data\":[{\"url\":\"" + MOCK_BASE + "/images/result.png\"}]}");
                    case "noasync" -> lastBody.get().has("async")
                        ? reply(400, "{\"error\":{\"message\":\"unknown parameter: async\"}}")
                        : reply(200, "{\"data\":[{\"b64_json\":\""
                            + Base64.getEncoder().encodeToString(pngBytes) + "\"}]}");
                    case "error" -> reply(429, "{\"error\":{\"message\":\"余额不足，请充值\"}}");
                    case "failprompt" -> body != null && body.contains("FAILGROUP")
                        ? reply(429, "{\"error\":{\"message\":\"余额不足，请充值\"}}")
                        : reply(200, "{\"data\":[{\"b64_json\":\""
                            + Base64.getEncoder().encodeToString(pngBytes) + "\"}]}");
                    default -> reply(500, "{}");
                };
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
    }

    private static ImageGenerationService.Transport.Reply reply(int status, String body) {
        return new ImageGenerationService.Transport.Reply(status, body.getBytes(StandardCharsets.UTF_8));
    }

    @BeforeEach void clean() {
        jdbc.update("DELETE FROM sys_setting WHERE setting_key='ai.image-generation'");
        jdbc.update("DELETE FROM race_event WHERE name LIKE '生图测试%'");
        mode.set("async");
        pollCount.set(0);
        generation = new ImageGenerationService(settings, json, mockTransport());
        jobs = new ImageGenerationJobService(generation, store);
    }

    private void configure() {
        var view = settings.view();
        settings.update(1L, MOCK_BASE, "test-key-123", false, "image-2.6", "1536x1024", "auto", view.revision());
    }

    @Test void defaultsAndUnconfiguredPrompt() {
        var view = settings.view();
        assertEquals("https://image.mlgb7.com", view.baseUrl());
        assertEquals("image-2.6", view.model());
        assertEquals("1536x1024", view.size());
        assertEquals("auto", view.quality());
        assertFalse(view.configured());
        ApiException error = assertThrows(ApiException.class, () -> generation.generate("无锡太湖"));
        assertEquals(409, error.getStatus());
        assertTrue(error.getMessage().contains("系统配置"), error.getMessage());
    }

    @Test void settingsEncryptKeyAndNeverEcho() {
        configure();
        var view = settings.view();
        assertTrue(view.configured());
        String stored = jdbc.queryForObject(
            "SELECT setting_value FROM sys_setting WHERE setting_key='ai.image-generation'", String.class);
        assertFalse(stored.contains("test-key-123"), "Key 不得明文落库");
        var updated = settings.update(1L, MOCK_BASE + "/v1", "", false, "image-2.6", "1024x1024", "high", view.revision());
        assertTrue(updated.configured(), "留空应保留已配置 Key");
        assertEquals(MOCK_BASE, updated.baseUrl(), "填了 /v1 应自动去掉");
        assertEquals("high", updated.quality());
        var cleared = settings.update(1L, MOCK_BASE, "", true, "image-2.6", "1024x1024", "auto", updated.revision());
        assertFalse(cleared.configured());
    }

    @Test void generateAsyncPollUrlLikeRealProvider() {
        configure();
        mode.set("async");
        assertArrayEquals(pngBytes, generation.generate("无锡蠡湖地标"));
        assertTrue(pollCount.get() >= 2, "应轮询 poll_url 直到 success");
        assertEquals("Bearer test-key-123", lastHeaders.get().get("Authorization"));
        assertTrue(lastHeaders.get().get("User-Agent").contains("Chrome"),
            "必须带浏览器 UA，否则 Cloudflare 403");
        assertEquals("image-2.6", lastBody.get().get("model").asText());
        assertEquals("1536x1024", lastBody.get().get("size").asText());
        assertEquals("url", lastBody.get().get("response_format").asText());
        assertTrue(lastBody.get().get("async").asBoolean());
        assertFalse(lastBody.get().has("quality"), "quality=auto 时不传");
    }

    @Test void generateSyncB64UrlNoAsyncAndErrorPassthrough() {
        configure();
        mode.set("b64");
        assertArrayEquals(pngBytes, generation.generate("苏州金鸡湖"));
        mode.set("url");
        assertArrayEquals(pngBytes, generation.generate("南京玄武湖"));
        mode.set("noasync");
        assertArrayEquals(pngBytes, generation.generate("杭州西湖"), "不认 async 应去掉重试");
        mode.set("error");
        ApiException error = assertThrows(ApiException.class, () -> generation.generate("上海外滩"));
        assertTrue(error.getMessage().contains("余额不足"), error.getMessage());
    }

    @Test void singleJobSavesAccessibleImage() throws Exception {
        configure();
        var job = jobs.submitSingle("无锡太湖地标");
        var done = awaitJob(job.id());
        assertEquals("SUCCEEDED", done.status(), done.message());
        assertEquals(1, done.imageUrls().size());
        String url = done.imageUrls().get(0);
        assertTrue(url.matches("/api/generated-images/[0-9a-f-]{36}\\.jpg"), url);
        byte[] saved = store.read(url.substring(url.lastIndexOf('/') + 1));
        assertTrue(saved.length > 1000);
        assertNotNull(ImageIO.read(new java.io.ByteArrayInputStream(saved)));
        assertTrue(Files.isRegularFile(DIRECTORY.resolve("generated-images")
            .resolve(url.substring(url.lastIndexOf('/') + 1))));
    }

    @Test void quadJobCropsAndAssignsOnlyImagelessRaces() throws Exception {
        configure();
        LocalDate date = LocalDate.now().plusDays(60);
        long[] ids = new long[4];
        for (int i = 0; i < 4; i++)
            ids[i] = races.adminCreate(new RaceService.RaceInput("生图测试马拉松" + i, null, null,
                date.plusDays(i), "07:30", "江苏省", "城市" + i, null, null, null, null,
                "全程马拉松", 10000, null, "A", null, null, null, null, null, null, null, null, null, null, null,
                i == 3 ? "https://example.com/existing.jpg" : null, null, null, null, null, null, null, null, null, null, null));
        var job = jobs.submitQuad("四宫格四城市地标", List.of(ids[0], ids[1], ids[2], ids[3]));
        var done = awaitJob(job.id());
        assertEquals("SUCCEEDED", done.status(), done.message());
        assertEquals(4, done.imageUrls().size());
        for (String url : done.imageUrls()) {
            BufferedImage crop = ImageIO.read(new java.io.ByteArrayInputStream(
                store.read(url.substring(url.lastIndexOf('/') + 1))));
            assertEquals(400, crop.getWidth());
            assertEquals(225, crop.getHeight(), "每格应裁 16:9");
        }
        BufferedImage first = ImageIO.read(new java.io.ByteArrayInputStream(
            store.read(done.imageUrls().get(0).substring(done.imageUrls().get(0).lastIndexOf('/') + 1))));
        Color center = new Color(first.getRGB(200, 112));
        assertTrue(center.getRed() > 180 && center.getGreen() < 90, "左上格应为红色系: " + center);

        var result = races.assignGeneratedImages(List.of(
            new RaceService.ImageAssignment(ids[0], done.imageUrls().get(0)),
            new RaceService.ImageAssignment(ids[1], done.imageUrls().get(1)),
            new RaceService.ImageAssignment(ids[2], done.imageUrls().get(2)),
            new RaceService.ImageAssignment(ids[3], done.imageUrls().get(3))));
        assertEquals(3, result.assigned());
        assertEquals(1, result.skipped(), "已有图的赛事不覆盖");
        assertEquals("https://example.com/existing.jpg",
            jdbc.queryForObject("SELECT image_url FROM race_event WHERE id=?", String.class, ids[3]));
        assertEquals(done.imageUrls().get(0),
            jdbc.queryForObject("SELECT image_url FROM race_event WHERE id=?", String.class, ids[0]));
    }

    @Test void quadBatchQueueContinuesAfterGroupFailureAndRetries() throws Exception {
        configure();
        mode.set("failprompt");
        LocalDate date = LocalDate.now().plusDays(90);
        java.util.List<Long> ids = new java.util.ArrayList<>();
        for (int i = 0; i < 9; i++)
            ids.add(races.adminCreate(new RaceService.RaceInput("生图测试批量" + i, null, null,
                date.plusDays(i), "07:30", "江苏省", "城市" + i, null, null, null, null,
                "全程马拉松", 10000, null, "A", null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null)));
        var job = jobs.submitQuadBatch(List.of(
            new ImageGenerationJobService.GroupInput("第一组风景", ids.subList(0, 4)),
            new ImageGenerationJobService.GroupInput("FAILGROUP 第二组", ids.subList(4, 8)),
            new ImageGenerationJobService.GroupInput("第三组风景", ids.subList(8, 9))));
        var done = awaitJob(job.id());
        assertEquals("SUCCEEDED", done.status(), done.message());
        assertEquals(3, done.totalGroups());
        assertEquals(3, done.completedGroups());
        assertEquals("SUCCEEDED", done.groups().get(0).status());
        assertEquals("FAILED", done.groups().get(1).status(), "单组失败不中断后续");
        assertEquals("SUCCEEDED", done.groups().get(2).status());
        assertEquals(5, done.imageUrls().size(), "4+0+1 张裁剪图");
        // 失败组单独重试
        mode.set("b64");
        var retry = awaitJob(jobs.submitQuad("第二组重试风景", ids.subList(4, 8)).id());
        assertEquals("SUCCEEDED", retry.status(), retry.message());
        assertEquals(4, retry.imageUrls().size());
    }

    private ImageGenerationJobService.Job awaitJob(String id) throws Exception {
        for (int i = 0; i < 200; i++) {
            var job = jobs.job(id);
            if (job.status().equals("SUCCEEDED") || job.status().equals("FAILED")) return job;
            Thread.sleep(50);
        }
        fail("生图任务超时未完成");
        return null;
    }
}
