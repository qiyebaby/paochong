package com.running.studio.race;

import com.running.studio.common.ApiException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.*;
import org.springframework.stereotype.Service;

/**
 * 联网检索补全：公开搜索页（Bing / DuckDuckGo）找候选，官方来源优先排序，
 * 抓取页面正文用规则解析可核实字段。查不到不编造，返回空字段+明确提示。
 * 防 SSRF：仅 http/https 公网地址（解析 IP 非私网/回环/链路本地），手动跟随重定向并逐跳校验，
 * 限响应大小与超时。结果只作预览，保存仍由管理员确认。
 */
@Service
public class RaceSearchService {
    public record SearchInput(String name, String city, String province, Integer year) {}
    public record Source(String title, String url, String host, boolean official) {}
    public record SearchResult(Map<String, String> fields, List<Source> sources, String message, String verifiedAt) {}

    /** HTTP 传输抽象：生产走 HttpClient，测试注入 mock 页面。 */
    interface Transport { String fetch(String url) throws Exception; }

    private final Transport transport;
    public RaceSearchService() { this.transport = new HttpTransport(); }
    RaceSearchService(Transport transport) { this.transport = transport; }

    private static final int MAX_PAGES = 5;
    private static final List<String> AGGREGATORS = List.of(
        "zuicool", "iranshao", "paobu", "marathonchina", "chinamarathon", "runningby", "bbs", "zhihu", "baidu.com/baike", "wikipedia");
    private static final List<String> OFFICIAL_HINTS = List.of(
        ".gov.cn", "athletics.org.cn", "chinamarathon.org", ".org.cn", "marathon", "sports");

    public SearchResult search(SearchInput in) {
        if (in == null || in.name() == null || in.name().isBlank())
            throw new ApiException(400, "请先填写赛事名称再检索");
        int year = in.year() != null ? in.year() : LocalDate.now().getYear();
        if (year < 2000 || year > 2100) throw new ApiException(400, "年份不合法");
        String name = in.name().trim().replace("副本", "").trim();
        String city = in.city() == null ? "" : in.city().trim();
        String province = in.province() == null ? "" : in.province().trim();
        List<String> queries = List.of(
            year + " " + name + " 官方 报名 竞赛规程",
            year + " " + (city.isBlank() ? province : city) + " " + name + " 组委会");
        LinkedHashMap<String, Source> candidates = new LinkedHashMap<>();
        for (String q : queries) {
            for (Source s : searchEngine(q)) candidates.putIfAbsent(s.url(), s);
            if (candidates.size() >= 12) break;
        }
        List<Source> ranked = candidates.values().stream()
            .sorted(Comparator.comparingInt((Source s) -> score(s, name, city)).reversed())
            .limit(MAX_PAGES).toList();
        Map<String, String> fields = new LinkedHashMap<>();
        List<Source> used = new ArrayList<>();
        for (Source s : ranked) {
            String html;
            try { html = transport.fetch(s.url()); } catch (Exception e) { continue; }
            if (html == null || html.isBlank()) continue;
            String text = htmlToText(html);
            if (!relevant(text, name, city, year)) continue;
            Map<String, String> parsed = parseFields(text, year);
            if (parsed.isEmpty()) continue;
            parsed.forEach(fields::putIfAbsent);
            used.add(s);
            if (fields.size() >= 8) break;
        }
        if (!used.isEmpty()) {
            fields.putIfAbsent("sourceUrl", used.get(0).url());
            if (used.get(0).official()) fields.putIfAbsent("officialWebsite", originOf(used.get(0).url()));
        }
        String message = used.isEmpty()
            ? "未检索到可核实的官方记录，请核对名称/城市/年份后重试，或手动填写（查不到的字段保持待官方确认）"
            : "已从 " + used.size() + " 个来源解析出 " + fields.size() + " 个字段，请勾选采纳后保存";
        return new SearchResult(fields, used, message, LocalDate.now().toString());
    }

    private List<Source> searchEngine(String query) {
        String enc = URLEncoder.encode(query, StandardCharsets.UTF_8);
        List<Source> out = new ArrayList<>();
        try { out.addAll(parseBing(transport.fetch("https://www.bing.com/search?q=" + enc + "&count=10"))); }
        catch (Exception ignored) {}
        if (out.isEmpty()) {
            try { out.addAll(parseDdg(transport.fetch("https://html.duckduckgo.com/html/?q=" + enc))); }
            catch (Exception ignored) {}
        }
        return out;
    }

    static List<Source> parseBing(String html) {
        List<Source> out = new ArrayList<>();
        if (html == null) return out;
        Matcher m = Pattern.compile("<li class=\"b_algo\".*?<h2[^>]*><a[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);
        while (m.find() && out.size() < 10) {
            String url = decode(m.group(1));
            if (isHttp(url)) out.add(source(decode(stripTags(m.group(2))), url));
        }
        return out;
    }

    static List<Source> parseDdg(String html) {
        List<Source> out = new ArrayList<>();
        if (html == null) return out;
        Matcher m = Pattern.compile("class=\"result__a\"[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);
        while (m.find() && out.size() < 10) {
            String url = decode(m.group(1));
            int uddg = url.indexOf("uddg=");
            if (uddg >= 0) {
                String rest = url.substring(uddg + 5);
                int amp = rest.indexOf('&');
                url = java.net.URLDecoder.decode(amp >= 0 ? rest.substring(0, amp) : rest, StandardCharsets.UTF_8);
            }
            if (isHttp(url)) out.add(source(decode(stripTags(m.group(2))), url));
        }
        return out;
    }

    private static Source source(String title, String url) {
        String host = "";
        try { host = URI.create(url).getHost(); } catch (Exception ignored) {}
        if (host == null) host = "";
        boolean official = OFFICIAL_HINTS.stream().anyMatch(host::contains)
            && AGGREGATORS.stream().noneMatch(url::contains);
        return new Source(title == null ? "" : title.trim(), url, host, official);
    }

    private static int score(Source s, String name, String city) {
        int v = 0;
        if (s.host().endsWith(".gov.cn")) v += 50;
        if (s.host().contains("athletics.org.cn")) v += 45;
        if (s.official()) v += 25;
        if (AGGREGATORS.stream().anyMatch(s.url()::contains)) v -= 40;
        if (!city.isBlank() && s.title().contains(city)) v += 5;
        String core = coreName(name);
        if (!core.isBlank() && s.title().contains(core)) v += 10;
        return v;
    }

    static String coreName(String name) {
        return name.replaceAll("20\\d\\d", "").replaceAll("第\\d+届", "").trim();
    }

    private static boolean relevant(String text, String name, String city, int year) {
        if (!text.contains(String.valueOf(year))) return false;
        String core = coreName(name);
        // 核心名较长时取尾部赛事名片段匹配（冠名可变）
        String tail = core.length() > 4 ? core.substring(core.length() - 4) : core;
        return (!tail.isBlank() && text.contains(tail)) || (!city.isBlank() && text.contains(city) && text.contains("马拉松"));
    }

    /** 从官方页面正文解析可核实字段；解析不到的字段不返回，绝不编造。 */
    static Map<String, String> parseFields(String text, int year) {
        Map<String, String> f = new LinkedHashMap<>();
        String t = text.replaceAll("\\s+", " ");
        // 比赛日期：优先带比赛语境的日期
        Matcher raceDate = Pattern.compile("(?:比赛时间|开赛时间|比赛日期|将于|定于)[^。；]{0,30}?(20\\d\\d)年(\\d{1,2})月(\\d{1,2})日").matcher(t);
        if (raceDate.find() && Integer.parseInt(raceDate.group(1)) == year)
            f.put("raceDate", iso(raceDate.group(1), raceDate.group(2), raceDate.group(3)));
        else {
            Matcher any = Pattern.compile("(20\\d\\d)年(\\d{1,2})月(\\d{1,2})日[^。；]{0,20}?(?:开赛|鸣枪|举行|开跑)").matcher(t);
            if (any.find() && Integer.parseInt(any.group(1)) == year)
                f.put("raceDate", iso(any.group(1), any.group(2), any.group(3)));
        }
        Matcher start = Pattern.compile("(?:起跑时间|发令时间|鸣枪时间|上午|早上)\\s*(\\d{1,2})[:：](\\d{2})").matcher(t);
        if (start.find()) f.put("startTime", String.format("%02d:%s", Integer.parseInt(start.group(1)), start.group(2)));
        List<String> events = new ArrayList<>();
        if (t.contains("全程马拉松") || t.contains("马拉松（42")) events.add("全程马拉松");
        if (t.contains("半程马拉松")) events.add("半程马拉松");
        if (t.contains("10公里") || t.contains("十公里")) events.add("10公里");
        if (t.contains("5公里")) events.add("5公里");
        if (!events.isEmpty()) f.put("events", String.join("、", events));
        Matcher scale = Pattern.compile("(?:规模|参赛人数|名额)[^。；]{0,20}?([\\d,]{3,7})\\s*(?:人|名)").matcher(t);
        if (scale.find()) f.put("scale", scale.group(1).replace(",", ""));
        Matcher reg = Pattern.compile("报名时间[^。；]{0,10}?(20\\d\\d)年(\\d{1,2})月(\\d{1,2})日[^。；]{0,30}?(?:至|到|—|-)\\s*(?:(20\\d\\d)年)?(\\d{1,2})月(\\d{1,2})日").matcher(t);
        if (reg.find()) {
            f.put("registrationStart", iso(reg.group(1), reg.group(2), reg.group(3)));
            f.put("registrationEnd", iso(reg.group(4) == null ? reg.group(1) : reg.group(4), reg.group(5), reg.group(6)));
        }
        Matcher fee = Pattern.compile("报名费[^。；]{0,30}?((?:全程|半程|马拉松)?[^。；]{0,20}?\\d{2,4}\\s*元(?:[^。；]{0,20}?\\d{2,4}\\s*元)?)").matcher(t);
        if (fee.find()) f.put("entryFee", fee.group(1).trim());
        Matcher sp = Pattern.compile("起点[:：]\\s*([^，。；]{2,40})").matcher(t);
        if (sp.find()) f.put("startPoint", sp.group(1).trim());
        Matcher fp = Pattern.compile("终点[:：]\\s*([^，。；]{2,40})").matcher(t);
        if (fp.find()) f.put("finishPoint", fp.group(1).trim());
        Matcher level = Pattern.compile("(?:田协|中国田径协会)[^。；]{0,20}?([ABC])类").matcher(t);
        if (level.find()) f.put("levelCaa", level.group(1));
        else {
            Matcher a = Pattern.compile("([ABC])类(?:标牌)?赛事").matcher(t);
            if (a.find()) f.put("levelCaa", a.group(1));
        }
        Matcher edition = Pattern.compile("第(\\d+)届").matcher(t);
        if (edition.find()) f.put("edition", "第" + edition.group(1) + "届");
        return f;
    }

    private static String iso(String y, String m, String d) {
        return String.format("%s-%02d-%02d", y, Integer.parseInt(m), Integer.parseInt(d));
    }

    static String htmlToText(String html) {
        return decode(html
            .replaceAll("(?is)<script.*?</script>", " ")
            .replaceAll("(?is)<style.*?</style>", " ")
            .replaceAll("(?s)<[^>]+>", " "));
    }
    private static String stripTags(String s) { return s.replaceAll("<[^>]+>", ""); }
    private static String decode(String s) {
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ");
    }
    private static boolean isHttp(String url) { return url != null && (url.startsWith("https://") || url.startsWith("http://")); }
    private static String originOf(String url) {
        try { URI u = URI.create(url); return u.getScheme() + "://" + u.getHost(); }
        catch (Exception e) { return url; }
    }

    /** SSRF 校验：仅公网 http/https，主机解析 IP 不得为私网/回环/链路本地/组播。 */
    static void assertPublicUrl(String url) throws Exception {
        URI uri = URI.create(url);
        if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))
            throw new IllegalArgumentException("仅支持 http/https");
        if (uri.getUserInfo() != null) throw new IllegalArgumentException("链接不合法");
        String host = uri.getHost();
        if (host == null || host.isBlank() || host.equalsIgnoreCase("localhost"))
            throw new IllegalArgumentException("链接不合法");
        for (InetAddress addr : InetAddress.getAllByName(host)) {
            if (addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress()
                    || addr.isMulticastAddress() || addr.isAnyLocalAddress())
                throw new IllegalArgumentException("不允许抓取内网地址");
        }
    }

    static final class HttpTransport implements Transport {
        private static final int MAX_BYTES = 1_500_000;
        private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

        @Override public String fetch(String url) throws Exception {
            String current = url;
            for (int hop = 0; hop <= 3; hop++) {
                assertPublicUrl(current);
                HttpRequest req = HttpRequest.newBuilder(URI.create(current))
                    .timeout(Duration.ofSeconds(7))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
                    .header("Accept-Language", "zh-CN,zh;q=0.9")
                    .GET().build();
                HttpResponse<byte[]> resp = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
                int status = resp.statusCode();
                if (status >= 300 && status < 400) {
                    String loc = resp.headers().firstValue("Location").orElse(null);
                    if (loc == null) return "";
                    current = URI.create(current).resolve(loc).toString();
                    continue;
                }
                if (status < 200 || status >= 300) return "";
                byte[] body = resp.body();
                int len = Math.min(body.length, MAX_BYTES);
                String charset = resp.headers().firstValue("Content-Type").orElse("");
                java.nio.charset.Charset cs = charset.toLowerCase().contains("gb")
                    ? java.nio.charset.Charset.forName("GB18030") : StandardCharsets.UTF_8;
                return new String(body, 0, len, cs);
            }
            return "";
        }
    }
}
