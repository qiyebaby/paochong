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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 联网检索补全：公开搜索页（Bing / DuckDuckGo）找候选，官方来源优先排序，
 * 抓取页面正文用规则解析可核实字段。查不到不编造，返回空字段+明确提示。
 * 防 SSRF：仅 http/https 公网地址（解析 IP 非私网/回环/链路本地），手动跟随重定向并逐跳校验，
 * 限响应大小与超时。结果只作预览，保存仍由管理员确认。
 */
@Service
public class RaceSearchService {
    private static final Logger log = LoggerFactory.getLogger(RaceSearchService.class);

    public record SearchInput(String name, String city, String province, Integer year) {}
    public record Source(String title, String url, String host, boolean official) {}
    /** 单个搜索引擎的诊断状态：成功/无相关结果/无结果/超时/连接失败/被拦截/验证码拦截/HTTP 错误。 */
    public record EngineStatus(String engine, String state, String detail) {}
    public record SearchResult(Map<String, String> fields, List<Source> sources, List<Source> candidates,
                               String message, String verifiedAt, List<EngineStatus> engines) {}
    record FetchResult(String body, int status, String error) {}

    /** HTTP 传输抽象：生产走 HttpClient，测试注入 mock 页面。 */
    interface Transport {
        String fetch(String url) throws Exception;
        default FetchResult fetchResult(String url) {
            try {
                String body = fetch(url);
                return new FetchResult(body == null ? "" : body, body == null || body.isBlank() ? 0 : 200, null);
            } catch (Exception e) {
                return new FetchResult("", 0, describeError(e));
            }
        }
    }

    static String describeError(Exception e) {
        String msg = e.getMessage() == null ? "" : e.getMessage();
        if (msg.length() > 80) msg = msg.substring(0, 80);
        return e.getClass().getSimpleName() + (msg.isBlank() ? "" : ": " + msg);
    }

    private final Transport transport;
    public RaceSearchService() { this.transport = new HttpTransport(); }
    RaceSearchService(Transport transport) { this.transport = transport; }

    private static final int MAX_PAGES = 8;
    private static final List<String> AGGREGATORS = List.of(
        "zuicool", "iranshao", "paobu", "marathonchina", "chinamarathon", "runningby", "bbs", "zhihu", "baidu.com", "sogou.com", "so.com", "wikipedia");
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
        String core = coreName(name);
        List<String> queries = List.of(
            year + " " + core + " 官方 报名 竞赛规程",
            year + " " + core,
            (city.isBlank() ? province : city) + " " + core + " " + year + " 组委会 报名",
            year + " " + core + " site:gov.cn",
            year + " " + core + " site:marathon.org.cn",
            year + " " + core + " 竞赛规程 起跑时间 关门时间");
        LinkedHashMap<String, Source> candidates = new LinkedHashMap<>();
        Map<String, EngineStatus> engineStatus = new LinkedHashMap<>();
        Set<String> hardFailed = new HashSet<>();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(ENGINES.size());
        try {
            for (String q : queries) {
                for (Source s : searchEngines(pool, q, core, city, year, engineStatus, hardFailed))
                    candidates.putIfAbsent(s.url(), s);
                if (candidates.size() >= 8 || (candidates.size() >= 3 && candidates.values().stream().anyMatch(Source::official))) break;
            }
        } finally { pool.shutdownNow(); }
        List<EngineStatus> engines = ENGINES.stream()
            .map(e -> engineStatus.getOrDefault(e.name(), new EngineStatus(e.name(), "未尝试", ""))).toList();
        log.info("赛事检索 {} {} 候选{} 引擎状态 {}", core, year, candidates.size(),
            engines.stream().map(e -> e.engine() + "=" + e.state()).toList());
        List<Source> ranked = candidates.values().stream()
            .sorted(Comparator.comparingInt((Source s) -> score(s, name, city)).reversed())
            .limit(MAX_PAGES).toList();
        Map<String, String> fields = new LinkedHashMap<>();
        List<Source> used = new ArrayList<>();
        int fetched = 0, relevantPages = 0;
        for (Source s : ranked) {
            String html = fetchWithRetry(s.url());
            if (html == null || html.isBlank()) continue;
            fetched++;
            String text = htmlToText(html);
            if (!relevant(text + " " + s.title(), name, city, year)) continue;
            relevantPages++;
            Map<String, String> parsed = parseFields(s.title() + " " + text, year, core, city, province);
            if (parsed.isEmpty()) continue;
            parsed.forEach(fields::putIfAbsent);
            used.add(s);
            // 不设字段数上限提前停：起跑/关门等常在后续规程页，截断会丢字段
        }
        if (!used.isEmpty()) {
            fields.putIfAbsent("sourceUrl", used.get(0).url());
            if (used.get(0).official()) fields.putIfAbsent("officialWebsite", originOf(used.get(0).url()));
        }
        List<Source> candList = candidates.values().stream()
            .sorted(Comparator.comparingInt((Source s) -> score(s, name, city)).reversed()).limit(10).toList();
        String message;
        if (!used.isEmpty())
            message = "已从 " + used.size() + " 个来源解析出 " + fields.size() + " 个字段并直接填入（全称已更新为官方全称、项目只含全马/半马等正式组别、规模只算正式组别），核对后保存";
        else if (candidates.isEmpty())
            message = "未检索到相关记录：搜索引擎未返回与「" + core + " " + year + "」相关的结果。各引擎状态："
                + engines.stream().map(e -> e.engine() + " " + e.state()
                    + (e.detail() == null || e.detail().isBlank() ? "" : "（" + e.detail() + "）"))
                    .collect(java.util.stream.Collectors.joining("；"))
                + "。若多为超时/拦截是网络问题，可稍后重试；若多为无相关结果请核对名称/年份，或手动填写";
        else if (fetched == 0)
            message = "找到 " + candidates.size() + " 个候选链接，但页面抓取全部失败（站点拦截/超时），可点下方候选链接手动打开核对后填写";
        else if (relevantPages == 0)
            message = "找到 " + candidates.size() + " 个候选链接并抓取 " + fetched + " 页，但内容与该赛事/年份不匹配，可点下方候选链接手动核对";
        else
            message = "找到相关页面 " + relevantPages + " 页，但未能解析出可核实字段，可点下方候选链接手动打开核对后填写（查不到的字段保持待官方确认）";
        return new SearchResult(fields, used, candList, message, LocalDate.now().toString(), engines);
    }

    /**
     * 多引擎并行兜底：国内网络下 DuckDuckGo 基本不可达、Bing 国际版结果差易拦截，
     * 故百度/搜狗/360 国内引擎优先，与 DDG lite/Bing/DDG html 并行，任一返回相关候选即可。
     * 每引擎状态（成功/无相关/超时/连接失败/被拦截/验证码）汇总返回前端并记日志，便于判断是网络还是名称问题；
     * 硬失败（超时/连接失败/拦截/验证码）的引擎后续查询词不再重试，省时也避免加重封禁。
     */
    private record Engine(String name, java.util.function.Function<String, String> url,
                          java.util.function.Function<String, List<Source>> parser) {}
    private record EngineOutcome(String engine, List<Source> relevant, EngineStatus status) {}

    private static final List<Engine> ENGINES = List.of(
        new Engine("百度", q -> "https://www.baidu.com/s?wd=" + q + "&rn=10", RaceSearchService::parseBaidu),
        new Engine("搜狗", q -> "https://www.sogou.com/web?query=" + q, RaceSearchService::parseSogou),
        new Engine("360搜索", q -> "https://www.so.com/s?q=" + q, RaceSearchService::parseSo360),
        new Engine("DuckDuckGo", q -> "https://lite.duckduckgo.com/lite/?q=" + q, RaceSearchService::parseDdgLite),
        new Engine("Bing", q -> "https://www.bing.com/search?q=" + q + "&count=10&mkt=zh-CN&cc=CN&setlang=zh-CN", RaceSearchService::parseBing),
        new Engine("DuckDuckGo(html)", q -> "https://html.duckduckgo.com/html/?q=" + q, RaceSearchService::parseDdg));

    private static final Set<String> HARD_FAIL = Set.of("超时", "连接失败", "被拦截", "验证码拦截");
    private static final List<String> CAPTCHA_HINTS = List.of(
        "验证码", "安全验证", "wappass", "antispider", "访问异常", "请输入验证码", "verifycode", "captcha", "人机验证", "网络不给力");

    private List<Source> searchEngines(java.util.concurrent.ExecutorService pool, String query, String core,
                                       String city, int year, Map<String, EngineStatus> status, Set<String> hardFailed) {
        String enc = URLEncoder.encode(query, StandardCharsets.UTF_8);
        List<java.util.concurrent.Future<EngineOutcome>> futures = new ArrayList<>();
        for (Engine e : ENGINES) {
            if (hardFailed.contains(e.name())) continue;
            futures.add(pool.submit(() -> runEngine(e, enc, core, city, year)));
        }
        LinkedHashMap<String, Source> out = new LinkedHashMap<>();
        for (var f : futures) {
            EngineOutcome o;
            try { o = f.get(15, java.util.concurrent.TimeUnit.SECONDS); }
            catch (Exception ex) { continue; }
            o.relevant().forEach(s -> out.putIfAbsent(s.url(), s));
            EngineStatus prev = status.get(o.engine());
            if (prev == null || !"成功".equals(prev.state()) || "成功".equals(o.status().state()))
                status.put(o.engine(), o.status());
            if (HARD_FAIL.contains(o.status().state())) hardFailed.add(o.engine());
            log.info("赛事检索引擎 {} 状态 {} {} 查询「{}」", o.engine(), o.status().state(), o.status().detail(), query);
        }
        return new ArrayList<>(out.values());
    }

    private EngineOutcome runEngine(Engine e, String encQuery, String core, String city, int year) {
        FetchResult r = transport.fetchResult(e.url().apply(encQuery));
        if (r.error() != null && !r.error().isBlank()) {
            String err = r.error();
            String state = err.contains("Timeout") || err.contains("timed out") ? "超时"
                : err.contains("Connect") || err.contains("UnknownHost") || err.contains("Unresolved") ? "连接失败" : "请求失败";
            return new EngineOutcome(e.name(), List.of(), new EngineStatus(e.name(), state, err));
        }
        String body = r.body() == null ? "" : r.body();
        if (r.status() == 403 || r.status() == 429 || r.status() == 202)
            return new EngineOutcome(e.name(), List.of(), new EngineStatus(e.name(), "被拦截", "HTTP " + r.status()));
        if (CAPTCHA_HINTS.stream().anyMatch(body::contains))
            return new EngineOutcome(e.name(), List.of(), new EngineStatus(e.name(), "验证码拦截",
                r.status() > 0 ? "HTTP " + r.status() : ""));
        if (r.status() >= 400)
            return new EngineOutcome(e.name(), List.of(), new EngineStatus(e.name(), "HTTP错误", "HTTP " + r.status()));
        List<Source> raw;
        try { raw = e.parser().apply(body); } catch (Exception ex) { raw = List.of(); }
        List<Source> relevant = raw.stream().filter(s -> titleRelevant(s, core, city, year)).toList();
        if (!relevant.isEmpty())
            return new EngineOutcome(e.name(), relevant,
                new EngineStatus(e.name(), "成功", "相关" + relevant.size() + "条"));
        if (raw.isEmpty())
            return new EngineOutcome(e.name(), List.of(), new EngineStatus(e.name(), "无结果",
                body.isBlank() ? "空响应" : "页面无可解析条目"));
        return new EngineOutcome(e.name(), List.of(),
            new EngineStatus(e.name(), "无相关结果", "返回" + raw.size() + "条均不相关"));
    }

    /** 百度结果：真实地址优先取容器 mu 属性，否则 h3 链接（baidu.com/link 跳转，抓取时跟随重定向）。 */
    static List<Source> parseBaidu(String html) {
        LinkedHashMap<String, Source> out = new LinkedHashMap<>();
        if (html == null) return List.of();
        Matcher mu = Pattern.compile("mu=\"([^\"]+)\"[^>]*>.*?<h3[^>]*>.*?<a[^>]+>(.*?)</a>", Pattern.DOTALL).matcher(html);
        while (mu.find() && out.size() < 10) {
            String url = decode(mu.group(1));
            String title = decode(stripTags(mu.group(2))).trim();
            if (isHttp(url) && !title.isBlank()) out.putIfAbsent(url, source(title, url));
        }
        Matcher h3 = Pattern.compile("<h3[^>]*>\\s*<a[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);
        while (h3.find() && out.size() < 10) {
            String url = decode(h3.group(1));
            String title = decode(stripTags(h3.group(2))).trim();
            if (isHttp(url) && !title.isBlank() && out.values().stream().noneMatch(s -> s.title().equals(title)))
                out.putIfAbsent(url, source(title, url));
        }
        return new ArrayList<>(out.values());
    }

    /** 搜狗结果：h3 链接多为 /link?url= 跳转（抓取跟随重定向），有 data-url 时用真实地址。 */
    static List<Source> parseSogou(String html) {
        return parseH3Links(html, "https://www.sogou.com", "data-url");
    }

    /** 360搜索结果：真实地址在 data-mdurl，否则 so.com/link 跳转。 */
    static List<Source> parseSo360(String html) {
        return parseH3Links(html, "https://www.so.com", "data-mdurl");
    }

    private static List<Source> parseH3Links(String html, String base, String realAttr) {
        LinkedHashMap<String, Source> out = new LinkedHashMap<>();
        if (html == null) return List.of();
        Matcher m = Pattern.compile("<h3[^>]*>\\s*<a\\s+([^>]+)>(.*?)</a>", Pattern.DOTALL).matcher(html);
        while (m.find() && out.size() < 10) {
            String attrs = m.group(1);
            String url = attr(attrs, realAttr);
            if (url == null || url.isBlank()) url = attr(attrs, "href");
            if (url == null) continue;
            url = decode(url.trim());
            if (url.startsWith("//")) url = "https:" + url;
            else if (url.startsWith("/")) url = base + url;
            String title = decode(stripTags(m.group(2))).trim();
            if (isHttp(url) && !title.isBlank()) out.putIfAbsent(url, source(title, url));
        }
        return new ArrayList<>(out.values());
    }

    private static String attr(String attrs, String name) {
        Matcher m = Pattern.compile(name + "=\"([^\"]+)\"").matcher(attrs);
        return m.find() ? m.group(1) : null;
    }

    private String fetchWithRetry(String url) {
        for (int i = 0; i < 2; i++) {
            try {
                String html = transport.fetch(url);
                if (html != null && !html.isBlank()) return html;
            } catch (Exception ignored) {}
        }
        return null;
    }

    static boolean titleRelevant(Source s, String core, String city, int year) {
        String title = s.title() == null ? "" : s.title();
        String tail = core.length() > 4 ? core.substring(core.length() - 4) : core;
        if (!tail.isBlank() && title.contains(tail)) return true;
        if (!core.isBlank() && title.contains(core)) return true;
        return title.contains(String.valueOf(year)) && title.contains("马拉松")
            && (city.isBlank() || title.contains(city) || s.url().contains("gov.cn"));
    }

    static List<Source> parseBing(String html) {
        List<Source> out = new ArrayList<>();
        if (html == null) return out;
        Matcher m = Pattern.compile("<li class=\"b_algo\".*?<h2[^>]*><a[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);
        while (m.find() && out.size() < 10) {
            String url = decodeBingUrl(decode(m.group(1)));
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

    /** DDG lite 结果链接：class=result-link，href 为 //duckduckgo.com/l/?uddg=<编码真实URL>。 */
    static List<Source> parseDdgLite(String html) {
        List<Source> out = new ArrayList<>();
        if (html == null) return out;
        Matcher m = Pattern.compile("<a[^>]+href=\"([^\"]*uddg=[^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);
        while (m.find() && out.size() < 10) {
            String url = decode(m.group(1));
            int uddg = url.indexOf("uddg=");
            String rest = url.substring(uddg + 5);
            int amp = rest.indexOf('&');
            url = java.net.URLDecoder.decode(amp >= 0 ? rest.substring(0, amp) : rest, StandardCharsets.UTF_8);
            String title = decode(stripTags(m.group(2))).trim();
            if (isHttp(url) && !title.isBlank()) out.add(source(title, url));
        }
        return out;
    }

    /** Bing 结果多为 /ck/a?...&u=a1<base64url真实URL> 跳转链接，解出真实地址。 */
    static String decodeBingUrl(String url) {
        if (url == null || !url.contains("/ck/a")) return url;
        Matcher m = Pattern.compile("[?&]u=([^&]+)").matcher(url);
        if (!m.find()) return url;
        String u = java.net.URLDecoder.decode(m.group(1), StandardCharsets.UTF_8);
        if (u.startsWith("a1")) u = u.substring(2);
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(u), StandardCharsets.UTF_8);
            return isHttp(decoded) ? decoded : url;
        } catch (Exception e) { return url; }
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
        if (s.host().contains("marathon.org.cn")) v += 45;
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
        return parseFields(text, year, "", "", "");
    }

    /**
     * 字段口径（Clark 2026-12-28）：
     * 全称检索后改为官方全称（填写名称只作检索词），简称保留核心名；
     * 项目只保留全程/半程马拉松及 10 公里等正式组别，欢乐跑/健康跑/亲子跑不写入；
     * 规模只算正式组别人数（如横琴 2025 总规模 20000 含欢乐跑 4000，规模写全马4000+半马12000=16000）。
     */
    static Map<String, String> parseFields(String text, int year, String core, String city, String province) {
        Map<String, String> f = new LinkedHashMap<>();
        String t = text.replaceAll("\\s+", " ");
        // 官方全称：年份 + 含核心名尾部的马拉松全称，取最长合理候选（如 2025横琴人寿横琴马拉松）
        String fullName = extractFullName(t, year, core);
        if (fullName != null) {
            f.put("name", fullName);
            String shortName = core == null ? "" : core.trim();
            if (!shortName.isBlank() && !fullName.equals(shortName)) f.put("shortName", shortName);
        }
        // 省份/城市/区县：页面「广东省珠海市」「广东省深圳市南山区」优先，缺则用检索填写值
        Matcher pc = Pattern.compile("([\\u4e00-\\u9fa5]{2,4}?)(?:省|自治区)([\\u4e00-\\u9fa5]{2,4}?)市(?:([\\u4e00-\\u9fa5]{2,4}?)区)?").matcher(t);
        if (pc.find()) {
            f.put("province", pc.group(1));
            f.put("city", pc.group(2));
            if (pc.group(3) != null) f.put("district", pc.group(3) + "区");
        } else {
            if (province != null && !province.isBlank()) f.put("province", province.replace("省", ""));
            if (city != null && !city.isBlank()) f.put("city", city.replace("市", ""));
        }
        // 比赛日期：优先带比赛语境的日期
        Matcher raceDate = Pattern.compile("(?:比赛时间|开赛时间|比赛日期|将于|定于)[^。；]{0,30}?(20\\d\\d)年(\\d{1,2})月(\\d{1,2})日").matcher(t);
        if (raceDate.find() && Integer.parseInt(raceDate.group(1)) == year)
            f.put("raceDate", iso(raceDate.group(1), raceDate.group(2), raceDate.group(3)));
        else {
            Matcher any = Pattern.compile("(20\\d\\d)年(\\d{1,2})月(\\d{1,2})日[^。；]{0,20}?(?:开赛|鸣枪|举行|开跑)").matcher(t);
            if (any.find() && Integer.parseInt(any.group(1)) == year)
                f.put("raceDate", iso(any.group(1), any.group(2), any.group(3)));
        }
        if (!f.containsKey("raceDate")) {
            Matcher noYear = Pattern.compile("(?<![\\d年月])(\\d{1,2})月(\\d{1,2})日[^。；]{0,16}?(?:开赛|鸣枪|举行|开跑|起跑)").matcher(t);
            if (noYear.find()) f.put("raceDate", iso(String.valueOf(year), noYear.group(1), noYear.group(2)));
            else {
                Matcher slash = Pattern.compile("(?:比赛时间|比赛日期|开赛)[^。；]{0,20}?(20\\d\\d)[-/](\\d{1,2})[-/](\\d{1,2})").matcher(t);
                if (slash.find() && Integer.parseInt(slash.group(1)) == year)
                    f.put("raceDate", iso(slash.group(1), slash.group(2), slash.group(3)));
            }
        }
        String startTime = parseStartTime(t);
        if (startTime != null) f.put("startTime", startTime);
        // 项目：只正式组别，欢乐跑/健康跑/亲子跑/5公里不写入
        List<String> events = new ArrayList<>();
        if (t.contains("全程马拉松") || t.contains("马拉松（42") || t.contains("马拉松(42") || t.contains("全马")) events.add("全程马拉松");
        if (t.contains("半程马拉松") || t.contains("半马")) events.add("半程马拉松");
        if (t.contains("10公里") || t.contains("十公里")) events.add("10公里");
        if (!events.isEmpty()) f.put("events", String.join("、", events));
        // 规模：正式组别人数相加优先；只有总规模时减去欢乐跑等非正式组别人数
        Integer scale = parseScale(t);
        if (scale != null) f.put("scale", String.valueOf(scale));
        // 报名（预报名）区间
        String[] reg = dateRange(t, year, "(?:预报名|报名)(?:时间)?");
        if (reg == null) reg = dateRange(t, year, "报名[^。；]{0,16}?(?:启动|开始|开启)");
        if (reg != null) { f.put("registrationStart", reg[0]); f.put("registrationEnd", reg[1]); }
        // 抽签/缴费：抽签缴费区间起=抽签日、止=缴费截止；单独抽签结果公布日、缴费截止日
        String[] lotteryPay = dateRange(t, year, "(?:抽签缴费|中签缴费|缴费)(?:时间)?");
        if (lotteryPay != null) { f.put("lotteryDate", lotteryPay[0]); f.put("paymentDeadline", lotteryPay[1]); }
        if (!f.containsKey("lotteryDate")) {
            Matcher lot = Pattern.compile("抽签(?:结果)?[^。；]{0,20}?(?:(20\\d\\d)年)?(\\d{1,2})月(\\d{1,2})日[^。；]{0,12}?(?:公布|揭晓)").matcher(t);
            if (lot.find()) f.put("lotteryDate", iso(lot.group(1) == null ? String.valueOf(year) : lot.group(1), lot.group(2), lot.group(3)));
        }
        if (!f.containsKey("paymentDeadline")) {
            Matcher pay = Pattern.compile("缴费[^。；]{0,20}?(?:截止|至|到)[^。；]{0,10}?(?:(20\\d\\d)年)?(\\d{1,2})月(\\d{1,2})日").matcher(t);
            if (pay.find()) f.put("paymentDeadline", iso(pay.group(1) == null ? String.valueOf(year) : pay.group(1), pay.group(2), pay.group(3)));
        }
        // 报名费：只全马/半马，剔除欢乐跑费用段
        String fee = parseFee(t);
        if (fee != null) f.put("entryFee", fee);
        // 起点/终点：起终点合写、分别标注、路线串（起点）…（终点）等形态
        String[] points = parsePoints(t);
        if (points[0] != null) f.put("startPoint", points[0]);
        if (points[1] != null) f.put("finishPoint", points[1]);
        // 组委会官网：正文 marathon 域名优先
        Matcher site = Pattern.compile("(?:官网|官方网站|组委会官网)[^。；]{0,30}?((?:https?://)?(?:www\\.)?[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)+)").matcher(t);
        if (site.find()) f.put("officialWebsite", normalizeSite(site.group(1)));
        else {
            Matcher dom = Pattern.compile("((?:www\\.)?[a-zA-Z0-9-]*marathon[a-zA-Z0-9-]*\\.(?:com|cn|com\\.cn|org\\.cn))").matcher(t);
            if (dom.find()) f.put("officialWebsite", normalizeSite(dom.group(1)));
        }
        Matcher regUrl = Pattern.compile("(?:报名链接|报名入口|报名网址)[:：]?\\s*(https?://[^\\s，。；）)]+)").matcher(t);
        if (regUrl.find()) f.put("registrationUrl", regUrl.group(1));
        Matcher routeMap = Pattern.compile("(?:路线图|赛道图)[^。；]{0,20}?(https?://[^\\s，。；）)]+\\.(?:jpg|jpeg|png|webp))").matcher(t);
        if (routeMap.find()) f.put("routeMapUrl", routeMap.group(1));
        Matcher level = Pattern.compile("(?:田协|中国田径协会)[^。；]{0,20}?([ABC])类").matcher(t);
        if (level.find()) f.put("levelCaa", level.group(1));
        else {
            Matcher a = Pattern.compile("([ABC])类(?:标牌)?赛事").matcher(t);
            if (a.find()) f.put("levelCaa", a.group(1));
        }
        Matcher wa = Pattern.compile("(?:世界田联|世界田径|WA)[^。；]{0,16}?(金标|精英标|标牌)").matcher(t);
        if (wa.find()) f.put("levelWa", wa.group(1));
        // 关门时间
        String cutoff = parseCutoff(t, events);
        if (cutoff != null) f.put("cutoffTime", cutoff);
        Matcher gain = Pattern.compile("(?:累计爬升|总爬升)[^。；]{0,12}?(\\d+(?:\\s*-\\s*\\d+)?\\s*(?:m|米))").matcher(t);
        if (gain.find()) f.put("elevationGain", gain.group(1).replaceAll("\\s+", " "));
        // 赛道介绍：比赛路线/赛道描述句（截断防整页塞入）
        Matcher intro = Pattern.compile("(?:比赛路线|赛道介绍|路线描述)[:：]\\s*([^。]{10,280})。").matcher(t);
        if (intro.find()) f.put("courseIntro", intro.group(1).trim());
        Matcher edition = Pattern.compile("第(\\d+)届").matcher(t);
        if (edition.find()) f.put("edition", "第" + edition.group(1) + "届");
        return f;
    }


    /** 起跑时间：发令/第一枪/比赛时间带日期/上午7:30/7时30分发令 等写法。 */
    private static String parseStartTime(String t) {
        String[] patterns = {
            "(?:第一枪|发令时间|起跑时间|鸣枪时间|开赛时间)[^。；]{0,16}?(\\d{1,2})[:：](\\d{2})",
            "(?:比赛时间|比赛日期|开赛)[^。；]{0,40}?(?:上午|早上)?\\s*(\\d{1,2})[:：](\\d{2})",
            "(\\d{1,2})月(\\d{1,2})日[^。；]{0,20}?(?:上午|早上)?\\s*(\\d{1,2})[:：](\\d{2})[^。；]{0,10}?(?:发令|鸣枪|起跑|开跑)",
            "(?:上午|早上)\\s*(\\d{1,2})[:：](\\d{2})[^。；]{0,10}?(?:发令|鸣枪|起跑|开跑)",
            "(\\d{1,2})时(\\d{2})分[^。；]{0,8}?(?:发令|鸣枪|起跑|开跑)",
            "(?:发令|起跑|鸣枪)[^。；]{0,10}?(\\d{1,2})时(\\d{2})分",
        };
        for (String pat : patterns) {
            Matcher m = Pattern.compile(pat).matcher(t);
            if (m.find()) {
                int h = Integer.parseInt(m.group(m.groupCount() - 1));
                int min = Integer.parseInt(m.group(m.groupCount()));
                if (h >= 4 && h <= 12 && min < 60) return String.format("%02d:%02d", h, min);
            }
        }
        return null;
    }

    /**
     * 关门时间按组别存（全马6小时、半马3小时）：
     * 关门表「半程马拉松 21.0975公里 3小时、马拉松 42.195公里 6小时」；
     * 「关门时间为分枪发令后6小时15分/3小时15分」大者全马小者半马；
     * 「半程马拉松关门时间为分枪发令后3小时10分，第二枪关门北京时间11:00」取时长不取钟点；
     * 分段关门表取终点行，不取 5 公里等中间行。
     */
    private static String parseCutoff(String t, List<String> events) {
        String full = null, half = null;
        // 分枪发令后双值优先（避免组别表正则把全马时长误采为半马）
        Matcher pairFirst = Pattern.compile("关门[^。；]{0,20}?(?:分枪发令后|发令后)\\s*(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?\\s*[/、]\\s*(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
        if (pairFirst.find()) {
            String a = dur(pairFirst.group(1), pairFirst.group(2)), b = dur(pairFirst.group(3), pairFirst.group(4));
            int am = minutes(pairFirst.group(1), pairFirst.group(2)), bm = minutes(pairFirst.group(3), pairFirst.group(4));
            if (events.contains("全程马拉松") && events.contains("半程马拉松"))
                return "全马" + (am >= bm ? a : b) + "、半马" + (am >= bm ? b : a);
            if (events.contains("半程马拉松") && !events.contains("全程马拉松")) return "半马" + (am <= bm ? a : b);
            return "全马" + (am >= bm ? a : b);
        }
        // 组别关门表/标注
        Matcher halfM = Pattern.compile("半程马拉松\\s*(?:21\\.0975\\s*公里)?\\s*[:：]?\\s*(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?"
            + "|半程马拉松关门[^。；]{0,16}?(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
        if (halfM.find()) half = dur(halfM.group(1) != null ? halfM.group(1) : halfM.group(3),
                                     halfM.group(1) != null ? halfM.group(2) : halfM.group(4));
        Matcher fullM = Pattern.compile("(?:全程马拉松|(?<!半程)马拉松)\\s*(?:42\\.195\\s*公里)?\\s*[:：]?\\s*(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?"
            + "|全程马拉松关门[^。；]{0,16}?(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
        if (fullM.find()) {
            String ctx = t.substring(Math.max(0, fullM.start() - 30), Math.min(t.length(), fullM.end() + 10));
            if (ctx.contains("关门") || ctx.contains("42.195"))
                full = dur(fullM.group(1) != null ? fullM.group(1) : fullM.group(3),
                           fullM.group(1) != null ? fullM.group(2) : fullM.group(4));
        }
        // 分枪发令后 X小时Y分/Z小时W分
        if (full == null && half == null) {
            Matcher pair = Pattern.compile("关门[^。；]{0,20}?(?:分枪发令后|发令后)?\\s*(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?\\s*[/、]\\s*(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
            if (pair.find()) {
                String a = dur(pair.group(1), pair.group(2)), b = dur(pair.group(3), pair.group(4));
                int am = minutes(pair.group(1), pair.group(2)), bm = minutes(pair.group(3), pair.group(4));
                if (events.contains("全程马拉松") && events.contains("半程马拉松")) {
                    full = am >= bm ? a : b; half = am >= bm ? b : a;
                } else if (events.contains("半程马拉松")) half = am <= bm ? a : b;
                else full = am >= bm ? a : b;
            }
        }
        // 分段关门表优先于单值（取终点行）
        if (full == null && half == null && t.contains("分段关门")) {
            Matcher segFirst = Pattern.compile("分段关门[^。]{0,200}?终点[^。；]{0,16}?(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
            if (segFirst.find()) {
                String v = dur(segFirst.group(1), segFirst.group(2));
                if (events.contains("半程马拉松") && !events.contains("全程马拉松")) return "半马" + v;
                return "全马" + v;
            }
        }
        // 单值关门时长
        if (full == null && half == null) {
            Matcher single = Pattern.compile("关门(?:时间)?(?:为)?[^。；]{0,20}?(?:分枪发令后|发令后)?\\s*(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
            if (single.find()) {
                String v = dur(single.group(1), single.group(2));
                if (events.contains("半程马拉松") && !events.contains("全程马拉松")) half = v;
                else if (events.contains("全程马拉松") && !events.contains("半程马拉松")) full = v;
                else return v;
            }
        }
        // 分段关门表：取终点行时长，不取 5 公里等中间行
        if (full == null && half == null) {
            Matcher seg = Pattern.compile("(?:分段)?关门[^。]{0,160}?终点[^。；]{0,16}?(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
            if (seg.find()) {
                String v = dur(seg.group(1), seg.group(2));
                if (events.contains("半程马拉松") && !events.contains("全程马拉松")) half = v; else full = v;
            }
        }
        if (full == null && half == null) return null;
        List<String> parts = new ArrayList<>();
        if (full != null) parts.add("全马" + full);
        if (half != null) parts.add("半马" + half);
        return String.join("、", parts);
    }

    private static String dur(String h, String m) {
        int min = m == null ? 0 : Integer.parseInt(m);
        return h + "小时" + (min > 0 ? min + "分" : "");
    }
    private static int minutes(String h, String m) {
        return Integer.parseInt(h) * 60 + (m == null ? 0 : Integer.parseInt(m));
    }

    /** 官方全称候选：年份开头、含核心名尾部、以马拉松结尾；取最长合理者，剔除规程/报名等后缀词。 */
    private static String extractFullName(String t, int year, String core) {
        String tail = core == null ? "" : core.trim();
        if (tail.length() > 6) tail = tail.substring(tail.length() - 6);
        Matcher m = Pattern.compile("(" + year + "[\\u4e00-\\u9fa5A-Za-z0-9·]{2,24}?马拉松)").matcher(t);
        String best = null;
        while (m.find()) {
            String cand = m.group(1);
            if (cand.contains("竞赛") || cand.contains("报名") || cand.contains("官方")) continue;
            if (!tail.isBlank() && !cand.contains(tail) && !cand.contains("马拉松")) continue;
            if (best == null || cand.length() > best.length()) best = cand;
        }
        if (best != null && best.length() <= 30) return best;
        // 无年份写法：冠名+核心名，补年份
        if (core != null && !core.isBlank()) {
            Matcher m2 = Pattern.compile("([\\u4e00-\\u9fa5]{2,12}?" + Pattern.quote(core.trim()) + ")").matcher(t);
            String best2 = null;
            while (m2.find()) {
                String cand = m2.group(1);
                if (cand.contains("报名") || cand.contains("竞赛")) continue;
                if (best2 == null || cand.length() > best2.length()) best2 = cand;
            }
            if (best2 != null && best2.length() > core.trim().length()) return year + best2;
        }
        return null;
    }

    /** 规模只算正式组别：分项人数相加 > 总规模减欢乐跑 > 总规模。 */
    private static Integer parseScale(String t) {
        int sum = 0; boolean any = false;
        for (String label : List.of("全程马拉松", "半程马拉松", "10公里")) {
            Matcher m = Pattern.compile(Pattern.quote(label) + "(?:项目|组别)?(?:[（(][^）)]{0,16}[）)])?\\s*[:：]?\\s*([\\d,]{3,7})\\s*(?:人|名)").matcher(t);
            if (m.find()) { sum += Integer.parseInt(m.group(1).replace(",", "")); any = true; }
        }
        if (!t.contains("全程马拉松") || sum < 20000) { // 「马拉松项目4000人」无全程字样时补全马人数
            Matcher m = Pattern.compile("(?<!半程)(?<!全程)马拉松项目\\s*([\\d,]{3,7})\\s*(?:人|名)").matcher(t);
            if (m.find() && !t.contains("全程马拉松项目")) { sum += Integer.parseInt(m.group(1).replace(",", "")); any = true; }
        }
        if (any && sum > 0) return sum;
        Integer total = null;
        Matcher scale = Pattern.compile("(?:规模|参赛人数|名额)[^。；]{0,20}?([\\d,]{3,7})\\s*(?:人|名)").matcher(t);
        if (scale.find()) total = Integer.parseInt(scale.group(1).replace(",", ""));
        if (total == null) {
            Matcher wan = Pattern.compile("(?:规模|参赛人数|名额)[^。；]{0,20}?(\\d+(?:\\.\\d+)?)\\s*万\\s*(?:人|名)").matcher(t);
            if (wan.find()) total = (int) Math.round(Double.parseDouble(wan.group(1)) * 10000);
        }
        if (total == null) return null;
        Matcher fun = Pattern.compile("(?:欢乐跑|健康跑|亲子跑)(?:项目)?(?:[（(][^）)]{0,16}[）)])?\\s*[:：]?\\s*([\\d,]{3,7})\\s*(?:人|名)").matcher(t);
        if (fun.find()) {
            int funN = Integer.parseInt(fun.group(1).replace(",", ""));
            if (funN > 0 && funN < total) return total - funN;
        }
        return total;
    }

    /** 日期区间：标签后 年月日（可无年/带时分）至 年月日。 */
    private static String[] dateRange(String t, int year, String labelRegex) {
        Matcher m = Pattern.compile(labelRegex + "[^。；]{0,24}?(?:(20\\d\\d)年)?(\\d{1,2})月(\\d{1,2})日(?:\\s*\\d{1,2}[:：]\\d{2})?[^。；]{0,24}?(?:至|到|—|-|~)\\s*(?:(20\\d\\d)年)?(\\d{1,2})月(\\d{1,2})日").matcher(t);
        if (!m.find()) return null;
        String y1 = m.group(1) == null ? String.valueOf(year) : m.group(1);
        String y2 = m.group(4) == null ? y1 : m.group(4);
        return new String[]{iso(y1, m.group(2), m.group(3)), iso(y2, m.group(5), m.group(6))};
    }

    private static String parseFee(String t) {
        Matcher m = Pattern.compile("报名费用?[:：]?\\s*([^。；]{0,80}?\\d{2,4}\\s*元(?:/人)?(?:[^。；]{0,40}?\\d{2,4}\\s*元(?:/人)?)*)").matcher(t);
        if (!m.find()) return null;
        String raw = m.group(1).trim();
        // 剔除欢乐跑/健康跑/亲子跑费用段
        raw = raw.replaceAll("[、,，]?\\s*(?:欢乐跑|健康跑|亲子跑)[^、,，]*?\\d{2,4}\\s*元(?:/人)?", "");
        raw = raw.replaceAll("^[、,，\\s]+|[、,，\\s]+$", "");
        return raw.isBlank() ? null : raw;
    }

    /**
     * 起点/终点拆分：起终点合写同值；分别标注取标签后至分隔符；
     * 路线串 X（起点）-…-Y（终点）取括号前最后一段，不把中间路线点塞进终点。
     */
    private static String[] parsePoints(String t) {
        String start = null, finish = null;
        Matcher both = Pattern.compile("(?:比赛)?起终点(?:均)?(?:为|设在|位于)?[:：]?\\s*([^，。；]{2,40})").matcher(t);
        if (both.find()) { start = cleanPoint(both.group(1)); finish = start; }
        if (start == null) {
            Matcher sp = Pattern.compile("起点(?:为|设在|位于)?[:：]\\s*([^，。；]{2,40})").matcher(t);
            if (sp.find()) start = cleanPoint(sp.group(1));
        }
        if (finish == null) {
            Matcher fp = Pattern.compile("终点(?:为|设在|位于)?[:：]\\s*([^，。；]{2,40})").matcher(t);
            if (fp.find()) finish = cleanPoint(fp.group(1));
        }
        if (start == null) {
            Matcher sp2 = Pattern.compile("([^。；]{2,60}?)\\s*[（(]起点[）)]").matcher(t);
            if (sp2.find()) start = cleanPoint(lastRouteSegment(sp2.group(1)));
            else {
                Matcher sp3 = Pattern.compile("在([^，。；]{2,30}?)(?:鸣枪|开跑|起跑|出发)").matcher(t);
                if (sp3.find()) start = cleanPoint(sp3.group(1));
            }
        }
        if (finish == null) {
            Matcher fp2 = Pattern.compile("([^。；]{2,120}?)\\s*[（(]终点[）)]").matcher(t);
            if (fp2.find()) finish = cleanPoint(lastRouteSegment(fp2.group(1)));
        }
        return new String[]{start, finish};
    }

    private static String lastRouteSegment(String s) {
        String[] parts = s.split("[-—–→>]");
        String last = parts[parts.length - 1];
        int colon = Math.max(last.lastIndexOf('：'), last.lastIndexOf(':'));
        if (colon >= 0) last = last.substring(colon + 1);
        return last;
    }

    private static String cleanPoint(String s) {
        if (s == null) return null;
        String v = s.trim()
            .replaceAll("(?:报名|比赛时间|比赛项目|项目及|规模|关门时间).*$", "")
            .replaceAll("[（(](?:东行|西行|南行|北行)[）)]", "")
            .replaceAll("^[\\s:：、,，-]+|[\\s:：、,，-]+$", "")
            .trim();
        return v.length() < 2 || v.length() > 40 ? null : v;
    }

    private static String normalizeSite(String site) {
        String v = site.trim().replaceAll("[）)。，,；;]+$", "");
        return v.startsWith("http") ? v : "https://" + v;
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
            return fetchResult(url).body();
        }

        @Override public FetchResult fetchResult(String url) {
            String current = url;
            try {
                for (int hop = 0; hop <= 4; hop++) {
                    assertPublicUrl(current);
                    var builder = HttpRequest.newBuilder(URI.create(current))
                        .timeout(Duration.ofSeconds(7))
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "zh-CN,zh;q=0.9");
                    String referer = refererOf(current);
                    if (referer != null) builder.header("Referer", referer);
                    HttpResponse<byte[]> resp = client.send(builder.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
                    int status = resp.statusCode();
                    if (status >= 300 && status < 400) {
                        String loc = resp.headers().firstValue("Location").orElse(null);
                        if (loc == null || loc.isBlank())
                            return new FetchResult("", status, "重定向无地址");
                        current = URI.create(current).resolve(loc).toString();
                        continue;
                    }
                    byte[] body = resp.body() == null ? new byte[0] : resp.body();
                    int len = Math.min(body.length, MAX_BYTES);
                    String contentType = resp.headers().firstValue("Content-Type").orElse("");
                    return new FetchResult(new String(body, 0, len, charsetOf(contentType, body, len)), status, null);
                }
                return new FetchResult("", 0, "重定向次数过多");
            } catch (Exception e) {
                return new FetchResult("", 0, describeError(e));
            }
        }

        /** 国内搜索站对无 Referer 请求更易拦截：按站点带自家首页 Referer，其余不带。 */
        private static String refererOf(String url) {
            String host = "";
            try { host = URI.create(url).getHost(); } catch (Exception ignored) {}
            if (host == null) return null;
            if (host.contains("baidu.com")) return "https://www.baidu.com/";
            if (host.contains("sogou.com")) return "https://www.sogou.com/";
            if (host.contains("so.com")) return "https://www.so.com/";
            if (host.contains("bing.com")) return "https://www.bing.com/";
            if (host.contains("duckduckgo.com")) return "https://duckduckgo.com/";
            return null;
        }

        /** 编码适配：Content-Type 优先，缺失时嗅探页面 meta charset（国内政府/搜索页常见 GBK/GB2312）。 */
        static java.nio.charset.Charset charsetOf(String contentType, byte[] body, int len) {
            String ct = contentType == null ? "" : contentType.toLowerCase();
            if (ct.contains("gb")) return java.nio.charset.Charset.forName("GB18030");
            if (ct.contains("charset=")) return StandardCharsets.UTF_8;
            String head = new String(body, 0, Math.min(len, 2048), StandardCharsets.US_ASCII).toLowerCase();
            if (head.contains("charset=gb") || head.contains("charset=\"gb") || head.contains("charset='gb"))
                return java.nio.charset.Charset.forName("GB18030");
            return StandardCharsets.UTF_8;
        }
    }
}
