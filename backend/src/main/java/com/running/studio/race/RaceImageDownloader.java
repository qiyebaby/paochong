package com.running.studio.race;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * AI 查到的宣传主图/官方路线图下载校验：确认入库时后端下载，
 * 校验 http/https、SSRF（复用 RaceSearchService 公网校验，逐跳重定向复检）、
 * Content-Type 为图片、魔数与类型一致、大小上限 5MB、超时。
 * 成功返回 data URI（调用方按存储列上限决定存 data URI 还是保留原 URL）；
 * 失败保留原 URL 并给出说明，不阻断其他字段入库。查不到/下不来绝不编造图片。
 */
@Service
public class RaceImageDownloader {
    private static final Logger log = LoggerFactory.getLogger(RaceImageDownloader.class);
    static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final Set<String> IMAGE_TYPES =
        Set.of("image/jpeg", "image/png", "image/webp", "image/gif");

    /** ok=true 时 dataUri 为下载校验通过的图片；ok=false 时 note 说明失败原因，调用方保留原 URL 或留空。 */
    public record Result(boolean ok, String dataUri, String contentType, int bytes, String note) {
        static Result fail(String note) { return new Result(false, null, null, 0, note); }
    }

    /** HTTP 传输抽象：生产走 HttpClient 手动跟随重定向，测试注入 mock。referer 为图片所在官网页（防盗链）。 */
    interface Fetcher {
        FetchResponse fetch(String url, String referer) throws Exception;
    }
    record FetchResponse(int status, String contentType, byte[] body, String location) {}

    private final Fetcher fetcher;

    public RaceImageDownloader() { this.fetcher = new HttpFetcher(); }
    RaceImageDownloader(Fetcher fetcher) { this.fetcher = fetcher; }

    /** 下载并校验图片；任何失败都返回 ok=false + 说明，不抛异常阻断入库。 */
    public Result download(String url) { return download(url, null); }

    /**
     * 带 Referer 下载：赛事官网图片 CDN 常防盗链（无 Referer 或外站 Referer 返回 403，
     * 如无锡 stor.ihuipao.com 实测），须带图片所在官网页作 Referer 才能下。
     * 未给 Referer 且被 401/403 拒绝时，用图片自身域名根地址作 Referer 重试一次。
     */
    public Result download(String url, String referer) {
        if (url == null || url.isBlank()) return Result.fail("图片链接为空");
        String value = url.trim();
        if (!value.startsWith("https://") && !value.startsWith("http://"))
            return Result.fail("图片链接不是 http/https，已保留原链接");
        Result first = downloadOnce(value, referer);
        if (!first.ok() && (referer == null || referer.isBlank())
                && first.note() != null && (first.note().contains("HTTP 403") || first.note().contains("HTTP 401"))) {
            String origin = originOf(value);
            if (origin != null) {
                Result retry = downloadOnce(value, origin);
                if (retry.ok()) return retry;
            }
        }
        return first;
    }

    private static String originOf(String url) {
        try {
            URI uri = URI.create(url);
            return uri.getScheme() + "://" + uri.getHost() + "/";
        } catch (Exception ignored) { return null; }
    }

    private Result downloadOnce(String value, String referer) {
        String current = value;
        try {
            for (int hop = 0; hop <= 4; hop++) {
                RaceSearchService.assertPublicUrl(current);
                FetchResponse response = fetcher.fetch(current, referer);
                if (response.status() >= 300 && response.status() < 400) {
                    String location = response.location();
                    if (location == null || location.isBlank())
                        return Result.fail("图片链接重定向无地址，已保留原链接");
                    current = URI.create(current).resolve(location).toString();
                    continue;
                }
                if (response.status() < 200 || response.status() >= 300)
                    return Result.fail("图片下载失败（HTTP " + response.status() + "），已保留原链接");
                return validate(response.contentType(), response.body());
            }
            return Result.fail("图片链接重定向次数过多，已保留原链接");
        } catch (IllegalArgumentException error) {
            return Result.fail("图片链接校验未通过（" + error.getMessage() + "），已保留原链接");
        } catch (Exception error) {
            log.warn("赛事图片下载失败 {}: {}", value, RaceSearchService.describeError(error));
            return Result.fail("图片下载失败（" + RaceSearchService.describeError(error) + "），已保留原链接");
        }
    }


    /** 路线页挑图结果：url 为挑中的图片直链，preview 为后端下载生成的预览缩略图 data URI，note 说明失败原因。 */
    public record RouteMapFound(String url, String preview, int bytes, String note) {}

    /**
     * AI 只找到官网比赛路线页、没给路线图直链时，后端抓该页全部图片挑路线图：
     * 按 alt/title/路径关键词、位置、体积、尺寸评分，下载时带该页作 Referer（防盗链），
     * 挑中后返回直链+预览缩略图；抓不到返回带原因的结果，不静默。
     */
    public RouteMapFound findRouteMap(String pageUrl) {
        if (pageUrl == null || pageUrl.isBlank())
            return new RouteMapFound(null, null, 0, "无官网比赛路线页链接，未抓路线图");
        try {
            String html = null; String current = pageUrl.trim();
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
            for (int hop = 0; hop <= 4 && html == null; hop++) {
                RaceSearchService.assertPublicUrl(current);
                HttpResponse<byte[]> resp = client.send(HttpRequest.newBuilder(URI.create(current))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
                    .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8").GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
                if (resp.statusCode() >= 300 && resp.statusCode() < 400) {
                    String loc = resp.headers().firstValue("Location").orElse(null);
                    if (loc == null || loc.isBlank())
                        return new RouteMapFound(null, null, 0, "官网比赛路线页重定向无地址，未抓到路线图");
                    current = URI.create(current).resolve(loc).toString(); continue;
                }
                if (resp.statusCode() < 200 || resp.statusCode() >= 300)
                    return new RouteMapFound(null, null, 0,
                        "官网比赛路线页打开失败（HTTP " + resp.statusCode() + "），未抓到路线图");
                byte[] body = resp.body() == null ? new byte[0] : resp.body();
                html = new String(body, 0, Math.min(body.length, 1_500_000), java.nio.charset.StandardCharsets.UTF_8);
            }
            if (html == null) return new RouteMapFound(null, null, 0, "官网比赛路线页重定向过多，未抓到路线图");
            return pickRouteMap(html, current);
        } catch (Exception error) {
            log.warn("官网比赛路线页抓路线图失败 {}: {}", pageUrl, RaceSearchService.describeError(error));
            return new RouteMapFound(null, null, 0,
                "抓官网比赛路线页失败（" + RaceSearchService.describeError(error) + "），未抓到路线图");
        }
    }

    /** 兼容旧调用：只返回挑中的直链。 */
    public String findRouteMapImage(String pageUrl) { return findRouteMap(pageUrl).url(); }

    /** 页面图片候选评分挑选（可测）：逐个带 Referer 下载校验，综合分最高且体积>=30KB 者胜出。 */
    RouteMapFound pickRouteMap(String html, String pageUrl) {
        java.util.List<String[]> candidates = new java.util.ArrayList<>();
        Matcher m = Pattern.compile("<img[^>]+>", Pattern.CASE_INSENSITIVE).matcher(html);
        int index = 0;
        while (m.find()) {
            index++;
            String tag = m.group();
            Matcher sm = Pattern.compile("(?:data-src|data-original|src)\s*=\s*['\"]([^'\"]+)['\"]", Pattern.CASE_INSENSITIVE).matcher(tag);
            if (!sm.find()) continue;
            String src = sm.group(1).trim().replace("&amp;", "&");
            String low = (tag + " " + src).toLowerCase(Locale.ROOT);
            String srcLow = src.toLowerCase(Locale.ROOT);
            if (!srcLow.matches(".*\\.(jpg|jpeg|png|webp)(\\?.*)?$") && !srcLow.contains("image")) continue;
            int score = 0;
            if (low.contains("路线") || low.contains("route") || low.contains("赛道")) score += 50;
            if (low.contains("map")) score += 20;
            if (srcLow.contains(".jpg") || srcLow.contains(".jpeg")) score += 10;
            // 正文区大图通常在页面中段；页眉页脚小图靠前靠后，轻微位置分。
            if (index >= 3 && index <= 12) score += 5;
            if (low.contains("logo") || low.contains("icon") || low.contains("banner")
                    || low.contains("head") || low.contains("qr") || low.contains("weixin")
                    || low.contains("赞助") || low.contains("sponsor") || low.contains("客服")
                    || low.contains("二维码")) score -= 80;
            try { candidates.add(new String[]{URI.create(pageUrl).resolve(src).toString(), String.valueOf(score)}); }
            catch (Exception ignored) {}
        }
        candidates.sort((a, b) -> Integer.compare(Integer.parseInt(b[1]), Integer.parseInt(a[1])));
        String lastNote = candidates.isEmpty() ? "官网比赛路线页没有可用图片" : null;
        RouteMapFound best = null; int bestScore = Integer.MIN_VALUE;
        for (String[] c : candidates.stream().limit(8).toList()) {
            int base = Integer.parseInt(c[1]);
            if (base < 0) continue;
            Result r = download(c[0], pageUrl);
            if (!r.ok()) { lastNote = "路线图候选下载失败：" + r.note(); continue; }
            if (r.bytes() < 30_000) { lastNote = "路线图候选体积过小（" + (r.bytes() / 1024) + "KB），疑似图标已跳过"; continue; }
            int[] dim = imageSize(r);
            int total = base + Math.min(40, r.bytes() / 50_000)
                + (dim != null && dim[0] >= 800 ? 20 : 0)
                + (dim != null && dim[1] > dim[0] ? 10 : 0);
            if (total > bestScore) {
                bestScore = total;
                best = new RouteMapFound(c[0], previewOf(r), r.bytes(), null);
            }
        }
        if (best != null) return best;
        return new RouteMapFound(null, null, 0,
            (lastNote == null ? "官网比赛路线页未挑中路线图" : lastNote) + "，左区将显示路线文字");
    }

    /** 从 data URI 解码图片尺寸（JPEG/PNG 头），失败返回 null。 */
    static int[] imageSize(Result r) {
        try {
            byte[] body = Base64.getDecoder().decode(r.dataUri().substring(r.dataUri().indexOf(',') + 1));
            var img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(body));
            return img == null ? null : new int[]{img.getWidth(), img.getHeight()};
        } catch (Exception ignored) { return null; }
    }

    /** 预览缩略图：缩到宽<=560 的 JPEG data URI，避免确认卡直链被防盗链挡住、也避免原图 base64 过大。 */
    public static String previewOf(Result r) {
        try {
            byte[] body = Base64.getDecoder().decode(r.dataUri().substring(r.dataUri().indexOf(',') + 1));
            var img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(body));
            if (img == null) return null;
            int w = Math.min(560, img.getWidth());
            int h = Math.max(1, img.getHeight() * w / img.getWidth());
            var thumb = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
            var g = thumb.createGraphics();
            g.setColor(java.awt.Color.WHITE); g.fillRect(0, 0, w, h);
            g.drawImage(img, 0, 0, w, h, null); g.dispose();
            var out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(thumb, "jpg", out);
            return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (Exception ignored) { return null; }
    }

    /** 内容校验：Content-Type 须为图片类型、大小上限、魔数与声明类型一致（防 HTML 冒充图片）。 */
    static Result validate(String contentType, byte[] body) {
        String type = contentType == null ? ""
            : contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
        if (!IMAGE_TYPES.contains(type))
            return Result.fail("链接内容不是图片（Content-Type: "
                + (type.isBlank() ? "无" : type) + "），已保留原链接");
        if (body == null || body.length == 0)
            return Result.fail("图片内容为空，已保留原链接");
        if (body.length > MAX_BYTES)
            return Result.fail("图片过大（" + (body.length / 1024) + "KB，上限 5MB），已保留原链接");
        if (!magicMatches(type, body))
            return Result.fail("图片内容与声明类型不一致，已保留原链接");
        String dataUri = "data:" + type + ";base64," + Base64.getEncoder().encodeToString(body);
        return new Result(true, dataUri, type, body.length, null);
    }

    static boolean magicMatches(String type, byte[] b) {
        if (b == null || b.length < 12) return false;
        return switch (type) {
            case "image/jpeg" -> (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
            case "image/png" -> (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
            case "image/gif" -> b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8';
            case "image/webp" -> b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
            default -> false;
        };
    }

    static final class HttpFetcher implements Fetcher {
        private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

        @Override public FetchResponse fetch(String url, String referer) throws Exception {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
                .header("Accept", "image/jpeg,image/png,image/webp,image/gif");
            if (referer != null && !referer.isBlank()) builder.header("Referer", referer);
            HttpRequest request = builder.GET().build();
            // 流式读取并在超限时中止，避免大文件全量进内存。
            HttpResponse<java.io.InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            String location = response.headers().firstValue("Location").orElse(null);
            if (status < 200 || status >= 300) {
                try (var in = response.body()) { in.readAllBytes(); } catch (Exception ignored) {}
                return new FetchResponse(status, contentType, new byte[0], location);
            }
            try (var in = response.body()) {
                byte[] body = in.readNBytes(MAX_BYTES + 1);
                return new FetchResponse(status, contentType, body, location);
            }
        }
    }
}
