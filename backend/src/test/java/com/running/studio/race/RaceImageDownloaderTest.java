package com.running.studio.race;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** 宣传图/路线图下载校验：非图片、超大、魔数不符、内网地址一律拒绝并保留原链接说明。 */
class RaceImageDownloaderTest {

    private static byte[] jpeg(int size) {
        byte[] body = new byte[size];
        Arrays.fill(body, (byte) 0x11);
        body[0] = (byte) 0xFF; body[1] = (byte) 0xD8; body[2] = (byte) 0xFF;
        return body;
    }

    private RaceImageDownloader downloader(RaceImageDownloader.FetchResponse response) {
        return new RaceImageDownloader((url, referer) -> response);
    }

    @Test void validJpegBecomesDataUri() {
        var result = downloader(new RaceImageDownloader.FetchResponse(
            200, "image/jpeg", jpeg(2048), null)).download("https://www.example.cn/poster.jpg");
        assertTrue(result.ok());
        assertTrue(result.dataUri().startsWith("data:image/jpeg;base64,"));
        assertEquals(2048, result.bytes());
    }

    @Test void nonImageContentTypeRejected() {
        var result = downloader(new RaceImageDownloader.FetchResponse(
            200, "text/html; charset=utf-8", "<html>官网</html>".getBytes(), null))
            .download("https://www.example.cn/poster.jpg");
        assertFalse(result.ok(), "网页冒充图片拒绝");
        assertTrue(result.note().contains("不是图片"));
    }

    @Test void oversizeRejected() {
        var result = RaceImageDownloader.validate("image/jpeg",
            jpeg(RaceImageDownloader.MAX_BYTES + 1));
        assertFalse(result.ok());
        assertTrue(result.note().contains("过大"));
    }

    @Test void magicMismatchRejected() {
        byte[] html = "<html><head><title>x</title></head><body>not image</body></html>".getBytes();
        var result = RaceImageDownloader.validate("image/png", html);
        assertFalse(result.ok(), "声明 png 但内容是 HTML 拒绝");
    }

    @Test void intranetUrlRejected() {
        var result = downloader(new RaceImageDownloader.FetchResponse(
            200, "image/jpeg", jpeg(100), null)).download("http://127.0.0.1:8080/poster.jpg");
        assertFalse(result.ok(), "内网地址 SSRF 拒绝");
        assertTrue(result.note().contains("保留原链接"));
        var local = downloader(new RaceImageDownloader.FetchResponse(
            200, "image/jpeg", jpeg(100), null)).download("http://localhost/poster.jpg");
        assertFalse(local.ok());
        var scheme = downloader(new RaceImageDownloader.FetchResponse(
            200, "image/jpeg", jpeg(100), null)).download("file:///etc/passwd");
        assertFalse(scheme.ok(), "非 http/https 拒绝");
    }

    @Test void redirectToIntranetRejected() {
        RaceImageDownloader redirecting = new RaceImageDownloader((url, referer) ->
            url.contains("example.cn")
                ? new RaceImageDownloader.FetchResponse(302, "", new byte[0], "http://192.168.1.1/x.jpg")
                : new RaceImageDownloader.FetchResponse(200, "image/jpeg", jpeg(100), null));
        var result = redirecting.download("https://www.example.cn/poster.jpg");
        assertFalse(result.ok(), "重定向逐跳复检，跳内网拒绝");
    }

    @Test void refererPassedForAntiHotlinkCdn() {
        // 无锡 stor.ihuipao.com 实测：无 Referer 403、带官网页 Referer 200。
        RaceImageDownloader d = new RaceImageDownloader((url, referer) ->
            referer != null && referer.contains("wuximarathon.com")
                ? new RaceImageDownloader.FetchResponse(200, "image/jpeg", jpeg(1347383), null)
                : new RaceImageDownloader.FetchResponse(403, "text/html", new byte[0], null));
        assertFalse(d.download("https://stor.ihuipao.com/image/route.jpg",
            "https://example.com/").ok());
        var ok = d.download("https://stor.ihuipao.com/image/route.jpg",
            "https://wuximarathon.com/page/route.html");
        assertTrue(ok.ok());
        assertEquals(1347383, ok.bytes());
    }

    @Test void forbiddenWithoutRefererRetriesImageOrigin() {
        RaceImageDownloader d = new RaceImageDownloader((url, referer) ->
            "https://stor.ihuipao.com/".equals(referer)
                ? new RaceImageDownloader.FetchResponse(200, "image/jpeg", jpeg(50000), null)
                : new RaceImageDownloader.FetchResponse(403, "text/html", new byte[0], null));
        assertTrue(d.download("https://stor.ihuipao.com/image/route.jpg").ok());
    }

    @Test void pickRouteMapFromOfficialPageWithReferer() {
        // 无锡比赛路线页结构：页眉 png、路线图 jpg（哈希名无关键词）、赞助商 png。
        String html = "<img src=\"https://stor.ihuipao.com/image/logo.png\" alt=\"无锡马拉松\" />"
            + "<img src=\"//stor.ihuipao.com/image/banner.png?imageView2/2/w/1392\" alt=\"\" />"
            + "<img src=\"//stor.ihuipao.com/image/2aada3e34c40b290bb2134525babb95b.jpg\"/>"
            + "<img src=\"//stor.ihuipao.com/image/sponsor.png?imageView2/2/w/750\" title=\"赞助商合集\" />";
        RaceImageDownloader d = new RaceImageDownloader((url, referer) -> {
            if (referer == null || !referer.contains("wuximarathon.com"))
                return new RaceImageDownloader.FetchResponse(403, "text/html", new byte[0], null);
            if (url.endsWith(".jpg"))
                return new RaceImageDownloader.FetchResponse(200, "image/jpeg", realJpeg(), null);
            return new RaceImageDownloader.FetchResponse(200, "image/png", png(60000), null);
        });
        var found = d.pickRouteMap(html, "https://wuximarathon.com/page/route.html");
        assertEquals("https://stor.ihuipao.com/image/2aada3e34c40b290bb2134525babb95b.jpg", found.url(),
            "应挑中路线图 jpg 而非赞助商图");
        assertNotNull(found.preview(), "确认卡预览缩略图应生成");
        assertTrue(found.preview().startsWith("data:image/jpeg;base64,"));
    }

    private static byte[] realJpeg() {
        try {
            var img = new java.awt.image.BufferedImage(1240, 1650, java.awt.image.BufferedImage.TYPE_INT_RGB);
            var g = img.createGraphics();
            g.setColor(java.awt.Color.WHITE); g.fillRect(0, 0, 1240, 1650);
            g.setColor(java.awt.Color.GREEN); g.drawLine(100, 1500, 1100, 200); g.dispose();
            var out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "jpg", out);
            byte[] body = out.toByteArray();
            // 补足体积模拟真实路线图 1.3MB（JPEG 尾部填充不影响解码）。
            byte[] padded = new byte[Math.max(body.length, 400_000)];
            System.arraycopy(body, 0, padded, 0, body.length);
            return padded;
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private static byte[] png(int size) {
        byte[] body = new byte[size];
        Arrays.fill(body, (byte) 0x11);
        body[0] = (byte) 0x89; body[1] = 'P'; body[2] = 'N'; body[3] = 'G';
        return body;
    }

    @Test void httpErrorKeepsOriginalUrlNote() {
        var result = downloader(new RaceImageDownloader.FetchResponse(
            404, "text/html", new byte[0], null)).download("https://www.example.cn/gone.jpg");
        assertFalse(result.ok());
        assertTrue(result.note().contains("404"));
        assertTrue(result.note().contains("保留原链接"));
    }
}
