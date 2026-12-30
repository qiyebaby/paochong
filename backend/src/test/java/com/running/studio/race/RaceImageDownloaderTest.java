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
        return new RaceImageDownloader(url -> response);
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
        RaceImageDownloader redirecting = new RaceImageDownloader(url ->
            url.contains("example.cn")
                ? new RaceImageDownloader.FetchResponse(302, "", new byte[0], "http://192.168.1.1/x.jpg")
                : new RaceImageDownloader.FetchResponse(200, "image/jpeg", jpeg(100), null));
        var result = redirecting.download("https://www.example.cn/poster.jpg");
        assertFalse(result.ok(), "重定向逐跳复检，跳内网拒绝");
    }

    @Test void httpErrorKeepsOriginalUrlNote() {
        var result = downloader(new RaceImageDownloader.FetchResponse(
            404, "text/html", new byte[0], null)).download("https://www.example.cn/gone.jpg");
        assertFalse(result.ok());
        assertTrue(result.note().contains("404"));
        assertTrue(result.note().contains("保留原链接"));
    }
}
