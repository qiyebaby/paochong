package com.running.studio.race;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * 官方链接可达性：先 HEAD，服务器不支持（405/501）或 HEAD 失败时回退 GET。
 * 连接 3 秒、请求 5 秒短超时；2xx/3xx 以及 401/403（站点在、只是拦爬虫）算可达，
 * 404/410/5xx 与网络错误算不可达。只检查已配置的官方链接，不抓取改写赛事内容。
 */
@Component
public class HttpRaceLinkChecker implements RaceLinkChecker {
    private final HttpClient client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(3))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    @Override
    public boolean reachable(String url) {
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (Exception e) {
            return false;
        }
        if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) return false;
        try {
            int status = send(uri, "HEAD");
            if (status == 405 || status == 501) status = send(uri, "GET");
            return isReachable(status);
        } catch (Exception headFailure) {
            try {
                return isReachable(send(uri, "GET"));
            } catch (Exception getFailure) {
                return false;
            }
        }
    }

    private int send(URI uri, String method) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(5))
            .header("User-Agent", "Mozilla/5.0 (compatible; PaochongRaceCheck/1.0)")
            .method(method, HttpRequest.BodyPublishers.noBody())
            .build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    static boolean isReachable(int status) {
        return (status >= 200 && status < 400) || status == 401 || status == 403;
    }
}
