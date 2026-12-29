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

    /** anchorDate：检索检查已有赛事的比赛日期锚点（只取同日期候选）；knownRaceDates：同系列已有记录日期（同年多场消歧优先接近/同月份）。 */
    public record SearchInput(String name, String city, String province, Integer year,
                              String anchorDate, List<String> knownRaceDates) {
        public SearchInput(String name, String city, String province, Integer year) {
            this(name, city, province, year, null, null);
        }
    }
    /** snippet：搜索引擎结果摘要文本（标题+摘要本身常含报名期/规模分项，作为低权重字段来源）。 */
    public record Source(String title, String url, String host, boolean official, String snippet) {
        public Source(String title, String url, String host, boolean official) {
            this(title, url, host, official, "");
        }
    }
    /** 单个搜索引擎的诊断状态：成功/无相关结果/无结果/超时/连接失败/被拦截/验证码拦截/HTTP 错误。 */
    public record EngineStatus(String engine, String state, String detail) {}
    public record SearchResult(Map<String, String> fields, List<Source> sources, List<Source> candidates,
                               String message, String verifiedAt, List<EngineStatus> engines, String note) {}
    record FetchResult(String body, int status, String error) {}
    /** 单页解析结果：来源、合并权重、字段、规模分项（跨页拼分项用）。 */
    private record PageFields(Source source, int weight, Map<String, String> fields,
                              Map<String, Integer> scaleParts) {}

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
        "zuicool", "iranshao", "paobu", "marathonchina", "chinamarathon", "runningby", "bbs", "zhihu", "baidu.com", "sogou.com", "so.com", "wikipedia",
        "changshi", "bendibao", "sohu.com", "163.com", "qq.com", "sina", "toutiao", "baijiahao", "ifeng.com", "kuaibao");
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
        // 规程页优先：报名费/关门/级别多在组委会官网竞赛规程页，查询变体直指官网规程/报名须知
        List<String> queries = new ArrayList<>(List.of(
            year + " " + core + " 官方 竞赛规程 报名费 关门时间",
            year + " " + core + " 组委会官网 规程",
            year + " " + core + " 报名须知 报名时间 报名费",
            year + " " + core,
            (city.isBlank() ? province : city) + " " + core + " " + year + " 组委会 报名",
            year + " " + core + " site:gov.cn",
            year + " " + core + " site:marathon.org.cn",
            year + " " + core + " 竞赛规程 起跑时间 关门时间",
            core + " 官网 竞赛规程 报名须知",
            core + " 百度百科 届次 规模"));
        LinkedHashMap<String, Source> candidates = new LinkedHashMap<>();
        Map<String, EngineStatus> engineStatus = new LinkedHashMap<>();
        Set<String> hardFailed = new HashSet<>();
        Set<String> siteQueriesAdded = new HashSet<>();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(ENGINES.size());
        try {
            for (int qi = 0; qi < queries.size(); qi++) {
                String q = queries.get(qi);
                for (Source s : searchEngines(pool, q, core, city, year, engineStatus, hardFailed))
                    candidates.putIfAbsent(s.url(), s);
                // 发现组委会官网域名后追加 site: 定向查询（规程/报名页常不被通用查询收录）
                for (Source s : candidates.values()) {
                    if (isVerifiedSource(s) && s.host().contains("marathon")
                            && siteQueriesAdded.add(s.host()))
                        queries.add(qi + 1, year + " " + core + " site:" + s.host() + " 规程 报名");
                }
                // 不因候选够数就提前停：须已有官方/规程候选，否则报名费/关门等规程字段查不到（2025横琴实测）；
                // 可用引擎少（成功≤2，如仅百度+360）时更不能停，继续换查询变体重试补候选
                boolean hasOfficialRule = candidates.values().stream().anyMatch(s -> s.official()
                    && (s.title().contains("规程") || s.title().contains("报名") || s.host().contains("marathon")));
                long okEngines = engineStatus.values().stream().filter(e -> "成功".equals(e.state())).count();
                if (candidates.size() >= 8 && hasOfficialRule && okEngines >= 3) break;
                if (candidates.size() >= 20 && hasOfficialRule) break;
            }
        } finally { pool.shutdownNow(); }
        List<EngineStatus> engines = ENGINES.stream()
            .map(e -> engineStatus.getOrDefault(e.name(), new EngineStatus(e.name(), "未尝试", ""))).toList();
        log.info("赛事检索 {} {} 候选{} 引擎状态 {}", core, year, candidates.size(),
            engines.stream().map(e -> e.engine() + "=" + e.state()).toList());
        List<Source> ranked = candidates.values().stream()
            .sorted(Comparator.comparingInt((Source s) -> score(s, name, city)).reversed())
            .limit(MAX_PAGES).toList();
        // 同年多场消歧：先逐页解析并按比赛日期分组，字段不得跨场次混选。
        // 2025 横琴一年两场（3月上一届延期、12月当年届），旧逻辑按权重混选会把3月日期/规模与12月报名拼在一起。
        List<PageFields> pages = new ArrayList<>();
        Map<String, String> fetchedHtml = new LinkedHashMap<>();
        int fetched = 0, relevantPages = 0;
        for (Source s : ranked) {
            String html = fetchWithRetry(s.url());
            if (html == null || html.isBlank()) continue;
            fetched++;
            fetchedHtml.put(s.url(), html);
            String text = htmlToText(html);
            if (!relevant(text + " " + s.title(), name, city, year, s)) continue;
            relevantPages++;
            Map<String, String> parsed = parseFields(s.title() + " " + text, year, core, city, province);
            if (parsed.isEmpty()) continue;
            pages.add(new PageFields(s, sourceWeight(s), parsed,
                parseScaleParts(normalizeText(s.title() + " " + text))));
            // 不设字段数上限提前停：起跑/关门等常在后续规程页，截断会丢字段
        }
        // 官网直抓深挖：报名期/费用/关门/规模分项/级别多在组委会官网规程与报名须知页，
        // 搜索引擎未收录时从官网首页站内链接发现；政府公告页同理深挖站内报名/规程链接。
        int[] deep = deepFetchOfficial(pages, fetchedHtml, candidates, name, core, city, province, year);
        fetched += deep[0]; relevantPages += deep[1];
        // 搜索引擎摘要也是字段来源：百度等摘要本身常含报名期/规模分项/费用，
        // 候选页抓不到或正文缺字段时摘要补位；权重封顶低于正文，官方页正文优先覆盖。
        for (Source s : candidates.values()) {
            if (s.snippet() == null || s.snippet().length() < 20) continue;
            String text = s.title() + " " + s.snippet();
            if (!relevant(text, name, city, year, s)
                    && !(text.contains(core) && text.contains(String.valueOf(year)))) continue;
            Map<String, String> parsed = parseFields(text, year, core, city, province);
            if (parsed.isEmpty()) continue;
            pages.add(new PageFields(s, Math.min(sourceWeight(s), 45), parsed,
                parseScaleParts(normalizeText(text))));
        }
        LocalDate anchor = parseIso(in.anchorDate());
        List<LocalDate> known = in.knownRaceDates() == null ? List.of()
            : in.knownRaceDates().stream().map(RaceSearchService::parseIso).filter(Objects::nonNull).toList();
        TreeSet<LocalDate> distinctDates = new TreeSet<>();
        pages.forEach(pg -> { LocalDate d = parseIso(pg.fields().get("raceDate")); if (d != null) distinctDates.add(d); });
        LocalDate targetDate = chooseTargetDate(distinctDates, anchor, known);
        String note = "";
        if (distinctDates.size() > 1 && targetDate != null)
            note = "检测到同年多场（" + distinctDates.stream().map(LocalDate::toString)
                .collect(java.util.stream.Collectors.joining("、")) + "），已选取 " + targetDate
                + (anchor != null ? "（与已有比赛日期一致）" : "（优先同系列已有记录接近/同月份，无则取最晚当年届）")
                + " 的数据，未混入其他场次";
        Map<String, String> fields = new LinkedHashMap<>();
        Map<String, Integer> fieldWeight = new HashMap<>();
        List<Source> used = new ArrayList<>();
        // 无日期页（官网规程页常已更新为下一届、年份不符解析不出日期）只补空缺，
        // 且多场消歧时不补报名/规模等场次敏感字段，避免串场；关门/报名费/级别等规程字段可补。
        Set<String> sessionSensitive = Set.of("raceDate", "startTime", "scale",
            "registrationStart", "registrationEnd", "lotteryDate", "paymentDeadline", "edition");
        for (boolean datedPass : new boolean[]{false, true}) {
            for (PageFields pg : pages) {
                LocalDate d = parseIso(pg.fields().get("raceDate"));
                boolean dated = d != null;
                if (dated != datedPass) continue;
                if (dated && targetDate != null && !d.equals(targetDate)) continue;
                boolean contributed = false;
                for (var e : pg.fields().entrySet()) {
                    if (!dated && distinctDates.size() > 1 && sessionSensitive.contains(e.getKey())) continue;
                    int w = dated ? pg.weight() : Math.min(pg.weight(), 40);
                    // 全称取最长官方全称（含「保险」等冠名全称），不按来源权重选短名
                    if (e.getKey().equals("name")) {
                        String cur = fields.get("name");
                        if (cur == null || e.getValue().length() > cur.length()) {
                            fields.put("name", e.getValue()); fieldWeight.put("name", w); contributed = true;
                        }
                        continue;
                    }
                    if (w > fieldWeight.getOrDefault(e.getKey(), -1)) {
                        fields.put(e.getKey(), e.getValue()); fieldWeight.put(e.getKey(), w); contributed = true;
                    }
                }
                if (contributed && !used.contains(pg.source())) used.add(pg.source());
            }
        }
        if (targetDate != null) fields.put("raceDate", targetDate.toString());
        // 规模跨页拼分项：一页只有全马4000、另一页只有半马12000时相加为16000；
        // 只拼到单个分项不填（4000不是总规模，填了误导），留空并在提示中说明。
        if (!fields.containsKey("scale") && !used.isEmpty()) {
            Map<String, Integer> parts = new LinkedHashMap<>();
            for (PageFields pg : pages) {
                LocalDate d = parseIso(pg.fields().get("raceDate"));
                if (d != null && targetDate != null && !d.equals(targetDate)) continue;
                if (d == null && distinctDates.size() > 1) continue; // 无日期页分项可能串场
                pg.scaleParts().forEach(parts::putIfAbsent);
            }
            List<String> ev = fields.getOrDefault("events", "").isBlank() ? List.of()
                : List.of(fields.get("events").split("、"));
            boolean completeParts = !ev.isEmpty() && parts.keySet().containsAll(
                ev.stream().filter(e -> !e.equals("10公里")).toList()) && parts.size() >= 2;
            if (completeParts)
                fields.put("scale", String.valueOf(parts.values().stream().mapToInt(Integer::intValue).sum()));
            else if (!parts.isEmpty())
                note = (note.isBlank() ? "" : note + "；")
                    + "规模只查到分项（" + parts.entrySet().stream()
                        .map(e -> e.getKey() + e.getValue() + "人")
                        .collect(java.util.stream.Collectors.joining("、"))
                    + "），未填总规模以免误导，请核对后手动填写";
            else if (fields.containsKey("events"))
                note = (note.isBlank() ? "" : note + "；") + "规模未查到总人数，已留空待官方确认";
        }
        // 核实来源只认官方/政府/田协/组委会官网，非官方不作 sourceUrl
        used.stream().filter(RaceSearchService::isVerifiedSource).findFirst().ifPresent(s -> {
            fields.put("sourceUrl", s.url());
            fields.putIfAbsent("officialWebsite", originOf(s.url()));
        });
        List<Source> candList = candidates.values().stream()
            .sorted(Comparator.comparingInt((Source s) -> score(s, name, city)).reversed()).limit(10).toList();
        String message;
        if (!used.isEmpty())
            message = "已从 " + used.size() + " 个来源解析出 " + fields.size() + " 个字段并直接填入（全称已更新为官方全称、项目只含全马/半马等正式组别、规模只算正式组别），核对后保存"
                + (note.isBlank() ? "" : "。" + note);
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
        return new SearchResult(fields, used, candList, message, LocalDate.now().toString(), engines, note);
    }

    /**
     * 通用网页搜索（AI 赛事助手用）：复用六引擎并行检索，不做赛事名相关性过滤，
     * 返回来源（含搜索摘要 snippet），官方来源排前面。查不到返回空列表，不抛错。
     */
    public List<Source> webSearch(String query, int limit) {
        if (query == null || query.isBlank()) return List.of();
        int cap = Math.max(1, Math.min(30, limit));
        String enc = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(ENGINES.size());
        try {
            List<java.util.concurrent.Future<EngineOutcome>> futures = new ArrayList<>();
            for (Engine e : ENGINES) futures.add(pool.submit(() -> runEngine(e, enc, "", "", 0, false)));
            LinkedHashMap<String, Source> out = new LinkedHashMap<>();
            for (var f : futures) {
                EngineOutcome o;
                try { o = f.get(15, java.util.concurrent.TimeUnit.SECONDS); }
                catch (Exception ex) { continue; }
                log.info("AI 通用搜索 引擎 {} 状态 {} {} 查询「{}」", o.engine(), o.status().state(), o.status().detail(), query);
                o.relevant().forEach(s -> out.putIfAbsent(s.url(), s));
            }
            return out.values().stream()
                .sorted(Comparator.comparing(Source::official).reversed())
                .limit(cap).toList();
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * 抓取单个页面正文纯文本（复用现有抓取/SSRF 防护/HTML 清洗），截断 8000 字。
     * 抓不到返回空字符串，不抛错；调用方据此降级只用搜索摘要。
     */
    public String fetchText(String url) {
        if (!isHttp(url)) return "";
        String html = fetchWithRetry(url);
        if (html == null || html.isBlank()) return "";
        String text = htmlToText(html).replaceAll("\\s+", " ").trim();
        return text.length() <= 8000 ? text : text.substring(0, 8000);
    }

    /**
     * 同年多场选场：锚点日期（检索检查已有赛事）只取同日期；
     * 否则优先与同系列已有记录同日期/同月份/日期接近，无已有记录取最晚日期（当年届优先于年初延期届）。
     */
    static LocalDate chooseTargetDate(TreeSet<LocalDate> distinct, LocalDate anchor, List<LocalDate> known) {
        if (distinct.isEmpty()) return anchor;
        if (anchor != null) return distinct.contains(anchor) ? anchor : anchor;
        if (distinct.size() == 1) return distinct.first();
        LocalDate best = null; long bestScore = Long.MIN_VALUE;
        for (LocalDate d : distinct) {
            long score = d.toEpochDay() / 100; // 基础分：日期越晚略优先
            for (LocalDate k : known) {
                if (k.equals(d)) score += 100000;
                else if (k.getMonthValue() == d.getMonthValue()) score += 10000;
                else score -= Math.abs(k.getMonthValue() - d.getMonthValue()) * 100L;
            }
            if (score > bestScore) { bestScore = score; best = d; }
        }
        return best;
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
            futures.add(pool.submit(() -> runEngine(e, enc, core, city, year, true)));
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

    private EngineOutcome runEngine(Engine e, String encQuery, String core, String city, int year,
                                    boolean filterRelevant) {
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
        List<Source> relevant = filterRelevant
            ? raw.stream().filter(s -> titleRelevant(s, core, city, year)).toList() : raw;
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
            if (isHttp(url) && !title.isBlank()) out.putIfAbsent(url, source(title, url, snippetOf(html, mu.start(), 2500)));
        }
        Matcher h3 = Pattern.compile("<h3[^>]*>\\s*<a[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);
        while (h3.find() && out.size() < 10) {
            String url = decode(h3.group(1));
            String title = decode(stripTags(h3.group(2))).trim();
            if (isHttp(url) && !title.isBlank() && out.values().stream().noneMatch(s -> s.title().equals(title)))
                out.putIfAbsent(url, source(title, url, snippetOf(html, h3.start(), 2500)));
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
            if (isHttp(url) && !title.isBlank()) out.putIfAbsent(url, source(title, url, snippetOf(html, m.start(), 2000)));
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
        if (!core.isBlank() && title.contains(core)) return true;
        String place = placeToken(core);
        // 标题须含赛事地名+马拉松；仅年份+马拉松（无关城市新闻）一律不相关
        if (!place.isBlank() && title.contains(place) && title.contains("马拉松")) return true;
        return title.contains(String.valueOf(year)) && title.contains("马拉松")
            && !city.isBlank() && title.contains(city);
    }

    /** 赛事地名：核心名去掉马拉松/半程/全程/国际等通用词（如 横琴马拉松→横琴，南山半程马拉松→南山）。 */
    static String placeToken(String core) {
        if (core == null) return "";
        return core.replace("半程马拉松", "").replace("全程马拉松", "").replace("马拉松", "")
            .replace("半程", "").replace("全程", "").replace("国际", "").trim();
    }

    static List<Source> parseBing(String html) {
        List<Source> out = new ArrayList<>();
        if (html == null) return out;
        Matcher m = Pattern.compile("<li class=\"b_algo\".*?<h2[^>]*><a[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);
        while (m.find() && out.size() < 10) {
            String url = decodeBingUrl(decode(m.group(1)));
            if (isHttp(url)) out.add(source(decode(stripTags(m.group(2))), url, snippetOf(html, m.start(), 2000)));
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
            if (isHttp(url)) out.add(source(decode(stripTags(m.group(2))), url, snippetOf(html, m.start(), 2000)));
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
            if (isHttp(url) && !title.isBlank()) out.add(source(title, url, snippetOf(html, m.start(), 2000)));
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

    private static Source source(String title, String url) { return source(title, url, ""); }

    private static Source source(String title, String url, String snippet) {
        String host = "";
        try { host = URI.create(url).getHost(); } catch (Exception ignored) {}
        if (host == null) host = "";
        boolean official = OFFICIAL_HINTS.stream().anyMatch(host::contains)
            && AGGREGATORS.stream().noneMatch(url::contains);
        return new Source(title == null ? "" : title.trim(), url, host, official,
            snippet == null ? "" : snippet);
    }

    /** 搜索结果条目附近的摘要文本：截取条目后一段 HTML 去标签（通用，不依赖各引擎摘要 class 名）。 */
    private static String snippetOf(String html, int from, int len) {
        if (html == null || from < 0 || from >= html.length()) return "";
        String slice = html.substring(from, Math.min(html.length(), from + len));
        // 在下一条结果标题处截断，避免摘要串入其他条目字段
        for (String marker : List.of("<h3", "mu=\"", "class=\"b_algo\"", "result__a")) {
            int next = slice.indexOf(marker, 300);
            if (next > 0) slice = slice.substring(0, next);
        }
        return decode(stripTags(slice.replaceAll("(?is)<script.*?</script>", " ")
            .replaceAll("(?is)<style.*?</style>", " "))).replaceAll("\\s+", " ").trim();
    }

    static boolean isBaike(Source s) { return s.host().contains("baike.baidu.com"); }

    private static int score(Source s, String name, String city) {
        int v = 0;
        if (s.host().endsWith(".gov.cn")) v += 50;
        if (s.host().contains("athletics.org.cn")) v += 45;
        if (s.host().contains("marathon.org.cn")) v += 45;
        if (s.official()) v += 25;
        if (s.host().contains("marathon") && AGGREGATORS.stream().noneMatch(s.url()::contains)) v += 20;
        if (s.title().contains("竞赛规程") || s.title().contains("规程")) v += 30;
        if (s.title().contains("报名")) v += 10;
        if (s.url().contains("/race-") || s.url().contains("race_")) v += 10;
        if (isBaike(s)) v += 15; // 百度百科赛事页：届次/规模/历史可解析，不按聚合站扣分
        else if (AGGREGATORS.stream().anyMatch(s.url()::contains)) v -= 40;
        if (!city.isBlank() && s.title().contains(city)) v += 5;
        String core = coreName(name);
        if (!core.isBlank() && s.title().contains(core)) v += 10;
        return v;
    }

    /** 核实来源：政府/田协/组委会官网（marathon 域名且非聚合站）。 */
    static boolean isVerifiedSource(Source s) {
        if (s.host().endsWith(".gov.cn") || s.host().contains("athletics.org.cn")
                || s.host().contains("marathon.org.cn")) return true;
        return s.host().contains("marathon") && AGGREGATORS.stream().noneMatch(s.url()::contains);
    }

    /** 字段合并权重：政府/田协 > 组委会官网规程 > 官方 > 普通 > 聚合站。 */
    static int sourceWeight(Source s) {
        if (isBaike(s)) return 30; // 百科低于官方、高于聚合站；不作核实来源
        if (AGGREGATORS.stream().anyMatch(s.url()::contains)) return 5;
        if (s.host().endsWith(".gov.cn") || s.host().contains("athletics.org.cn")
                || s.host().contains("marathon.org.cn")) return 100;
        if (s.host().contains("marathon")) return s.title().contains("规程") ? 95 : 85;
        if (s.official()) return 60;
        return 20;
    }

    static String coreName(String name) {
        return name.replaceAll("20\\d\\d", "").replaceAll("第\\d+届", "").trim();
    }

    private static boolean relevant(String text, String name, String city, int year, Source s) {
        // 组委会官网规程页常已更新为下一届（年份不符），旧逻辑整页丢弃导致关门/报名费查不到；
        // 规程页放行作无日期页只补规程字段，场次敏感字段在多场消歧时不采用。
        boolean rulePage = s != null && isVerifiedSource(s)
            && (s.title().contains("规程") || s.url().contains("/race-") || s.url().contains("race_"));
        if (!text.contains(String.valueOf(year)) && !rulePage) return false;
        String core = coreName(name);
        if (!core.isBlank() && countOccurrences(text, core) >= 1 && text.contains("马拉松")) return true;
        String place = placeToken(core);
        // 地名须多次出现且与马拉松共现：无关城市新闻侧栏偶提一次赛事名不算相关，字段一律不采用
        if (!place.isBlank() && countOccurrences(text, place) >= 3 && text.contains("马拉松")) return true;
        return !city.isBlank() && countOccurrences(text, city) >= 3 && text.contains("马拉松")
            && (place.isBlank() || text.contains(place));
    }

    private static int countOccurrences(String text, String needle) {
        if (needle == null || needle.isBlank()) return 0;
        int n = 0, i = 0;
        while ((i = text.indexOf(needle, i)) >= 0) { n++; i += needle.length(); }
        return n;
    }

    // ---- 省份/城市校验：只接受标准省市名，垃圾碎片（如「馈丨海南/严查海口」）丢弃 ----
    private static final Set<String> PROVINCES = Set.of(
        "河北", "山西", "辽宁", "吉林", "黑龙江", "江苏", "浙江", "安徽", "福建", "江西", "山东", "河南",
        "湖北", "湖南", "广东", "海南", "四川", "贵州", "云南", "陕西", "甘肃", "青海", "台湾",
        "内蒙古", "广西", "西藏", "宁夏", "新疆", "北京", "天津", "上海", "重庆", "香港", "澳门");
    /** 常见赛事城市→省份（城市校验与省份补全；全量城市另由 CityCoordinates 表校验）。 */
    private static final Map<String, String> CITY_PROVINCE = Map.ofEntries(
        Map.entry("广州", "广东"), Map.entry("深圳", "广东"), Map.entry("珠海", "广东"), Map.entry("佛山", "广东"),
        Map.entry("东莞", "广东"), Map.entry("中山", "广东"), Map.entry("惠州", "广东"), Map.entry("汕头", "广东"),
        Map.entry("湛江", "广东"), Map.entry("梅州", "广东"), Map.entry("河源", "广东"), Map.entry("清远", "广东"),
        Map.entry("茂名", "广东"), Map.entry("肇庆", "广东"), Map.entry("江门", "广东"), Map.entry("阳江", "广东"),
        Map.entry("韶关", "广东"), Map.entry("汕尾", "广东"), Map.entry("揭阳", "广东"), Map.entry("潮州", "广东"),
        Map.entry("云浮", "广东"), Map.entry("海口", "海南"), Map.entry("三亚", "海南"), Map.entry("儋州", "海南"),
        Map.entry("北京", "北京"), Map.entry("天津", "天津"), Map.entry("上海", "上海"), Map.entry("重庆", "重庆"),
        Map.entry("石家庄", "河北"), Map.entry("唐山", "河北"), Map.entry("秦皇岛", "河北"), Map.entry("保定", "河北"),
        Map.entry("太原", "山西"), Map.entry("大同", "山西"), Map.entry("沈阳", "辽宁"), Map.entry("大连", "辽宁"),
        Map.entry("长春", "吉林"), Map.entry("吉林", "吉林"), Map.entry("哈尔滨", "黑龙江"),
        Map.entry("南京", "江苏"), Map.entry("苏州", "江苏"), Map.entry("无锡", "江苏"), Map.entry("常州", "江苏"),
        Map.entry("南通", "江苏"), Map.entry("徐州", "江苏"), Map.entry("扬州", "江苏"), Map.entry("盐城", "江苏"),
        Map.entry("杭州", "浙江"), Map.entry("宁波", "浙江"), Map.entry("温州", "浙江"), Map.entry("嘉兴", "浙江"),
        Map.entry("绍兴", "浙江"), Map.entry("金华", "浙江"), Map.entry("台州", "浙江"), Map.entry("丽水", "浙江"),
        Map.entry("合肥", "安徽"), Map.entry("芜湖", "安徽"), Map.entry("福州", "福建"), Map.entry("厦门", "福建"),
        Map.entry("泉州", "福建"), Map.entry("漳州", "福建"), Map.entry("南昌", "江西"), Map.entry("九江", "江西"),
        Map.entry("赣州", "江西"), Map.entry("济南", "山东"), Map.entry("青岛", "山东"), Map.entry("烟台", "山东"),
        Map.entry("威海", "山东"), Map.entry("临沂", "山东"), Map.entry("郑州", "河南"), Map.entry("洛阳", "河南"),
        Map.entry("开封", "河南"), Map.entry("武汉", "湖北"), Map.entry("宜昌", "湖北"), Map.entry("襄阳", "湖北"),
        Map.entry("长沙", "湖南"), Map.entry("株洲", "湖南"), Map.entry("湘潭", "湖南"), Map.entry("岳阳", "湖南"),
        Map.entry("南宁", "广西"), Map.entry("桂林", "广西"), Map.entry("柳州", "广西"), Map.entry("玉林", "广西"),
        Map.entry("成都", "四川"), Map.entry("绵阳", "四川"), Map.entry("乐山", "四川"), Map.entry("雅安", "四川"),
        Map.entry("贵阳", "贵州"), Map.entry("遵义", "贵州"), Map.entry("昆明", "云南"), Map.entry("大理", "云南"),
        Map.entry("曲靖", "云南"), Map.entry("拉萨", "西藏"), Map.entry("西安", "陕西"), Map.entry("咸阳", "陕西"),
        Map.entry("兰州", "甘肃"), Map.entry("西宁", "青海"), Map.entry("银川", "宁夏"), Map.entry("乌鲁木齐", "新疆"),
        Map.entry("呼和浩特", "内蒙古"), Map.entry("包头", "内蒙古"), Map.entry("鄂尔多斯", "内蒙古"));
    /** 区县级赛事地名→[省份,城市,区县]：横琴→广东/珠海/横琴区，南山→广东/深圳/南山区。 */
    private static final Map<String, String[]> PLACE_ALIAS = Map.ofEntries(
        Map.entry("横琴", new String[]{"广东", "珠海", "横琴区"}),
        Map.entry("南山", new String[]{"广东", "深圳", "南山区"}),
        Map.entry("宝安", new String[]{"广东", "深圳", "宝安区"}),
        Map.entry("龙岗", new String[]{"广东", "深圳", "龙岗区"}),
        Map.entry("福田", new String[]{"广东", "深圳", "福田区"}),
        Map.entry("龙华", new String[]{"广东", "深圳", "龙华区"}),
        Map.entry("坪山", new String[]{"广东", "深圳", "坪山区"}),
        Map.entry("光明", new String[]{"广东", "深圳", "光明区"}),
        Map.entry("顺德", new String[]{"广东", "佛山", "顺德区"}),
        Map.entry("南海", new String[]{"广东", "佛山", "南海区"}),
        Map.entry("番禺", new String[]{"广东", "广州", "番禺区"}),
        Map.entry("增城", new String[]{"广东", "广州", "增城区"}),
        Map.entry("花都", new String[]{"广东", "广州", "花都区"}),
        Map.entry("黄埔", new String[]{"广东", "广州", "黄埔区"}),
        Map.entry("虎门", new String[]{"广东", "东莞", "虎门镇"}),
        Map.entry("都江堰", new String[]{"四川", "成都", "都江堰市"}),
        Map.entry("仁寿", new String[]{"四川", "眉山", "仁寿县"}),
        Map.entry("杨凌", new String[]{"陕西", "咸阳", "杨凌区"}),
        Map.entry("通州", new String[]{"北京", "北京", "通州区"}),
        Map.entry("延庆", new String[]{"北京", "北京", "延庆区"}),
        Map.entry("怀柔", new String[]{"北京", "北京", "怀柔区"}),
        Map.entry("崇明", new String[]{"上海", "上海", "崇明区"}),
        Map.entry("浦东", new String[]{"上海", "上海", "浦东新区"}),
        Map.entry("奉贤", new String[]{"上海", "上海", "奉贤区"}),
        Map.entry("青浦", new String[]{"上海", "上海", "青浦区"}),
        Map.entry("松江", new String[]{"上海", "上海", "松江区"}));

    static boolean validProvince(String p) {
        if (p == null) return false;
        return PROVINCES.contains(p.trim().replaceAll("(省|自治区|市)$", ""));
    }
    static boolean knownCity(String c) {
        if (c == null) return false;
        String v = c.trim().replaceAll("市$", "");
        return CITY_PROVINCE.containsKey(v) || CityCoordinates.of(v) != null;
    }
    /** 从赛事名地名推省市（权威优先）：区县别名 > 城市名。查不到返回 null。 */
    static String[] placeFromName(String core, String fullName) {
        String hay = (core == null ? "" : core) + " " + (fullName == null ? "" : fullName);
        String best = null;
        for (String alias : PLACE_ALIAS.keySet())
            if (hay.contains(alias) && (best == null || alias.length() > best.length())) best = alias;
        if (best != null) return PLACE_ALIAS.get(best);
        for (var e : CITY_PROVINCE.entrySet())
            if (hay.contains(e.getKey())) return new String[]{e.getValue(), e.getKey(), null};
        return null;
    }
    /** 页面「广东省珠海市（横琴区）」提取，逐个候选校验标准省市名，比赛地点语境优先。 */
    static String[] extractProvinceCity(String t) {
        Matcher pc = Pattern.compile("([\\u4e00-\\u9fa5]{2,4}?)(?:省|自治区)([\\u4e00-\\u9fa5]{2,4}?)市(?:([\\u4e00-\\u9fa5]{2,5}?)(?:区|县))?").matcher(t);
        String[] firstValid = null;
        while (pc.find()) {
            String prov = pc.group(1), city = pc.group(2);
            if (!validProvince(prov) || !knownCity(city)) continue;
            String district = pc.group(3) == null ? null : pc.group(3) + (t.substring(pc.end(3), pc.end(3) + 1));
            String[] cand = {prov, city, district};
            String ctx = t.substring(Math.max(0, pc.start() - 30), pc.start());
            if (ctx.contains("比赛地点") || ctx.contains("举办") || ctx.contains("位于") || ctx.contains("地点"))
                return cand;
            if (firstValid == null) firstValid = cand;
        }
        return firstValid;
    }

    /** 归一化：全角空格/数字转半角、去掉汉字间与数字间空格（官网规程页常见「横琴人寿 保险」「2 1.0975 公里 3 小时」形态）。 */
    static String normalizeText(String text) {
        String t = text.replace('　', ' ').replaceAll("\\s+", " ")
            .replaceAll("(?<=[\\u4e00-\\u9fa5]) (?=[\\u4e00-\\u9fa5])", "")
            .replaceAll("(?<=\\d) (?=\\d)", "");
        StringBuilder norm = new StringBuilder(t.length());
        for (char c : t.toCharArray()) norm.append(c >= '０' && c <= '９' ? (char) ('0' + c - '０') : c == '．' ? '.' : c);
        return norm.toString();
    }

    /**
     * 官网/政府站内深挖（通用逻辑，不针对单场）：报名期、费用、关门、规模分项、级别
     * 多在组委会官网竞赛规程/报名须知页与政府公告页，搜索引擎未收录时从已抓页面的站内链接发现，
     * 官网域名已知但首页未抓时直抓首页（无站内链接再试 sitemap）。抓不到就留空，绝不编造。
     * 返回 [新增抓取页数, 新增相关页数]。
     */
    private int[] deepFetchOfficial(List<PageFields> pages, Map<String, String> fetchedHtml,
                                    Map<String, Source> candidates, String name, String core,
                                    String city, String province, int year) {
        int fetched = 0, relevant = 0;
        // 种子主机：组委会官网（marathon 域名）优先，政府/田协次之；另加各页解析出的官网域名
        LinkedHashSet<String> hosts = new LinkedHashSet<>();
        candidates.values().stream().filter(RaceSearchService::isVerifiedSource)
            .sorted(Comparator.comparingInt((Source s) -> s.host().contains("marathon") ? 0 : 1))
            .forEach(s -> hosts.add(s.host()));
        pages.forEach(pg -> {
            String site = pg.fields().get("officialWebsite");
            if (site != null) {
                try { String h = URI.create(site).getHost(); if (h != null) hosts.add(h); }
                catch (Exception ignored) {}
            }
        });
        Set<String> seen = new HashSet<>(fetchedHtml.keySet());
        int budget = 5; // 深挖最多再抓 5 页，限速防封
        for (String host : hosts) {
            if (budget <= 0) break;
            if (AGGREGATORS.stream().anyMatch(host::contains)) continue;
            // 该主机已抓页面里的站内链接
            List<Source> links = new ArrayList<>();
            for (var e : fetchedHtml.entrySet()) {
                String h = "";
                try { h = URI.create(e.getKey()).getHost(); } catch (Exception ignored) {}
                if (host.equals(h)) links.addAll(extractSiteLinks(e.getValue(), e.getKey()));
            }
            if (links.isEmpty() && fetchedHtml.keySet().stream()
                    .noneMatch(u -> u.contains("://" + host + "/") || u.endsWith("://" + host))) {
                // 官网域名已知但未抓过：直抓首页发现规程/报名链接，首页本身也解析字段
                String home = "https://" + host + "/";
                String html = fetchWithRetry(home);
                if (html != null && !html.isBlank()) {
                    fetched++; fetchedHtml.put(home, html); seen.add(home);
                    links.addAll(extractSiteLinks(html, home));
                    String text = htmlToText(html);
                    if (relevant(text, name, city, year, source(core + "官网", home))) {
                        relevant++;
                        Map<String, String> parsed = parseFields(text, year, core, city, province);
                        if (!parsed.isEmpty())
                            pages.add(new PageFields(source(core + "官网", home), 85, parsed,
                                parseScaleParts(normalizeText(text))));
                    }
                    if (links.isEmpty()) { // JS 站首页无链接时试 sitemap 找规程/报名页
                        String sm = fetchWithRetry("https://" + host + "/sitemap.xml");
                        if (sm != null && !sm.isBlank()) {
                            fetched++;
                            Matcher loc = Pattern.compile("<loc>(https?://[^<]+)</loc>").matcher(sm);
                            while (loc.find()) {
                                String u = decode(loc.group(1).trim());
                                if (u.contains("race") || u.contains("规程") || u.contains("报名"))
                                    links.add(source("竞赛规程", u));
                            }
                        }
                    }
                }
            }
            links.sort(Comparator.comparingInt(RaceSearchService::siteLinkRank).reversed());
            for (Source link : links) {
                if (budget <= 0) break;
                if (!seen.add(link.url())) continue;
                String html = fetchWithRetry(link.url());
                if (html == null || html.isBlank()) continue;
                budget--; fetched++; fetchedHtml.put(link.url(), html);
                String text = htmlToText(html);
                if (!relevant(text + " " + link.title(), name, city, year, link)) continue;
                relevant++;
                Map<String, String> parsed = parseFields(link.title() + " " + text, year, core, city, province);
                if (parsed.isEmpty()) continue;
                pages.add(new PageFields(link, sourceWeight(link), parsed,
                    parseScaleParts(normalizeText(link.title() + " " + text))));
            }
        }
        return new int[]{fetched, relevant};
    }

    /** 站内链接发现：同主机、锚文本或 URL 含规程/报名/竞赛/公告等关键词。 */
    static List<Source> extractSiteLinks(String html, String baseUrl) {
        LinkedHashMap<String, Source> out = new LinkedHashMap<>();
        if (html == null) return List.of();
        String baseHost = "";
        try { baseHost = URI.create(baseUrl).getHost(); } catch (Exception ignored) {}
        Matcher m = Pattern.compile("<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(html);
        while (m.find() && out.size() < 30) {
            String href = decode(m.group(1).trim());
            String title = decode(stripTags(m.group(2))).replaceAll("\\s+", " ").trim();
            if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript")) continue;
            String url;
            try { url = URI.create(baseUrl).resolve(href).toString(); } catch (Exception e) { continue; }
            String host = "";
            try { host = URI.create(url).getHost(); } catch (Exception ignored) {}
            if (!isHttp(url) || host == null || !host.equals(baseHost)) continue;
            String hay = title + " " + url.toLowerCase();
            if (!(hay.contains("规程") || hay.contains("报名") || hay.contains("竞赛")
                    || hay.contains("公告") || hay.contains("须知") || hay.contains("race")))
                continue;
            if (title.isBlank()) title = url.contains("race") ? "竞赛规程" : "赛事公告";
            out.putIfAbsent(url, source(title, url));
        }
        return new ArrayList<>(out.values());
    }

    private static int siteLinkRank(Source s) {
        int v = 0;
        if (s.title().contains("规程")) v += 40;
        if (s.title().contains("报名须知")) v += 35;
        else if (s.title().contains("报名")) v += 25;
        if (s.title().contains("竞赛")) v += 15;
        if (s.url().contains("/race-") || s.url().contains("race_")) v += 20;
        if (s.title().contains("公告")) v += 5;
        return v;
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
        String t = normalizeText(text);
        // 官方全称：年份 + 含核心名尾部的马拉松全称，取最长合理候选（如 2025横琴人寿横琴马拉松）
        String fullName = extractFullName(t, year, core);
        if (fullName != null) {
            f.put("name", fullName);
            String shortName = core == null ? "" : core.trim();
            if (!shortName.isBlank() && !fullName.equals(shortName)) f.put("shortName", shortName);
        }
        // 省份/城市/区县校验优先级：赛事名地名（横琴→广东/珠海/横琴区）> 已有正确填写（检索检查不覆盖）
        // > 页面「广东省珠海市」标准省市名提取；垃圾碎片与无关城市一律丢弃，只填名称年份也能自动带出省市
        String[] place = placeFromName(core, fullName);
        if (place == null && city != null && knownCity(city)) {
            String c = city.trim().replaceAll("市$", "");
            String p = province != null && validProvince(province)
                ? province.trim().replaceAll("(省|自治区|市)$", "") : CITY_PROVINCE.get(c);
            place = new String[]{p, c, null};
        }
        if (place == null) place = extractProvinceCity(t);
        if (place != null) {
            if (place[0] != null) f.put("province", place[0]);
            if (place[1] != null) f.put("city", place[1]);
            if (place[2] != null) f.put("district", place[2]);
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
        Integer scale = parseScale(t, events);
        if (scale != null) f.put("scale", String.valueOf(scale));
        // 报名（预报名）区间
        String[] reg = dateRange(t, year, "(?:预报名|报名)(?:时间)?");
        if (reg == null) reg = dateRange(t, year, "报名[^。；]{0,16}?(?:启动|开始|开启)");
        if (reg == null) reg = dateRange(t, year, "(?:报名通道|预报名通道)[^。；]{0,12}?(?:开启|开放)");
        if (reg != null) { f.put("registrationStart", reg[0]); f.put("registrationEnd", reg[1]); }
        else {
            // 分离写法：报名开始/启动日与报名截止日分别出现，两端齐全才填（宁留空不填半截）
            Matcher rs = Pattern.compile("报名(?:开始|启动|开启)[^。；]{0,16}?(?:(20\\d\\d)年)?(\\d{1,2})月(\\d{1,2})日").matcher(t);
            Matcher re = Pattern.compile("报名(?:截止|结束)[^。；]{0,16}?(?:(20\\d\\d)年)?(\\d{1,2})月(\\d{1,2})日").matcher(t);
            if (rs.find() && re.find()) {
                f.put("registrationStart", iso(rs.group(1) == null ? String.valueOf(year) : rs.group(1), rs.group(2), rs.group(3)));
                f.put("registrationEnd", iso(re.group(1) == null ? String.valueOf(year) : re.group(1), re.group(2), re.group(3)));
            }
        }
        // 抽签/缴费：抽签缴费区间起=抽签日、止=缴费截止；单独抽签结果公布日、缴费截止日
        String[] lotteryPay = dateRange(t, year, "(?:抽签缴费|中签缴费|抽签结果及缴费|查询抽签结果及缴费)(?:时间)?");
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
        Matcher level = Pattern.compile("(?:田协|中国田径协会)[^。；]{0,24}?([ABC])类").matcher(t);
        if (level.find()) f.put("levelCaa", level.group(1));
        else {
            Matcher a = Pattern.compile("([ABC])类(?:标牌|认证)?赛事").matcher(t);
            if (a.find()) f.put("levelCaa", a.group(1));
        }
        Matcher wa = Pattern.compile("(?:世界田联|世界田径|WA)[^。；]{0,16}?(金标|精英标|标牌)").matcher(t);
        if (wa.find()) f.put("levelWa", wa.group(1));
        else {
            Matcher wa2 = Pattern.compile("(金标|精英标)赛事").matcher(t);
            if (wa2.find()) f.put("levelWa", wa2.group(1));
        }
        // 关门时间
        String cutoff = parseCutoff(t, events);
        if (cutoff != null) f.put("cutoffTime", cutoff);
        Matcher gain = Pattern.compile("(?:累计爬升|总爬升)[^。；]{0,12}?(\\d+(?:\\s*-\\s*\\d+)?\\s*(?:m|米))").matcher(t);
        if (gain.find()) f.put("elevationGain", gain.group(1).replaceAll("\\s+", " "));
        // 赛道介绍：比赛路线/赛道描述句（截断防整页塞入）
        Matcher intro = Pattern.compile("(?:比赛路线|赛道介绍|路线描述)[:：]\\s*([^。]{10,600})。").matcher(t);
        if (intro.find()) {
            String v = intro.group(1).trim();
            f.put("courseIntro", v.length() > 280 ? v.substring(0, 280) : v);
        }
        Matcher edition = Pattern.compile("第(\\d+)届").matcher(t);
        if (edition.find()) f.put("edition", "第" + edition.group(1) + "届");
        else {
            Matcher cn = Pattern.compile("第([一二三四五六七八九十]{1,3})届").matcher(t);
            if (cn.find()) f.put("edition", "第" + cn.group(1) + "届");
        }
        // 省市仍缺时从起点地址补（如「珠海市横琴金融岛中央公园」→广东/珠海/横琴区）
        if (!f.containsKey("city") && points[0] != null) {
            String[] sp = placeFromName(points[0], null);
            if (sp == null) {
                Matcher cm = Pattern.compile("^([\\u4e00-\\u9fa5]{2,4}?)市").matcher(points[0]);
                if (cm.find() && knownCity(cm.group(1)))
                    sp = new String[]{CITY_PROVINCE.get(cm.group(1)), cm.group(1), null};
            }
            if (sp != null) {
                if (sp[0] != null) f.putIfAbsent("province", sp[0]);
                if (sp[1] != null) f.putIfAbsent("city", sp[1]);
                if (sp[2] != null) f.putIfAbsent("district", sp[2]);
            }
        }
        validateDates(f, year);
        return f;
    }


    /**
     * 日期交叉校验：报名/抽签/缴费须在比赛日期之前、年份与赛事年份一致（年初赛事报名可在上一年），
     * 区间起止有序、抽签/缴费不早于报名开始；异常串值整组丢弃，留待其他来源页补全。
     */
    static void validateDates(Map<String, String> f, int year) {
        LocalDate race = parseIso(f.get("raceDate"));
        for (String[] pair : new String[][]{{"registrationStart", "registrationEnd"}}) {
            LocalDate a = parseIso(f.get(pair[0])), b = parseIso(f.get(pair[1]));
            if (a != null && b != null && a.isAfter(b)) { f.remove(pair[0]); f.remove(pair[1]); }
        }
        for (String key : List.of("registrationStart", "registrationEnd", "lotteryDate", "paymentDeadline")) {
            LocalDate d = parseIso(f.get(key));
            if (d == null) continue;
            boolean badYear = d.getYear() != year && d.getYear() != year - 1;
            boolean afterRace = race != null && !d.isBefore(race);
            if (badYear || afterRace) f.remove(key);
        }
        LocalDate regStart = parseIso(f.get("registrationStart"));
        for (String key : List.of("lotteryDate", "paymentDeadline")) {
            LocalDate d = parseIso(f.get(key));
            if (d != null && regStart != null && d.isBefore(regStart)) f.remove(key);
        }
        // 抽签/缴费与报名起止完全相同视为误提取（把报名区间误采为抽签缴费），整组丢弃
        if (Objects.equals(f.get("lotteryDate"), f.get("registrationStart"))
                && Objects.equals(f.get("paymentDeadline"), f.get("registrationEnd"))
                && f.get("lotteryDate") != null) {
            f.remove("lotteryDate"); f.remove("paymentDeadline");
        }
        // 报名区间只剩一端时整组丢弃，避免半截日期入库
        if (f.containsKey("registrationStart") != f.containsKey("registrationEnd")) {
            f.remove("registrationStart"); f.remove("registrationEnd");
        }
    }
    private static LocalDate parseIso(String v) {
        try { return v == null ? null : LocalDate.parse(v); } catch (Exception e) { return null; }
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
        // 规程关门表终点行：「42.195公里 6小时」「21.0975公里 3小时」（组别名不在同一行）
        if (t.contains("关门")) {
            Matcher kmFull = Pattern.compile("42\\.195\\s*公里\\s*[:：]?\\s*(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
            if (kmFull.find()) full = dur(kmFull.group(1), kmFull.group(2));
            Matcher kmHalf = Pattern.compile("21\\.0975\\s*公里\\s*[:：]?\\s*(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
            if (kmHalf.find() && half == null) half = dur(kmHalf.group(1), kmHalf.group(2));
        }
        Matcher fullM = Pattern.compile("(?:全程马拉松|(?<!半程)马拉松)\\s*(?:42\\.195\\s*公里)?\\s*[:：]?\\s*(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?"
            + "|全程马拉松关门[^。；]{0,16}?(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
        if (full == null && fullM.find()) {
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
        // 规程表变体：「42.195公里关门时间6小时」「马拉松限时6小时，半程马拉松限时3小时」「完赛时限6小时」
        if (full == null) {
            Matcher m = Pattern.compile("(?:42\\.195\\s*公里|全程马拉松|(?<!半程)马拉松)[^。；]{0,12}?(?:关门|限时|时限)[^。；]{0,8}?(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
            if (m.find()) full = dur(m.group(1), m.group(2));
        }
        if (half == null) {
            Matcher m = Pattern.compile("(?:21\\.0975\\s*公里|半程马拉松)[^。；]{0,12}?(?:关门|限时|时限)[^。；]{0,8}?(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
            if (m.find()) half = dur(m.group(1), m.group(2));
        }
        if (full == null && half == null) {
            Matcher m = Pattern.compile("(?:完赛时限|比赛限时|限时)[^。；]{0,8}?(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分)?").matcher(t);
            if (m.find()) {
                String v = dur(m.group(1), m.group(2));
                if (events.contains("半程马拉松") && !events.contains("全程马拉松")) half = v; else full = v;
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

    /** 规模分项人数（全程/半程/10公里），跨页拼分项与单页规模判定共用。 */
    static Map<String, Integer> parseScaleParts(String t) {
        Map<String, Integer> parts = new LinkedHashMap<>();
        for (String label : List.of("全程马拉松", "半程马拉松", "10公里")) {
            Matcher m = Pattern.compile(Pattern.quote(label) + "(?:项目|组别)?(?:[（(][^）)]{0,16}[）)])?\\s*[:：]?\\s*([\\d,]{3,7})\\s*(?:人|名)?(?![\\d.])").matcher(t);
            if (m.find()) parts.put(label, Integer.parseInt(m.group(1).replace(",", "")));
        }
        if (!parts.containsKey("全程马拉松")) { // 「马拉松项目4000人」「全马4000人」无全程字样时补全马人数
            Matcher m = Pattern.compile("(?:(?<!半程)(?<!全程)马拉松项目|全马(?:项目)?)\\s*[:：]?\\s*([\\d,]{3,7})\\s*(?:人|名)?(?![\\d.])").matcher(t);
            if (m.find()) parts.put("全程马拉松", Integer.parseInt(m.group(1).replace(",", "")));
        }
        if (!parts.containsKey("半程马拉松")) {
            Matcher m = Pattern.compile("半马(?:项目)?\\s*[:：]?\\s*([\\d,]{3,7})\\s*(?:人|名)?(?![\\d.])").matcher(t);
            if (m.find()) parts.put("半程马拉松", Integer.parseInt(m.group(1).replace(",", "")));
        }
        return parts;
    }

    /**
     * 规模只算正式组别，宁可留空不填错值（通用原则）：
     * 分项齐全（≥2 项或有总规模佐证）相加；只有单个分项（如只抓到全马4000）不当总规模；
     * 总规模须大于已抓分项之和才采信（等于单分项的「规模4000」多半是分项规模误采）；
     * 总规模含欢乐跑时减欢乐跑人数，欢乐跑人数不明且分项不全则留空待管理员核对。
     */
    static Integer parseScale(String t, List<String> events) {
        Map<String, Integer> parts = parseScaleParts(t);
        int sum = parts.values().stream().mapToInt(Integer::intValue).sum();
        boolean complete = !events.isEmpty() && parts.keySet().containsAll(
            events.stream().filter(e -> !e.equals("10公里")).toList());
        Integer total = null;
        // 总规模优先取明确总口径写法，避免把「马拉松项目规模4000人」的分项规模当总规模
        Matcher explicit = Pattern.compile("(?:赛事规模|总规模|参赛总人数|总参赛人数|总名额|规模共|共计)[^。；]{0,16}?([\\d,]{3,7})\\s*(?:人|名)").matcher(t);
        if (explicit.find()) total = Integer.parseInt(explicit.group(1).replace(",", ""));
        if (total == null) {
            Matcher scale = Pattern.compile("(?:规模|参赛人数|名额)[^。；]{0,20}?([\\d,]{3,7})\\s*(?:人|名)").matcher(t);
            while (scale.find()) {
                String ctx = t.substring(Math.max(0, scale.start() - 14), scale.start());
                if (ctx.contains("项目") || ctx.contains("组别")) continue; // 分项规模，跳过
                total = Integer.parseInt(scale.group(1).replace(",", ""));
                break;
            }
        }
        if (total == null) {
            Matcher wan = Pattern.compile("(?:赛事规模|总规模|规模|参赛人数|名额)[^。；]{0,20}?(\\d+(?:\\.\\d+)?)\\s*万\\s*(?:人|名)"
                + "|(\\d+(?:\\.\\d+)?)\\s*万\\s*(?:人|名)(?:参赛|参加|参与)").matcher(t);
            if (wan.find()) total = (int) Math.round(Double.parseDouble(
                wan.group(1) != null ? wan.group(1) : wan.group(2)) * 10000);
        }
        Integer funN = null;
        Matcher fun = Pattern.compile("(?:欢乐跑|健康跑|亲子跑)(?:项目)?(?:[（(][^）)]{0,16}[）)])?\\s*[:：]?\\s*([\\d,]{3,7})\\s*(?:人|名)").matcher(t);
        if (fun.find()) funN = Integer.parseInt(fun.group(1).replace(",", ""));
        if (complete && parts.size() >= 2 && sum > 0) return sum;
        if (total != null) {
            // 总规模不大于已抓分项之和：多半误采分项规模，宁可留空
            if (!parts.isEmpty() && total <= sum && !(complete && total == sum)) return null;
            if (funN != null && funN > 0 && funN < total) return total - funN;
            if (events.size() >= 2 && !complete
                    && (t.contains("欢乐跑") || t.contains("健康跑") || t.contains("亲子跑"))) return null;
            return total;
        }
        // 无总规模：单个分项不当总规模（跨页拼齐分项在合并阶段处理），留空
        return null;
    }

    /** 日期区间：标签后 年月日（可无年/带时分）至 年月日。逐个候选校验起止有序，
     *  避免摘要里「报名开启…12月28日开跑，报名9月26日至10月8日」把比赛日误采为报名开始。 */
    private static String[] dateRange(String t, int year, String labelRegex) {
        Matcher m = Pattern.compile(labelRegex + "[^。；]{0,24}?(?:(20\\d\\d)年)?(\\d{1,2})月(\\d{1,2})日(?:\\s*\\d{1,2}[:：]\\d{2})?[^。；]{0,24}?(?:至|到|—|-|~)\\s*(?:(20\\d\\d)年)?(\\d{1,2})月(\\d{1,2})日").matcher(t);
        int pos = 0;
        while (pos < t.length() && m.find(pos)) {
            String y1 = m.group(1) == null ? String.valueOf(year) : m.group(1);
            String y2 = m.group(4) == null ? y1 : m.group(4);
            String a = iso(y1, m.group(2), m.group(3)), b = iso(y2, m.group(5), m.group(6));
            LocalDate da = parseIso(a), db = parseIso(b);
            if (da != null && db != null && !da.isAfter(db)
                    && java.time.temporal.ChronoUnit.DAYS.between(da, db) <= 180)
                return new String[]{a, b};
            pos = m.start() + 1; // 误采候选已消费真区间时回退重找
        }
        return null;
    }

    private static String parseFee(String t) {
        Matcher m = Pattern.compile("报名费用?[:：]?\\s*([^。；]{0,80}?\\d{2,4}\\s*元(?:/人)?(?:[^。；]{0,40}?\\d{2,4}\\s*元(?:/人)?)*)").matcher(t);
        if (!m.find()) {
            // 规程表格写法：「马拉松项目 人民币200元 半程马拉松 人民币200元」
            Matcher table = Pattern.compile("(?:全程马拉松|马拉松项目|半程马拉松|全马|半马)[^。；]{0,12}?人民币\\s*(\\d{2,4})\\s*元").matcher(t);
            java.util.LinkedHashSet<String> fees = new java.util.LinkedHashSet<>();
            while (table.find()) fees.add(table.group(1) + "元/人");
            return fees.isEmpty() ? null : String.join("、", fees);
        }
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
        String v = s.replace('　', ' ').trim()
            .replaceAll("[【\\[《「『].*$", "") // 尾部「　　【报名入口】」等链接/标注残留整段切掉
            .replaceAll("(?:报名|比赛时间|比赛项目|项目及|规模|关门时间).*$", "")
            .replaceAll("[（(](?:东行|西行|南行|北行)[）)]", "")
            .replaceAll("^[\\s:：、,，.。;；|｜/\\\\【】\\[\\]（）()《》「」『』-]+", "")
            .replaceAll("[\\s:：、,，.。;；|｜/\\\\【】\\[\\]（）()《》「」『』-]+$", "")
            .trim();
        // 括号不配对（如「海德三道（深圳湾体育中心」缺右括号）补齐，配对完整则保留
        if (v.contains("（") && !v.contains("）")) v = v + "）";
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
