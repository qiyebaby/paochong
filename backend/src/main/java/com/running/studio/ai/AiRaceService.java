package com.running.studio.ai;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.ai.AiModelService.Message;
import com.running.studio.common.ApiException;
import com.running.studio.race.CityCoordinates;
import com.running.studio.race.RaceFieldFormat;
import com.running.studio.race.RaceImageDownloader;
import com.running.studio.race.RaceRouteService;
import com.running.studio.race.RaceSearchService;
import com.running.studio.race.RaceSearchService.Source;
import com.running.studio.race.RaceService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 赛事助手（管理端）：自然语言找赛事、单场补全生成方案、确认后应用、对话查询。
 * 原则：只依据联网来源提取、查不到留空不编造；写入一律先生成方案/预览，
 * 管理员确认字段后才落库，并逐字段写 ai_operation_log 审计。
 * 后端校验兜底模型输出：组别只留正式组别、规模分项规则、省市垃圾值丢弃、日期逻辑校验、去重。
 */
@Service
public class AiRaceService {
    /** 可由 AI 填写/补全的赛事字段（与 RaceService.RaceInput 对齐，含简介/宣传主图/官方路线图，不含系列标识）。 */
    static final Map<String, String> FIELDS = new LinkedHashMap<>();
    static {
        FIELDS.put("name", "赛事名称");
        FIELDS.put("shortName", "简称");
        FIELDS.put("edition", "届次");
        FIELDS.put("raceDate", "比赛日期");
        FIELDS.put("startTime", "起跑时间");
        FIELDS.put("province", "省份");
        FIELDS.put("city", "城市");
        FIELDS.put("district", "区县");
        FIELDS.put("countryRegion", "国家/地区");
        FIELDS.put("startPoint", "起点");
        FIELDS.put("finishPoint", "终点");
        FIELDS.put("events", "项目组别");
        FIELDS.put("scale", "规模（人）");
        FIELDS.put("levelWa", "世界田联等级");
        FIELDS.put("levelCaa", "田协等级");
        FIELDS.put("statusOverride", "状态覆盖");
        FIELDS.put("registrationStart", "报名开始");
        FIELDS.put("registrationEnd", "报名截止");
        FIELDS.put("lotteryDate", "抽签日期");
        FIELDS.put("paymentDeadline", "缴费截止");
        FIELDS.put("entryFee", "报名费");
        FIELDS.put("officialWebsite", "官方网站");
        FIELDS.put("registrationUrl", "报名链接");
        FIELDS.put("routeMapUrl", "官方路线图");
        FIELDS.put("routePageUrl", "官网比赛路线页");
        FIELDS.put("routeDescription", "官方路线文字");
        FIELDS.put("fullRouteTrackUrl", "全马官方轨迹文件");
        FIELDS.put("halfRouteTrackUrl", "半马官方轨迹文件");
        FIELDS.put("statusNote", "状态备注");
        FIELDS.put("sourceUrl", "来源链接");
        FIELDS.put("landmark", "地标");
        FIELDS.put("elevationGain", "累计爬升");
        FIELDS.put("cutoffTime", "关门时间");
        FIELDS.put("intro", "赛事简介");
        FIELDS.put("imageUrl", "宣传主图");
    }

    /**
     * 字段映射说明（提取/聊天/Agent 共用同一份，Clark 2026-12-30）：
     * 跟 AI 说清每字段格式、示例与长度上限，AI 按映射返回，后端 validate 再兜底清洗。
     */
    static final String FIELD_MAPPING =
        "【字段映射，必须严格按格式与长度返回，超长会被后端截断或丢弃】"
        + "name 赛事官方全称含年份（如「2026横琴人寿保险横琴马拉松」，≤200字）；"
        + "shortName 简称（如「横琴马拉松」，≤100字）；edition 届次（如「第8届」，≤50字）；"
        + "raceDate/registrationStart/registrationEnd/lotteryDate/paymentDeadline 日期一律 yyyy-MM-dd（如 2026-12-27），报名须早于比赛；"
        + "startTime 起跑时间 HH:mm（如 07:30，≤20字，分枪只写第一枪）；"
        + "province 标准省名不带后缀（如 广东、北京，≤50字）；city 城市名（如 珠海，≤50字）；district 区县（如 横琴粤澳深度合作区，≤50字）；countryRegion 国家/地区（如 中国大陆，≤50字）；"
        + "startPoint/finishPoint 起终点只写地点名（如 横琴金融岛中央公园，≤200字，不要写路线串）；"
        + "events 只写正式组别顿号分隔（如「全程马拉松、半程马拉松」，欢乐跑/亲子跑不写，≤200字）；"
        + "scale 正式组别总规模整数（人）；fullScale/halfScale/tenScale 各组别人数整数，totalScale 来源总人数，含欢乐跑时 totalIncludesFunRun=true，不自行拆分；"
        + "levelWa 世界田联等级（如 金标/精英标/标牌，≤20字）；levelCaa 田协等级只写 A/B/C（≤20字）；"
        + "statusOverride 仅 延期/取消/抽签中/待缴费 之一（≤20字），正常状态不要填；"
        + "entryFee 报名费短值：全马半马不同价固定两行「全马：200元/人\\n半马：150元/人」，同价或无区分只一行「200元/人」，每行简短、总长≤50字，不要写缴费说明长句；"
        + "cutoffTime 关门时间短值：全马半马不同固定两行「全马：6小时\\n半马：3小时」（可带分如 6小时15分），无区分只一行「6小时」，总长≤50字，不要写分枪发令/终点钟点/分段关门等长说明；"
        + "elevationGain 累计爬升（如 30-50 m，≤50字）；landmark 当地地标名（如 横琴口岸，≤100字）；"
        + "intro 赛事简介一段80-120字（概括定位/历史/特色，不要罗列服务细节，不要超120字）；"
        + "不要输出 courseIntro 赛道介绍（已下线）；"
        + "officialWebsite/registrationUrl/sourceUrl 完整 http(s) 链接（≤500字）；"
        + "imageUrl 宣传主图、routeMapUrl 官方路线图只给官网图片直链（jpg/png/webp），不要网页链接；"
        + "routeMapUrl 必须从官网比赛路线页的路线图图片直链复制（页面 img 的 src 图片文件地址，搜索结果里看到图片 URL 就原样给出），路线页有路线图图片时不得省略、不得只给 routePageUrl；"
        + "【比赛路线必查】必须专门搜索并打开官网「比赛路线/赛道/路线图」页：routePageUrl 该页完整链接；"
        + "routeDescription 逐路文字路线原文分段「全程马拉松：起点—…—终点\n半程马拉松：起点—…—终点」（只写官网原文路名顺序，≤4000字，官网无文字路线则不要输出，严禁按路名推测或编造）；"
        + "fullRouteTrackUrl/halfRouteTrackUrl 仅当官网或公开页有 GPX/KML/FIT/TCX 轨迹文件下载直链时才给（链接须以 .gpx/.kml/.fit/.tcx 结尾可带参数），"
        + "没有轨迹文件就不要输出这两个字段，严禁把路线图图片/网页链接当轨迹文件、严禁编造 GPS 坐标；"
        + "statusNote 状态备注一句话（≤500字）。查不到的字段不要输出，不要编造、不要用往年数据冒充本届。";

    private static final Set<String> DATE_FIELDS = Set.of(
        "raceDate", "registrationStart", "registrationEnd", "lotteryDate", "paymentDeadline");
    private static final Set<String> URL_FIELDS = Set.of(
        "officialWebsite", "registrationUrl", "routeMapUrl", "sourceUrl", "imageUrl",
        "routePageUrl", "fullRouteTrackUrl", "halfRouteTrackUrl");
    static final Set<String> CONFIDENCES = Set.of("官方确认", "多源一致", "单一可靠", "非官方", "冲突", "暂无");
    private static final Set<String> PROVINCES = Set.of(
        "河北", "山西", "辽宁", "吉林", "黑龙江", "江苏", "浙江", "安徽", "福建", "江西", "山东", "河南",
        "湖北", "湖南", "广东", "海南", "四川", "贵州", "云南", "陕西", "甘肃", "青海", "台湾",
        "内蒙古", "广西", "西藏", "宁夏", "新疆", "北京", "天津", "上海", "重庆", "香港", "澳门");
    private static final List<String> FORMAL_EVENTS = List.of("全程马拉松", "半程马拉松", "10公里");

    public record FieldSource(String sourceUrl, String confidence) {}
    public record Candidate(Map<String, String> fields, Map<String, FieldSource> fieldSources,
                            List<String> conflicts, boolean announced, Long existingRaceId,
                            List<String> notes, String routeMapPreview) {
        Candidate(Map<String, String> fields, Map<String, FieldSource> fieldSources,
                  List<String> conflicts, boolean announced, Long existingRaceId, List<String> notes) {
            this(fields, fieldSources, conflicts, announced, existingRaceId, notes, null);
        }
        /** 前端展示用：校验说明合并为一句。 */
        @JsonProperty public String note() { return notes == null ? "" : String.join("；", notes); }
    }
    public record SearchOutcome(String prompt, Map<String, Object> intent, List<Candidate> races,
                                List<Source> sources, int total, int newCount, int existingCount,
                                int announcedCount, String message) {
        @JsonProperty public int sourceCount() { return sources == null ? 0 : sources.size(); }
        @JsonProperty public int identifiedCount() { return total; }
        @JsonProperty public int confirmedCount() { return announcedCount; }
        @JsonProperty public int pendingCount() { return newCount; }
    }
    public record Row(String field, String label, String current, String suggested,
                      String sourceUrl, String confidence, String status,
                      String preview, String previewNote) {
        Row(String field, String label, String current, String suggested,
            String sourceUrl, String confidence, String status) {
            this(field, label, current, suggested, sourceUrl, confidence, status, null, null);
        }
    }
    public record CompleteOutcome(String token, long raceId, String raceName, List<Row> rows,
                                  List<String> conflicts, List<Source> sources, String message,
                                  String expiresAt) {
        @JsonProperty public String proposalToken() { return token; }
    }
    public record ApplyOutcome(boolean applied, boolean alreadyApplied, long raceId,
                               List<String> changedFields, String message) {
        @JsonProperty public List<String> appliedFields() { return changedFields; }
    }
    public record CreateOutcome(boolean created, boolean duplicate, boolean updated, Long raceId,
                                Long existingRaceId, List<String> changedFields,
                                List<String> notes, String message) {}
    public record ChatOutcome(String reply, String action, Map<String, Object> data,
                              CompleteOutcome proposal, SearchOutcome search) {
        @JsonProperty public String proposalToken() { return proposal == null ? null : proposal.token(); }
        @JsonProperty public List<Row> rows() { return proposal == null ? null : proposal.rows(); }
        @JsonProperty public List<Candidate> races() { return search == null ? null : search.races(); }
    }
    public record LogEntry(long id, long actorId, String action, Long raceId, String field,
                           String oldValue, String newValue, String sourceUrl, String detail,
                           String createdAt) {
        @JsonProperty public String fieldName() { return field; }
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final AiModelService model;
    private final RaceService races;
    private final RaceSearchService raceSearch;
    private final RaceRouteService routes;
    private final RaceImageDownloader images;

    @org.springframework.beans.factory.annotation.Autowired
    public AiRaceService(JdbcTemplate jdbc, ObjectMapper json, AiModelService model,
                         RaceService races, RaceSearchService raceSearch,
                         RaceRouteService routes, RaceImageDownloader images) {
        this.jdbc = jdbc;
        this.json = json;
        this.model = model;
        this.races = races;
        this.raceSearch = raceSearch;
        this.routes = routes;
        this.images = images;
    }

    /** 测试构造：图片下载/官方图写入可空（相关路径自动跳过下载、保留原链接）。 */
    AiRaceService(JdbcTemplate jdbc, ObjectMapper json, AiModelService model,
                  RaceService races, RaceSearchService raceSearch) {
        this(jdbc, json, model, races, raceSearch, null, null);
    }

    // ================= 自然语言找赛事 =================

    public SearchOutcome search(String prompt, String modelOverride) {
        return search(prompt, modelOverride, null);
    }

    /**
     * 智能检索：优先 AI 自带联网（web_search 自主搜索+打开官网，一次提取全部字段含简介/图片）；
     * 中转不支持 web_search（或联网未识别到赛事）时降级后端多引擎检索+模型提取兜底。
     * 过程事件（搜索关键词/打开页面）经 onEvent 流式回调前端。
     */
    public SearchOutcome search(String prompt, String modelOverride,
                                Consumer<AiModelService.WebEvent> onEvent) {
        if (prompt == null || prompt.isBlank()) throw new ApiException(400, "请先描述要找的赛事");
        String ask = prompt.trim();
        // ---- 路径一：AI 自带联网 ----
        AiModelService.JsonWebResult web = model.chatJsonWeb(List.of(
            Message.system(extractionRules(true)
                + "输出 JSON：{\"races\":[{\"fields\":{字段:值},\"fullScale\":全程规模或null,\"halfScale\":半程规模或null,"
                + "\"tenScale\":10公里规模或null,\"totalScale\":总规模或null,\"totalIncludesFunRun\":总规模是否含欢乐跑等非正式组别,"
                + "\"fieldSources\":{\"字段\":{\"sourceUrl\":\"来源URL\",\"confidence\":\"官方确认/多源一致/单一可靠/非官方/冲突/暂无\"}},"
                + "\"conflicts\":[\"冲突说明\"],\"announced\":是否已有官方公告确认该届次}]}。"
                + "只收录与需求匹配的赛事；同一城市同一年多场不同赛事分别列出，不要合并；同一场不要重复。"),
            Message.user("管理员需求：" + ask
                + "\n请联网搜索并打开组委会官网/田协/政府体育局等官方页面核实后提取，不要凭记忆作答。")),
            modelOverride, onEvent);
        if (web.webSearchUsed()) {
            List<Candidate> candidates = candidatesOf(web.node());
            if (!candidates.isEmpty()) {
                List<Source> sources = citationSources(web.citations());
                int existingCount = (int) candidates.stream().filter(c -> c.existingRaceId() != null).count();
                int announcedCount = (int) candidates.stream().filter(Candidate::announced).count();
                String message = "AI 联网检索共找到 " + candidates.size() + " 场（库中已有 " + existingCount
                    + " 场、新增候选 " + (candidates.size() - existingCount) + " 场、已官宣 " + announcedCount
                    + " 场），请核对字段与来源后逐场确认入库";
                return new SearchOutcome(ask, Map.of("mode", "AI联网"), candidates, sources,
                    candidates.size(), candidates.size() - existingCount, existingCount,
                    announcedCount, message);
            }
            // AI 联网未识别到赛事：继续后端检索兜底，不直接报空。
        }
        // ---- 路径二：后端多引擎检索兜底（中转不支持 web_search / 非 Responses 形式 / 联网无结果）----
        return searchViaBackend(ask, modelOverride, web.webSearchUsed());
    }

    private List<Candidate> candidatesOf(JsonNode extracted) {
        List<RaceService.Race> existing = races.adminList(null);
        List<Candidate> candidates = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        JsonNode raceArray = extracted == null ? null
            : extracted.isArray() ? extracted : extracted.get("races");
        if (raceArray != null && raceArray.isArray()) {
            for (JsonNode item : raceArray) {
                Candidate candidate = toCandidate(item, existing);
                if (candidate == null) continue;
                String key = coreName(candidate.fields().get("name")) + "|"
                    + candidate.fields().getOrDefault("raceDate", "");
                if (!seen.add(key)) continue;
                candidates.add(candidate);
            }
        }
        return candidates;
    }

    /** AI 引用来源 → 统一 Source 列表（官方域名启发式标注）。 */
    static List<Source> citationSources(List<AiModelService.Citation> citations) {
        List<Source> sources = new ArrayList<>();
        if (citations == null) return sources;
        for (AiModelService.Citation c : citations) {
            String host = hostOf(c.url());
            sources.add(new Source(c.title() == null || c.title().isBlank() ? host : c.title(),
                c.url(), host, isOfficialHost(host), ""));
        }
        return sources;
    }

    static String hostOf(String url) {
        try {
            String host = java.net.URI.create(url).getHost();
            return host == null ? "" : host;
        } catch (Exception e) {
            return "";
        }
    }

    static boolean isOfficialHost(String host) {
        String h = host == null ? "" : host.toLowerCase();
        return h.endsWith(".gov.cn") || h.contains("athletics.org.cn")
            || h.contains("chinamarathon") || h.endsWith(".org.cn") || h.contains("marathon");
    }

    /** 后端检索兜底：意图解析→多引擎搜索→抓正文→模型提取（原有逻辑）。 */
    private SearchOutcome searchViaBackend(String ask, String modelOverride, boolean webTried) {
        JsonNode intentNode = model.chatJson(List.of(
            Message.system("你是马拉松赛事检索意图解析器。把管理员的自然语言需求解析为 JSON，只输出 JSON，不要解释。"
                + "格式：{\"year\":2027或null,\"province\":\"省份或null\",\"city\":\"城市或null\",\"month\":3或null,"
                + "\"type\":\"全程/半程/10公里或null\",\"queries\":[\"中文搜索词1\",\"搜索词2\"]}。"
                + "queries 给 2-4 条适合搜索引擎的中文查询词，包含年份/地区/马拉松/官方/报名等关键词，"
                + "优先能找到组委会官网、田协、政府体育局的查询词。今天是 " + today() + "。"),
            Message.user(ask)), modelOverride);
        Map<String, Object> intent = new LinkedHashMap<>();
        List<String> queries = new ArrayList<>();
        if (intentNode != null && intentNode.isObject()) {
            intent.put("year", intOrNull(intentNode.get("year")));
            intent.put("province", textOrNull(intentNode.get("province")));
            intent.put("city", textOrNull(intentNode.get("city")));
            intent.put("month", intOrNull(intentNode.get("month")));
            intent.put("type", textOrNull(intentNode.get("type")));
            JsonNode qs = intentNode.get("queries");
            if (qs != null && qs.isArray())
                for (JsonNode q : qs) {
                    String query = q.asText("").trim();
                    if (!query.isBlank() && query.length() <= 80 && queries.size() < 4) queries.add(query);
                }
        }
        if (queries.isEmpty()) queries.add(ask + " 马拉松 官方 报名");
        intent.put("mode", webTried ? "AI联网无结果，后端检索兜底" : "后端检索兜底（中转不支持 AI 联网）");

        LinkedHashMap<String, Source> sourceMap = new LinkedHashMap<>();
        for (String query : queries)
            for (Source s : raceSearch.webSearch(query, 8)) sourceMap.putIfAbsent(s.url(), s);
        List<Source> sources = sourceMap.values().stream()
            .sorted(Comparator.comparing(Source::official).reversed()).limit(16).toList();
        if (sources.isEmpty())
            return new SearchOutcome(ask, intent, List.of(), List.of(), 0, 0, 0, 0,
                "联网搜索没有找到相关页面（可能网络受限或需求太窄），换个说法或稍后重试");

        String bundle = sourceBundle(sources, 6, 4000);
        JsonNode extracted = model.chatJson(List.of(
            Message.system(extractionRules(false)
                + "输出 JSON：{\"races\":[{\"fields\":{字段:值},\"fullScale\":全程规模或null,\"halfScale\":半程规模或null,"
                + "\"tenScale\":10公里规模或null,\"totalScale\":总规模或null,\"totalIncludesFunRun\":总规模是否含欢乐跑等非正式组别,"
                + "\"fieldSources\":{\"字段\":{\"sourceUrl\":\"来源URL\",\"confidence\":\"官方确认/多源一致/单一可靠/非官方/冲突/暂无\"}},"
                + "\"conflicts\":[\"冲突说明\"],\"announced\":是否已有官方公告确认该届次}]}。"
                + "只收录与需求匹配的赛事；同一城市同一年多场不同赛事分别列出，不要合并；同一场不要重复。"),
            Message.user("管理员需求：" + ask + "\n解析意图：" + intent + "\n\n联网来源：\n" + bundle)), modelOverride);

        List<Candidate> candidates = candidatesOf(extracted);
        int existingCount = (int) candidates.stream().filter(c -> c.existingRaceId() != null).count();
        int announcedCount = (int) candidates.stream().filter(Candidate::announced).count();
        String message = candidates.isEmpty()
            ? "找到了 " + sources.size() + " 个来源页面，但未能从中确认出符合需求的赛事，可换个说法重试"
            : "共找到 " + candidates.size() + " 场（库中已有 " + existingCount + " 场、新增候选 "
                + (candidates.size() - existingCount) + " 场、已官宣 " + announcedCount
                + " 场），请核对字段与来源后逐场确认入库";
        return new SearchOutcome(ask, intent, candidates, sources, candidates.size(),
            candidates.size() - existingCount, existingCount, announcedCount, message);
    }

    private Candidate toCandidate(JsonNode item, List<RaceService.Race> existing) {
        if (item == null || !item.isObject()) return null;
        Map<String, String> raw = rawFields(item.get("fields"));
        if (raw.getOrDefault("name", "").isBlank()) return null;
        Validated validated = validate(raw, intOrNull(item.get("fullScale")), intOrNull(item.get("halfScale")),
            intOrNull(item.get("tenScale")), intOrNull(item.get("totalScale")),
            item.path("totalIncludesFunRun").asBoolean(false));
        if (validated.fields().getOrDefault("name", "").isBlank()) return null;
        List<String> conflicts = new ArrayList<>();
        JsonNode conflictNode = item.get("conflicts");
        if (conflictNode != null && conflictNode.isArray())
            for (JsonNode c : conflictNode) if (!c.asText("").isBlank()) conflicts.add(c.asText().trim());
        Long existingId = findExistingId(existing, validated.fields().get("name"),
            validated.fields().get("raceDate"), validated.fields().get("city"));
        EnrichResult enriched = enrichRouteMap(validated.fields());
        List<String> notes = new ArrayList<>(validated.notes());
        if (enriched.note() != null) notes.add(enriched.note());
        return new Candidate(enriched.fields(), fieldSources(item.get("fieldSources"), enriched.fields()),
            conflicts, item.path("announced").asBoolean(false), existingId, notes, enriched.preview());
    }

    // ================= 单场补全：生成方案 =================

    public CompleteOutcome complete(long raceId, long actor, String modelOverride) {
        return complete(raceId, actor, modelOverride, null);
    }

    /**
     * 单场补全：优先 AI 自带联网（搜索+打开官网提取全部字段含简介/宣传图/路线图/逐路文字/轨迹文件）；
     * 中转不支持 web_search 或联网未提取到字段时，降级后端规则检索+模型提取兜底。
     */
    public CompleteOutcome complete(long raceId, long actor, String modelOverride,
                                    Consumer<AiModelService.WebEvent> onEvent) {
        Map<String, Object> row = raceRow(raceId);
        Map<String, String> current = rowFields(row);
        String name = current.getOrDefault("name", "");
        int year = yearOf(current.get("raceDate"), name);
        // 宣传图现值可能是 data URI，不进提示词/对比表原文，只标已有/无。
        String existingImage = str(row.get("image_url"));
        boolean hasImage = existingImage != null && !existingImage.isBlank();

        Map<String, String> suggested = Map.of();
        Map<String, FieldSource> sourcesByField = Map.of();
        List<String> conflicts = new ArrayList<>();
        List<Source> sources = List.of();
        String pathNote = "";

        // ---- 路径一：AI 自带联网 ----
        AiModelService.JsonWebResult web = model.chatJsonWeb(List.of(
            Message.system(extractionRules(true)
                + "输出 JSON：{\"fields\":{字段:值},\"fullScale\":null,\"halfScale\":null,\"tenScale\":null,"
                + "\"totalScale\":null,\"totalIncludesFunRun\":false,"
                + "\"fieldSources\":{\"字段\":{\"sourceUrl\":\"来源URL\",\"confidence\":\"官方确认/多源一致/单一可靠/非官方/冲突/暂无\"}},"
                + "\"conflicts\":[\"与现有数据或来源之间的冲突说明\"]}。"
                + "只提取这一场赛事（注意年份/届次不要串到其他年份）；查不到的字段不要输出。"),
            Message.user("现有赛事数据：" + current + "（宣传主图：" + (hasImage ? "已有" : "无") + "）"
                + "\n请联网搜索 " + year + " 年「" + name + "」并打开组委会官网/田协/政府体育局官方页面，"
                + "对照赛事表全部字段尽量查全（含赛事简介、宣传主图、官方路线图、官网比赛路线页逐路文字与官方轨迹文件），不要凭记忆作答。")),
            modelOverride, onEvent);
        if (web.webSearchUsed()) {
            Extracted extracted = extractedOf(web.node(), Map.of(), "");
            if (!extracted.suggested().isEmpty()) {
                suggested = extracted.suggested();
                sourcesByField = extracted.sourcesByField();
                conflicts.addAll(extracted.conflicts());
                sources = citationSources(web.citations());
                pathNote = "AI 联网补全：";
            }
        }
        // ---- 路径二：后端规则检索兜底 ----
        if (suggested.isEmpty()) {
            List<String> knownDates = races.adminList(null).stream()
                .filter(r -> coreName(r.name()).equals(coreName(name)) && r.raceDate() != null)
                .map(r -> r.raceDate().toString()).toList();
            RaceSearchService.SearchResult rule = null;
            String ruleNote = web.webSearchUsed()
                ? "AI 联网未提取到可补全字段，已改用后端检索兜底。"
                : "中转不支持 AI 联网，已用后端检索兜底。";
            try {
                rule = raceSearch.search(new RaceSearchService.SearchInput(name, current.get("city"),
                    current.get("province"), year, current.get("raceDate"), knownDates));
            } catch (Exception error) {
                ruleNote += "规则检索未完成（" + AiModelService.abbreviate(error.getMessage(), 60) + "）。";
            }
            List<Source> ruleSources = new ArrayList<>();
            Map<String, String> ruleFields = Map.of();
            if (rule != null) {
                ruleSources.addAll(rule.sources());
                for (Source src : rule.candidates())
                    if (ruleSources.stream().noneMatch(x -> x.url().equals(src.url()))) ruleSources.add(src);
                ruleFields = rule.fields() == null ? Map.of() : rule.fields();
            }
            sources = ruleSources.stream().limit(12).toList();
            if (!sources.isEmpty() || !ruleFields.isEmpty()) {
                String bundle = sourceBundle(sources, 5, 4000);
                JsonNode node = model.chatJson(List.of(
                    Message.system(extractionRules(false)
                        + "输出 JSON：{\"fields\":{字段:值},\"fullScale\":null,\"halfScale\":null,\"tenScale\":null,"
                        + "\"totalScale\":null,\"totalIncludesFunRun\":false,"
                        + "\"fieldSources\":{\"字段\":{\"sourceUrl\":\"来源URL\",\"confidence\":\"官方确认/多源一致/单一可靠/非官方/冲突/暂无\"}},"
                        + "\"conflicts\":[\"与现有数据或来源之间的冲突说明\"]}。"
                        + "只提取这一场赛事（注意年份/届次不要串到其他年份）；来源里没有的字段不要输出。"),
                    Message.user("现有赛事数据：" + current + "\n规则检索已解析字段（可作参考，仍以来源为准）："
                        + ruleFields + "\n\n联网来源：\n" + bundle)), modelOverride);
                Extracted extracted = extractedOf(node, ruleFields,
                    ruleFields.getOrDefault("sourceUrl", ""));
                suggested = extracted.suggested();
                sourcesByField = extracted.sourcesByField();
                conflicts.addAll(extracted.conflicts());
            }
            pathNote = ruleNote;
        }

        EnrichResult enriched = enrichRouteMap(suggested);
        suggested = enriched.fields();
        if (enriched.note() != null) conflicts.add(enriched.note());
        Map<String, String> currentForRows = new LinkedHashMap<>(current);
        if (hasImage) currentForRows.put("imageUrl", "（已有宣传图）");
        List<Row> rows = new ArrayList<>();
        for (String field : FIELDS.keySet()) {
            String suggestion = suggested.get(field);
            if (suggestion == null || suggestion.isBlank()) continue;
            String cur = currentForRows.getOrDefault(field, "");
            String status = cur.isBlank() ? "补全" : cur.equals(suggestion) ? "一致" : "冲突";
            FieldSource fs = sourcesByField.getOrDefault(field, new FieldSource("", "暂无"));
            rows.add(new Row(field, FIELDS.get(field), cur, suggestion, fs.sourceUrl(), fs.confidence(), status,
                "routeMapUrl".equals(field) ? enriched.preview() : null,
                "routeMapUrl".equals(field) ? enriched.note() : null));
        }

        String token = UUID.randomUUID().toString();
        Instant expiresAt = Instant.now().plusSeconds(24 * 3600);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("raceId", raceId);
        payload.put("suggested", suggested);
        Map<String, Object> fsPayload = new LinkedHashMap<>();
        sourcesByField.forEach((k, v) -> fsPayload.put(k,
            Map.of("sourceUrl", v.sourceUrl() == null ? "" : v.sourceUrl(), "confidence", v.confidence())));
        payload.put("fieldSources", fsPayload);
        payload.put("conflicts", conflicts);
        try {
            jdbc.update("INSERT INTO ai_proposal(token,actor_id,race_id,payload,status,expires_at) VALUES(?,?,?,?,?,?)",
                token, actor, raceId, json.writeValueAsString(payload), "PENDING", Timestamp.from(expiresAt));
        } catch (Exception error) {
            throw new ApiException(500, "补全方案保存失败，请重试");
        }
        long fill = rows.stream().filter(r -> "补全".equals(r.status())).count();
        long clash = rows.stream().filter(r -> "冲突".equals(r.status())).count();
        String message = pathNote + (rows.isEmpty()
            ? "联网来源里没有找到可补全的字段，现有数据保持不变"
            : "已生成补全方案：可补全 " + fill + " 项、与现有数据冲突 " + clash
                + " 项，勾选确认后应用（方案 24 小时内有效）");
        return new CompleteOutcome(token, raceId, name, rows, conflicts, sources, message, expiresAt.toString());
    }


    /** 路线图补全结果：fields 为补全后字段，preview 为确认卡预览缩略图，note 为抓取失败原因（不静默）。 */
    record EnrichResult(Map<String, String> fields, String preview, String note) {}

    /**
     * 官方路线图补全（检索/补全/批量/入库候选共用）：
     * AI 给了直链就带官网页 Referer 下载校验并生成预览（官网图片 CDN 防盗链，
     * 直链在确认卡浏览器里会被 403 挡住）；只给了比赛路线页就后端抓页挑图补直链+预览；
     * 抓不到把原因带回界面说明，左区改显路线文字。
     */
    EnrichResult enrichRouteMap(Map<String, String> suggested) {
        if (suggested == null || suggested.isEmpty())
            return new EnrichResult(suggested == null ? Map.of() : suggested, null, null);
        if (images == null) return new EnrichResult(suggested, null, null);
        String page = firstHttp(suggested.get("routePageUrl"), suggested.get("officialWebsite"),
            suggested.get("sourceUrl"));
        String direct = suggested.getOrDefault("routeMapUrl", "");
        if (!direct.isBlank() && isHttp(direct)) {
            RaceImageDownloader.Result r = images.download(direct.trim(), page);
            if (r.ok()) return new EnrichResult(suggested, RaceImageDownloader.previewOf(r), null);
            // AI 直链下不来时再抓路线页挑图兜底，挑中替换直链。
            if (page != null && isHttp(suggested.get("routePageUrl"))) {
                RaceImageDownloader.RouteMapFound found = images.findRouteMap(suggested.get("routePageUrl"));
                if (found.url() != null) {
                    Map<String, String> out = new LinkedHashMap<>(suggested);
                    out.put("routeMapUrl", found.url());
                    return new EnrichResult(out, found.preview(),
                        "AI 给的路线图直链下载失败（" + r.note() + "），已从官网比赛路线页抓到路线图替换");
                }
            }
            return new EnrichResult(suggested, null, "官方路线图" + r.note());
        }
        if (page == null || !isHttp(suggested.get("routePageUrl")))
            return new EnrichResult(suggested, null,
                suggested.getOrDefault("routeDescription", "").isBlank() ? null
                    : "AI 未给官网比赛路线页链接，未能抓官方路线图，左区将显示路线文字");
        RaceImageDownloader.RouteMapFound found = images.findRouteMap(suggested.get("routePageUrl"));
        if (found.url() == null) return new EnrichResult(suggested, null, found.note());
        Map<String, String> out = new LinkedHashMap<>(suggested);
        out.put("routeMapUrl", found.url());
        return new EnrichResult(out, found.preview(), null);
    }

    private static String firstHttp(String... urls) {
        for (String u : urls) if (isHttp(u)) return u.trim();
        return null;
    }

    private record Extracted(Map<String, String> suggested,
                             Map<String, FieldSource> sourcesByField, List<String> conflicts) {}

    /** 模型提取 JSON → 校验后建议字段（规则字段兜底合并：模型没给、规则解析到的补上）。 */
    private Extracted extractedOf(JsonNode node, Map<String, String> ruleFields, String ruleSourceUrl) {
        Map<String, String> raw = rawFields(node == null ? null : node.get("fields"));
        Map<String, FieldSource> mergedSources = new LinkedHashMap<>(
            fieldSources(node == null ? null : node.get("fieldSources"), raw));
        for (var e : ruleFields.entrySet()) {
            if (FIELDS.containsKey(e.getKey()) && !raw.containsKey(e.getKey())
                    && e.getValue() != null && !e.getValue().isBlank()) {
                raw.put(e.getKey(), e.getValue());
                mergedSources.putIfAbsent(e.getKey(), new FieldSource(ruleSourceUrl, "单一可靠"));
            }
        }
        Validated validated = validate(raw, intOrNull(node == null ? null : node.get("fullScale")),
            intOrNull(node == null ? null : node.get("halfScale")),
            intOrNull(node == null ? null : node.get("tenScale")),
            intOrNull(node == null ? null : node.get("totalScale")),
            node != null && node.path("totalIncludesFunRun").asBoolean(false));
        List<String> conflicts = new ArrayList<>(validated.notes());
        JsonNode conflictNode = node == null ? null : node.get("conflicts");
        if (conflictNode != null && conflictNode.isArray())
            for (JsonNode c : conflictNode) if (!c.asText("").isBlank()) conflicts.add(c.asText().trim());
        Map<String, FieldSource> byField = new LinkedHashMap<>();
        for (String field : validated.fields().keySet())
            byField.put(field, mergedSources.getOrDefault(field, new FieldSource("", "暂无")));
        return new Extracted(validated.fields(), byField, conflicts);
    }

    /**
     * 后台赛事检索检查（赛事维护弹窗/单场检查/批量检查共用）：优先 AI 自带联网提取全部字段，
     * 无 AI 配置或中转不支持 web_search 时保持后端多引擎检索；AI 字段为空时后端结果合并兜底。
     * 返回结构与原 RaceSearchService.SearchResult 一致，前端赋值逻辑不变。
     */
    public RaceSearchService.SearchResult adminSearchCheck(RaceSearchService.SearchInput in,
                                                           String modelOverride) {
        if (in == null || in.name() == null || in.name().isBlank())
            throw new ApiException(400, "请先填写赛事名称再检索");
        if (model == null || !model.isConfigured()) return raceSearch.search(in);
        int year = in.year() != null ? in.year() : today().getYear();
        AiModelService.JsonWebResult web;
        try {
            web = model.chatJsonWeb(List.of(
                Message.system(extractionRules(true)
                    + "输出 JSON：{\"fields\":{字段:值},\"fullScale\":null,\"halfScale\":null,\"tenScale\":null,"
                    + "\"totalScale\":null,\"totalIncludesFunRun\":false,"
                    + "\"fieldSources\":{\"字段\":{\"sourceUrl\":\"来源URL\",\"confidence\":\"官方确认/多源一致/单一可靠/非官方/冲突/暂无\"}},"
                    + "\"conflicts\":[\"冲突说明\"]}。只提取这一场赛事，查不到的字段不要输出。"),
                Message.user("请联网搜索 " + year + " 年「" + in.name().trim() + "」"
                    + (in.city() == null || in.city().isBlank() ? "" : "（" + in.city() + "）")
                    + "，打开组委会官网/田协/政府体育局官方页面，对照赛事表全部字段尽量查全"
                    + "（含赛事简介、宣传主图、官方路线图、官网比赛路线页逐路文字与官方轨迹文件），不要凭记忆作答。")),
                modelOverride, null);
        } catch (ApiException error) {
            // AI 调用失败不阻断检索检查：降级后端检索并在 note 说明。
            RaceSearchService.SearchResult fallback = raceSearch.search(in);
            return new RaceSearchService.SearchResult(fallback.fields(), fallback.sources(),
                fallback.candidates(), fallback.message(), fallback.verifiedAt(), fallback.engines(),
                "AI 联网失败（" + AiModelService.abbreviate(error.getMessage(), 80) + "），已用后端检索兜底。"
                    + (fallback.note() == null ? "" : fallback.note()));
        }
        if (!web.webSearchUsed()) {
            RaceSearchService.SearchResult fallback = raceSearch.search(in);
            return new RaceSearchService.SearchResult(fallback.fields(), fallback.sources(),
                fallback.candidates(), fallback.message(), fallback.verifiedAt(), fallback.engines(),
                "中转不支持 AI 联网，已用后端检索兜底。"
                    + (fallback.note() == null ? "" : fallback.note()));
        }
        Extracted extracted = extractedOf(web.node(), Map.of(), "");
        EnrichResult enriched = enrichRouteMap(extracted.suggested());
        Map<String, String> fields = new LinkedHashMap<>(enriched.fields());
        List<Source> sources = citationSources(web.citations());
        List<RaceSearchService.EngineStatus> engines = new ArrayList<>(List.of(
            new RaceSearchService.EngineStatus("AI联网", "成功",
                "引用来源 " + sources.size() + " 个，提取字段 " + fields.size() + " 项")));
        String note = extracted.conflicts().isEmpty() ? "" : String.join("；", extracted.conflicts());
        if (enriched.note() != null) note = note.isBlank() ? enriched.note() : note + "；" + enriched.note();
        if (fields.isEmpty()) {
            RaceSearchService.SearchResult fallback = raceSearch.search(in);
            fields.putAll(fallback.fields());
            engines.addAll(fallback.engines());
            note = ("AI 联网未提取到字段，已合并后端检索兜底。" + note).trim();
            if (sources.isEmpty()) sources = fallback.sources();
            return new RaceSearchService.SearchResult(fields, sources, fallback.candidates(),
                fallback.message(), today().toString(), engines, note);
        }
        if (!fields.containsKey("sourceUrl") && !sources.isEmpty())
            fields.put("sourceUrl", sources.get(0).url());
        return new RaceSearchService.SearchResult(fields, sources, sources,
            "AI 联网检索到 " + fields.size() + " 个字段（来源 " + sources.size()
                + " 个），已填入表单，保存前请核对",
            today().toString(), engines, note);
    }

    // ================= 应用方案 / 新建入库 =================

    @Transactional
    public ApplyOutcome apply(String token, List<String> fields, long actor) {
        if (token == null || token.isBlank()) throw new ApiException(400, "缺少方案标识");
        var rows = jdbc.queryForList("SELECT * FROM ai_proposal WHERE token=?", token.trim());
        if (rows.isEmpty()) throw new ApiException(404, "补全方案不存在，请重新生成");
        Map<String, Object> proposal = rows.get(0);
        if (((Number) proposal.get("actor_id")).longValue() != actor)
            throw new ApiException(403, "该补全方案不属于当前管理员，请重新生成");
        long raceId = ((Number) proposal.get("race_id")).longValue();
        String status = String.valueOf(proposal.get("status"));
        if ("APPLIED".equals(status))
            return new ApplyOutcome(false, true, raceId, List.of(), "该方案已应用过，未重复写入");
        Instant expiresAt = instantOf(proposal.get("expires_at"));
        if (!"PENDING".equals(status) || (expiresAt != null && expiresAt.isBefore(Instant.now()))) {
            jdbc.update("UPDATE ai_proposal SET status='EXPIRED' WHERE token=? AND status='PENDING'", token.trim());
            throw new ApiException(409, "补全方案已过期，请重新生成后再应用");
        }
        if (fields == null || fields.isEmpty()) throw new ApiException(400, "请至少勾选一个要应用的字段");

        JsonNode payload;
        try { payload = json.readTree(String.valueOf(proposal.get("payload"))); }
        catch (Exception error) { throw new ApiException(500, "补全方案数据损坏，请重新生成"); }
        Map<String, String> suggested = rawFields(payload.get("suggested"));
        Map<String, FieldSource> sourcesByField = fieldSources(payload.get("fieldSources"), suggested);

        Map<String, Object> row = raceRow(raceId);
        Map<String, String> current = rowFields(row);
        Map<String, String> merged = new LinkedHashMap<>(current);
        List<String> confirmed = new ArrayList<>();
        for (String field : new LinkedHashSet<>(fields)) {
            if (!FIELDS.containsKey(field) || !suggested.containsKey(field)) continue;
            merged.put(field, suggested.get(field));
            confirmed.add(field);
        }
        if (confirmed.isEmpty()) throw new ApiException(400, "勾选的字段不在方案中，请重新生成方案");
        Validated validated = validate(merged, null, null, null, null, false);
        Map<String, String> finalFields = new LinkedHashMap<>(current);
        for (String field : confirmed)
            if (validated.fields().containsKey(field)) finalFields.put(field, validated.fields().get(field));

        List<String> imageNotes = new ArrayList<>();
        PreparedImages prep = prepareImages(finalFields, new LinkedHashSet<>(confirmed), imageNotes);
        races.adminUpdate(raceId, toInput(finalFields,
            prep.imageValue() != null ? prep.imageValue() : str(row.get("image_url")),
            str(row.get("series_key"))));
        if (confirmed.contains("routeMapUrl"))
            writeRouteOfficial(raceId, finalFields, prep.routeOfficialValue(), imageNotes);
        writeOfficialTracks(raceId, finalFields, new LinkedHashSet<>(confirmed), imageNotes);
        Map<String, String> after = rowFields(raceRow(raceId));
        List<String> changed = new ArrayList<>();
        for (String field : confirmed) {
            String oldValue = current.getOrDefault(field, "");
            String newValue = after.getOrDefault(field, "");
            if (!oldValue.equals(newValue)) changed.add(field);
            FieldSource fs = sourcesByField.getOrDefault(field, new FieldSource("", "暂无"));
            log(actor, "APPLY", raceId, field, oldValue, newValue, fs.sourceUrl(),
                "AI 补全方案应用（可信度：" + fs.confidence() + "）");
        }
        jdbc.update("UPDATE ai_proposal SET status='APPLIED',applied_at=CURRENT_TIMESTAMP WHERE token=?",
            token.trim());
        String applyMessage = changed.isEmpty() ? "方案已应用，所选字段与现有数据一致、无实际变更"
            : "已应用 " + changed.size() + " 个字段的变更";
        if (!imageNotes.isEmpty()) applyMessage += "；" + String.join("；", imageNotes);
        return new ApplyOutcome(true, false, raceId, changed, applyMessage);
    }

    @Transactional
    public CreateOutcome create(Map<String, String> fields, long actor) {
        if (fields == null || fields.isEmpty()) throw new ApiException(400, "缺少赛事字段");
        Map<String, String> raw = new LinkedHashMap<>(fields);
        Integer full = parseInt(raw.remove("fullScale"));
        Integer half = parseInt(raw.remove("halfScale"));
        Integer ten = parseInt(raw.remove("tenScale"));
        Integer total = parseInt(raw.remove("totalScale"));
        boolean includesFun = Boolean.parseBoolean(raw.remove("totalIncludesFunRun"));
        String seriesKey = raw.remove("seriesKey");
        Validated validated = validate(raw, full, half, ten, total, includesFun);
        Map<String, String> clean = validated.fields();
        if (clean.getOrDefault("name", "").isBlank())
            throw new ApiException(400, "赛事名称必填");
        Long duplicateId = findDuplicateId(races.adminList(null), clean.get("name"), clean.get("raceDate"));
        if (duplicateId != null) {
            // 一键入库已有赛事：自动替换更新查到的可信字段，未查到的不清空
            Map<String, Object> row = raceRow(duplicateId);
            Map<String, String> current = rowFields(row);
            Map<String, String> merged = new LinkedHashMap<>(current);
            clean.forEach((k, v) -> { if (v != null && !v.isBlank()) merged.put(k, v); });
            List<String> imageNotes = new ArrayList<>();
            PreparedImages prep = prepareImages(merged, clean.keySet(), imageNotes);
            races.adminUpdate(duplicateId, toInput(merged,
                prep.imageValue() != null ? prep.imageValue() : str(row.get("image_url")),
                str(row.get("series_key"))));
            if (clean.containsKey("routeMapUrl"))
                writeRouteOfficial(duplicateId, merged, prep.routeOfficialValue(), imageNotes);
            writeOfficialTracks(duplicateId, merged, clean.keySet(), imageNotes);
            Map<String, String> after = rowFields(raceRow(duplicateId));
            List<String> changed = new ArrayList<>();
            for (String field : FIELDS.keySet()) {
                String oldValue = current.getOrDefault(field, "");
                String newValue = after.getOrDefault(field, "");
                if (!oldValue.equals(newValue)) {
                    changed.add(field);
                    log(actor, "UPDATE", duplicateId, field, oldValue, newValue,
                        clean.getOrDefault("sourceUrl", ""), "AI 检索一键入库自动替换");
                }
            }
            List<String> notes = new ArrayList<>(validated.notes()); notes.addAll(imageNotes);
            return new CreateOutcome(false, true, true, duplicateId, duplicateId, changed, notes,
                changed.isEmpty() ? "库中已有该赛事（ID " + duplicateId + "），数据一致无变更"
                    : "库中已有该赛事（ID " + duplicateId + "），已自动替换更新 " + changed.size() + " 个字段"
                        + (imageNotes.isEmpty() ? "" : "；" + String.join("；", imageNotes)));
        }
        List<String> imageNotes = new ArrayList<>();
        PreparedImages prep = prepareImages(clean, clean.keySet(), imageNotes);
        long raceId = races.adminCreate(toInput(clean, prep.imageValue(),
            seriesKey == null || seriesKey.isBlank() ? null : seriesKey.trim()));
        writeRouteOfficial(raceId, clean, prep.routeOfficialValue(), imageNotes);
        writeOfficialTracks(raceId, clean, clean.keySet(), imageNotes);
        Map<String, String> after = rowFields(raceRow(raceId));
        for (String field : FIELDS.keySet()) {
            String value = after.getOrDefault(field, "");
            if (!value.isBlank())
                log(actor, "CREATE", raceId, field, "", value, clean.getOrDefault("sourceUrl", ""),
                    "AI 检索候选确认入库");
        }
        if (clean.containsKey("imageUrl"))
            log(actor, "CREATE", raceId, "imageUrl", "", clean.get("imageUrl"),
                clean.getOrDefault("sourceUrl", ""), "AI 检索候选确认入库（宣传主图）");
        List<String> notes = new ArrayList<>(validated.notes());
        notes.addAll(imageNotes);
        return new CreateOutcome(true, false, false, raceId, null, List.of(), notes,
            "赛事已入库（ID " + raceId + "）"
                + (imageNotes.isEmpty() ? "" : "；" + String.join("；", imageNotes)));
    }

    /** 图片入库准备结果：imageValue 存 image_url，routeOfficialValue 按组别写官方路线图；均为 null 表示不处理。 */
    record PreparedImages(String imageValue, String routeOfficialValue) {}

    /**
     * 确认入库时下载校验宣传主图/官方路线图：校验通过且体积适合存储列时存 data URI
     * （宣传图 image_url 上限 60 万字符、官方图 LONGTEXT 上限 200 万字符，与现有 clean 规则一致），
     * 下载失败/过大保留原 URL 并记 note，不阻断其他字段。route_map_url 始终保留原链接。
     */
    PreparedImages prepareImages(Map<String, String> fields, Set<String> onlyFields,
                                 List<String> notes) {
        String imageValue = null;
        String routeOfficialValue = null;
        if (onlyFields.contains("imageUrl") && isHttp(fields.get("imageUrl"))) {
            String url = fields.get("imageUrl").trim();
            RaceImageDownloader.Result result = images == null
                ? new RaceImageDownloader.Result(false, null, null, 0, "图片下载未启用，已保留原链接")
                : images.download(url, firstHttp(fields.get("officialWebsite"), fields.get("sourceUrl"),
                    fields.get("routePageUrl")));
            if (result.ok() && result.dataUri().length() <= 600_000) {
                imageValue = result.dataUri();
                notes.add("宣传主图已下载校验并保存（" + (result.bytes() / 1024) + "KB）");
            } else if (result.ok()) {
                imageValue = url;
                notes.add("宣传主图下载校验通过但体积过大未内嵌，已保留原链接");
            } else {
                imageValue = url;
                notes.add("宣传主图" + result.note());
            }
        }
        if (onlyFields.contains("routeMapUrl") && isHttp(fields.get("routeMapUrl"))) {
            String url = fields.get("routeMapUrl").trim();
            RaceImageDownloader.Result result = images == null
                ? new RaceImageDownloader.Result(false, null, null, 0, "图片下载未启用，已保留原链接")
                : images.download(url, firstHttp(fields.get("routePageUrl"), fields.get("officialWebsite"),
                    fields.get("sourceUrl")));
            if (result.ok() && result.dataUri().length() <= 2_000_000) {
                routeOfficialValue = result.dataUri();
                notes.add("官方路线图已下载校验并保存（" + (result.bytes() / 1024) + "KB）");
            } else if (result.ok()) {
                routeOfficialValue = url;
                notes.add("官方路线图下载校验通过但体积过大未内嵌，已保留原链接");
            } else {
                routeOfficialValue = url;
                notes.add("官方路线图" + result.note());
            }
        }
        return new PreparedImages(imageValue, routeOfficialValue);
    }

    /** 路线图按组别写官方图（race_route_official）；无组别/写入失败只记 note 不阻断。 */
    void writeRouteOfficial(long raceId, Map<String, String> fields, String officialValue,
                            List<String> notes) {
        if (routes == null || officialValue == null || officialValue.isBlank()) return;
        List<String> categories = eventCategories(fields.get("events"));
        if (categories.isEmpty()) {
            notes.add("官方路线图已存链接（无项目组别，未按组别写官方图）");
            return;
        }
        for (String category : categories) {
            try {
                routes.adminSetOfficial(raceId, category, officialValue);
            } catch (Exception error) {
                notes.add("官方路线图写组别「" + category + "」失败（"
                    + AiModelService.abbreviate(error.getMessage(), 60) + "），链接已保留");
            }
        }
    }

    /** 确认后官方轨迹文件下载解析入轨（全马→全程、半马→半程）；失败只记 note，链接保留。 */
    void writeOfficialTracks(long raceId, Map<String, String> fields, Set<String> onlyFields,
                             List<String> notes) {
        if (routes == null) return;
        if (onlyFields.contains("fullRouteTrackUrl") && isHttp(fields.get("fullRouteTrackUrl"))) {
            String note = routes.importOfficialTrack(raceId, "全程", fields.get("fullRouteTrackUrl"));
            if (note != null) notes.add(note);
        }
        if (onlyFields.contains("halfRouteTrackUrl") && isHttp(fields.get("halfRouteTrackUrl"))) {
            String note = routes.importOfficialTrack(raceId, "半程", fields.get("halfRouteTrackUrl"));
            if (note != null) notes.add(note);
        }
    }

    private static boolean isHttp(String url) {
        return url != null && (url.trim().startsWith("https://") || url.trim().startsWith("http://"));
    }

    public List<LogEntry> logs(int limit) {
        int cap = Math.max(1, Math.min(200, limit));
        return jdbc.queryForList("SELECT * FROM ai_operation_log ORDER BY id DESC LIMIT " + cap).stream()
            .map(r -> new LogEntry(((Number) r.get("id")).longValue(),
                ((Number) r.get("actor_id")).longValue(), str(r.get("action")),
                r.get("race_id") == null ? null : ((Number) r.get("race_id")).longValue(),
                str(r.get("field")), str(r.get("old_value")), str(r.get("new_value")),
                str(r.get("source_url")), str(r.get("detail")),
                r.get("created_at") == null ? null : r.get("created_at").toString()))
            .toList();
    }

    private void log(long actor, String action, Long raceId, String field, String oldValue,
                     String newValue, String sourceUrl, String detail) {
        jdbc.update("INSERT INTO ai_operation_log(actor_id,action,race_id,field,old_value,new_value,source_url,detail)"
                + " VALUES(?,?,?,?,?,?,?,?)",
            actor, action, raceId, field, abbreviate(oldValue, 1000), abbreviate(newValue, 1000),
            abbreviate(sourceUrl, 500), abbreviate(detail, 1000));
    }


    // ================= 批量补全 / 批量更新 =================

    /** 批量补全结果：每场独立方案（各自 token），失败逐场列明不阻断其他场。 */
    public record CompleteBatchOutcome(List<CompleteOutcome> proposals, List<String> failures,
                                       String message) {}
    /** 批量更新清单项：status=NEW 新赛事 / UPDATE 已有可更新 / UP_TO_DATE 已最新 / CONFLICT 冲突不自动合并。 */
    public record BatchItem(String key, String status, String name, String raceDate, String province,
                            String city, Long existingRaceId, String existingName,
                            Map<String, String> fields, Map<String, FieldSource> fieldSources,
                            List<String> conflicts, List<Row> rows, boolean defaultSelected,
                            boolean announced, String note) {}
    public record BatchOutcome(String prompt, List<BatchItem> items, List<Source> sources, int total,
                               int newCount, int updateCount, int upToDateCount, int conflictCount,
                               String message) {}
    public record BatchExecuteItem(String mode, Long existingRaceId, Map<String, String> fields,
                                   Map<String, FieldSource> fieldSources) {}
    /** 逐场执行结果：action=CREATED/UPDATED/SKIPPED/CONFLICT/FAILED。 */
    public record BatchItemResult(String name, String action, Long raceId,
                                  List<String> changedFields, String message) {}
    public record BatchExecuteOutcome(List<BatchItemResult> results, int created, int updated,
                                      int skipped, int conflict, int failed, String message) {}

    /** 官方变更可覆盖的字段（其余非空字段视为人工填写不覆盖，除非此前由 AI 写入）。 */
    static final Set<String> OFFICIAL_CHANGE_FIELDS = Set.of("raceDate", "startTime",
        "registrationStart", "registrationEnd", "lotteryDate", "paymentDeadline",
        "statusOverride", "statusNote");
    static final int MAX_BATCH_COMPLETE = 20;

    /** 多场批量补全：逐场生成独立确认方案（各自 token），单场失败不影响其他场。 */
    public CompleteBatchOutcome completeBatch(List<Long> raceIds, long actor, String modelOverride) {
        return completeBatch(raceIds, actor, modelOverride, null);
    }

    public CompleteBatchOutcome completeBatch(List<Long> raceIds, long actor, String modelOverride,
                                              Consumer<AiModelService.WebEvent> onEvent) {
        if (raceIds == null || raceIds.isEmpty()) throw new ApiException(400, "请至少选择一场赛事");
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(raceIds));
        ids.removeIf(id -> id == null || id <= 0);
        if (ids.isEmpty()) throw new ApiException(400, "请至少选择一场赛事");
        if (ids.size() > MAX_BATCH_COMPLETE)
            throw new ApiException(400, "一次最多批量补全 " + MAX_BATCH_COMPLETE + " 场，请分批进行");
        List<CompleteOutcome> proposals = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        for (Long id : ids) {
            try { proposals.add(complete(id, actor, modelOverride, onEvent)); }
            catch (Exception error) {
                failures.add("赛事 #" + id + "：" + AiModelService.abbreviate(error.getMessage(), 120));
            }
        }
        return new CompleteBatchOutcome(proposals, failures,
            "批量补全完成：已生成 " + proposals.size() + " 场确认方案"
                + (failures.isEmpty() ? "" : "，失败 " + failures.size() + " 场（见明细）")
                + "，每场方案独立勾选确认后应用");
    }

    /**
     * 按月/省份批量检索清单：复用自然语言检索，再逐场与库中比对分类
     * （新赛事 / 已有可更新 / 已最新 / 同年同名日期不同冲突），不直接写入。
     */
    public BatchOutcome batchSearch(String prompt, Integer year, Integer month, String province,
                                    String modelOverride) {
        return batchSearch(prompt, year, month, province, modelOverride, null);
    }

    public BatchOutcome batchSearch(String prompt, Integer year, Integer month, String province,
                                    String modelOverride,
                                    Consumer<AiModelService.WebEvent> onEvent) {
        String ask = prompt == null ? "" : prompt.trim();
        String provinceFilter = province == null || province.isBlank() ? null : cleanProvince(province);
        if (ask.isBlank()) {
            int y = year == null ? today().getYear() : year;
            ask = y + "年" + (month == null ? "" : month + "月")
                + (province == null || province.isBlank() ? "全国" : province)
                + "马拉松赛事官方信息（比赛日期、报名时间、规模、官网）";
        }
        SearchOutcome outcome = search(ask, modelOverride, onEvent);
        List<Candidate> candidates = outcome.races().stream()
            .filter(c -> month == null || parseDate(c.fields().get("raceDate")) == null
                || parseDate(c.fields().get("raceDate")).getMonthValue() == month)
            .filter(c -> provinceFilter == null || c.fields().get("province") == null
                || provinceFilter.equals(c.fields().get("province")))
            .toList();
        List<RaceService.Race> existing = races.adminList(null);
        Map<Long, Set<String>> aiWritten = new LinkedHashMap<>();
        for (Candidate c : candidates) {
            Match match = matchBatch(existing, c.fields());
            if (match.race() != null)
                aiWritten.computeIfAbsent(match.race().id(), this::aiWrittenFields);
        }
        List<BatchItem> items = classifyBatch(candidates, existing, aiWritten);
        int newCount = countStatus(items, "NEW");
        int updateCount = countStatus(items, "UPDATE");
        int upToDateCount = countStatus(items, "UP_TO_DATE");
        int conflictCount = countStatus(items, "CONFLICT");
        String message = items.isEmpty()
            ? "本次批量检索未识别到符合范围的赛事，可调整月份/省份或换个说法重试"
            : "批量清单共 " + items.size() + " 场：新赛事 " + newCount + "、已有可更新 " + updateCount
                + "、已最新跳过 " + upToDateCount + "、冲突待人工确认 " + conflictCount
                + "。默认已勾选可信项，确认后逐场执行并写操作日志";
        return new BatchOutcome(ask, items, outcome.sources(), items.size(),
            newCount, updateCount, upToDateCount, conflictCount, message);
    }

    private static int countStatus(List<BatchItem> items, String status) {
        return (int) items.stream().filter(i -> status.equals(i.status())).count();
    }

    /** 此前由 AI 写入过的字段（操作日志有记录）：这类字段不是人工填写，批量更新可再更新。 */
    private Set<String> aiWrittenFields(long raceId) {
        try {
            return new LinkedHashSet<>(jdbc.queryForList(
                "SELECT DISTINCT field FROM ai_operation_log WHERE race_id=? AND field IS NOT NULL",
                String.class, raceId));
        } catch (Exception error) {
            return Set.of();
        }
    }

    record Match(String status, RaceService.Race race, String reason) {}

    /**
     * 去重判定：同城+核心名+年份为同一场；同城不同核心名是不同赛事；
     * 同核心名同年但比赛日期不同标冲突（不自动合并）；候选无日期时按核心名+年份（名称含年份）匹配。
     */
    static Match matchBatch(List<RaceService.Race> existing, Map<String, String> fields) {
        String core = coreName(fields.get("name"));
        LocalDate date = parseDate(fields.get("raceDate"));
        String city = fields.get("city");
        int year = date != null ? date.getYear() : yearOf(null, fields.get("name"));
        RaceService.Race sameCoreYear = null;
        for (RaceService.Race r : existing) {
            if (core.isBlank() || !core.equals(coreName(r.name()))) continue;
            if (date != null && date.equals(r.raceDate()))
                return new Match("SAME", r, "同核心名同比赛日期");
            int raceYear = r.raceDate() != null ? r.raceDate().getYear() : yearOf(null, r.name());
            if (raceYear == year) {
                // 同城优先：同城同核心名同年即同一场候选；异城同名同年也记下但次优先。
                if (city != null && city.equals(r.city())) sameCoreYear = r;
                else if (sameCoreYear == null) sameCoreYear = r;
            }
        }
        if (sameCoreYear != null) {
            if (date == null || sameCoreYear.raceDate() == null)
                return new Match("SAME", sameCoreYear, "同核心名同年（一方无比赛日期）");
            return new Match("CONFLICT", sameCoreYear,
                "同年同名但比赛日期不同（库中 " + sameCoreYear.raceDate() + " / 检索 " + date
                    + "），不自动合并，请人工确认是改期还是另一场");
        }
        return new Match("NEW", null, "库中无同核心名同年赛事");
    }

    /** 候选清单分类：同批内同核心名同年不同日期互标冲突，完全重复只保留一场。 */
    static List<BatchItem> classifyBatch(List<Candidate> candidates, List<RaceService.Race> existing,
                                         Map<Long, Set<String>> aiWrittenByRace) {
        // 同批去重：同核心名+同日期只留第一场；同核心名+同年多日期组内全部标冲突。
        Map<String, List<Candidate>> byCoreYear = new LinkedHashMap<>();
        List<Candidate> deduped = new ArrayList<>();
        Set<String> seenExact = new LinkedHashSet<>();
        for (Candidate c : candidates) {
            String exact = coreName(c.fields().get("name")) + "|" + c.fields().getOrDefault("raceDate", "");
            if (!seenExact.add(exact)) continue;
            deduped.add(c);
            LocalDate d = parseDate(c.fields().get("raceDate"));
            int y = d != null ? d.getYear() : yearOf(null, c.fields().get("name"));
            byCoreYear.computeIfAbsent(coreName(c.fields().get("name")) + "|" + y,
                k -> new ArrayList<>()).add(c);
        }
        Set<Candidate> intraConflict = new LinkedHashSet<>();
        for (List<Candidate> group : byCoreYear.values()) {
            Set<String> dates = new LinkedHashSet<>();
            group.forEach(c -> { if (c.fields().get("raceDate") != null) dates.add(c.fields().get("raceDate")); });
            if (dates.size() > 1) intraConflict.addAll(group);
        }
        List<BatchItem> items = new ArrayList<>();
        int seq = 0;
        for (Candidate c : deduped) {
            Map<String, String> fields = c.fields();
            Match match = matchBatch(existing, fields);
            String status;
            List<Row> rows = List.of();
            List<String> conflicts = new ArrayList<>(c.conflicts());
            String note = c.note();
            if (intraConflict.contains(c)) {
                status = "CONFLICT";
                conflicts.add("同批检索到同名同年多个比赛日期，无法判定哪场为准，不自动合并");
            } else if ("CONFLICT".equals(match.status())) {
                status = "CONFLICT";
                conflicts.add(match.reason());
            } else if ("NEW".equals(match.status())) {
                status = "NEW";
            } else {
                rows = planUpdateRows(raceFields(match.race()), fields, c.fieldSources(),
                    aiWrittenByRace.getOrDefault(match.race().id(), Set.of()));
                boolean actionable = rows.stream().anyMatch(AiRaceService::isActionableRow);
                status = actionable ? "UPDATE" : "UP_TO_DATE";
                if (!actionable) note = joinNote(note, "与库中数据一致或仅人工填写字段不同，已最新，跳过");
            }
            boolean selected = defaultSelected(status, c);
            items.add(new BatchItem("batch-" + (++seq), status, fields.getOrDefault("name", ""),
                fields.get("raceDate"), fields.get("province"), fields.get("city"),
                match.race() == null ? null : match.race().id(),
                match.race() == null ? null : match.race().name(),
                fields, c.fieldSources(), conflicts, rows, selected, c.announced(), note));
        }
        return items;
    }

    private static String joinNote(String a, String b) {
        return a == null || a.isBlank() ? b : a + "；" + b;
    }

    /** 默认勾选：新赛事/可更新且可信（已官宣或有官方/多源/单一可靠字段、无冲突）才默认选；冲突与已最新不选。 */
    static boolean defaultSelected(String status, Candidate candidate) {
        if (!"NEW".equals(status) && !"UPDATE".equals(status)) return false;
        if (!candidate.conflicts().isEmpty()) return false;
        if (candidate.announced()) return true;
        return candidate.fieldSources().values().stream().anyMatch(fs ->
            Set.of("官方确认", "多源一致", "单一可靠").contains(fs.confidence()));
    }

    static boolean isActionableRow(Row row) {
        return "补全".equals(row.status()) || "官方变更".equals(row.status());
    }

    /**
     * 更新计划：只补空缺；非空不同值仅当官方变更字段且来源官方确认/多源一致、或该字段此前由 AI 写入时才更新，
     * 其余标记保留人工不覆盖。名称永不覆盖已有值。
     */
    static List<Row> planUpdateRows(Map<String, String> current, Map<String, String> suggested,
                                    Map<String, FieldSource> sourcesByField, Set<String> aiWritten) {
        List<Row> rows = new ArrayList<>();
        for (String field : FIELDS.keySet()) {
            String suggestion = suggested.get(field);
            if (suggestion == null || suggestion.isBlank()) continue;
            String cur = current.getOrDefault(field, "");
            FieldSource fs = sourcesByField == null ? new FieldSource("", "暂无")
                : sourcesByField.getOrDefault(field, new FieldSource("", "暂无"));
            String status;
            if (cur.isBlank()) status = "补全";
            else if (cur.equals(suggestion)) status = "一致";
            else if (!"name".equals(field) && aiWritten != null && aiWritten.contains(field))
                status = "官方变更";
            else if (OFFICIAL_CHANGE_FIELDS.contains(field)
                    && Set.of("官方确认", "多源一致").contains(fs.confidence()))
                status = "官方变更";
            else status = "保留人工";
            rows.add(new Row(field, FIELDS.get(field), cur, suggestion,
                fs.sourceUrl(), fs.confidence(), status));
        }
        return rows;
    }

    /** 执行更新前的冲突守卫：目标赛事与候选同年同名但日期不同（或核心名不符）则拒绝合并。 */
    static String updateRefusalReason(RaceService.Race target, Map<String, String> fields) {
        if (target == null) return "目标赛事不存在";
        if (!coreName(fields.get("name")).equals(coreName(target.name())))
            return "候选与目标赛事核心名不一致，不自动合并";
        LocalDate date = parseDate(fields.get("raceDate"));
        if (date != null && target.raceDate() != null && !date.equals(target.raceDate())
                && date.getYear() == target.raceDate().getYear())
            return "同年同名但比赛日期不同（库中 " + target.raceDate() + " / 检索 " + date
                + "），冲突不自动合并，请人工确认";
        if (date != null && target.raceDate() != null && date.getYear() != target.raceDate().getYear())
            return "候选年份与目标赛事年份不同，不自动合并";
        return null;
    }

    /**
     * 批量执行清单中勾选的项：新赛事入库、已有只补空缺/官方变更、冲突与已最新跳过，
     * 逐场返回结果并写操作日志；单场失败不影响其他场。执行时重新校验去重，不信任前端状态。
     */
    public BatchExecuteOutcome executeBatch(List<BatchExecuteItem> items, long actor) {
        if (items == null || items.isEmpty()) throw new ApiException(400, "请至少勾选一场赛事");
        if (items.size() > 100) throw new ApiException(400, "一次最多执行 100 场，请分批进行");
        List<BatchItemResult> results = new ArrayList<>();
        for (BatchExecuteItem item : items) {
            String name = item.fields() == null ? "" : item.fields().getOrDefault("name", "");
            try {
                results.add(executeBatchItem(item, actor));
            } catch (Exception error) {
                results.add(new BatchItemResult(name, "FAILED", item.existingRaceId(), List.of(),
                    "执行失败：" + AiModelService.abbreviate(error.getMessage(), 160)));
            }
        }
        int created = countAction(results, "CREATED");
        int updated = countAction(results, "UPDATED");
        int skipped = countAction(results, "SKIPPED");
        int conflict = countAction(results, "CONFLICT");
        int failed = countAction(results, "FAILED");
        return new BatchExecuteOutcome(results, created, updated, skipped, conflict, failed,
            "批量执行完成：新入库 " + created + " 场、更新 " + updated + " 场、跳过 " + skipped
                + " 场、冲突未合并 " + conflict + " 场、失败 " + failed + " 场，明细见逐场结果与操作日志");
    }

    private static int countAction(List<BatchItemResult> results, String action) {
        return (int) results.stream().filter(r -> action.equals(r.action())).count();
    }

    private BatchItemResult executeBatchItem(BatchExecuteItem item, long actor) {
        Map<String, String> raw = item.fields() == null ? Map.of() : new LinkedHashMap<>(item.fields());
        Validated validated = validate(raw, null, null, null, null, false);
        Map<String, String> fields = validated.fields();
        String name = fields.getOrDefault("name", raw.getOrDefault("name", ""));
        if (name.isBlank())
            return new BatchItemResult(name, "FAILED", null, List.of(), "赛事名称缺失，未执行");
        Map<String, FieldSource> sourcesByField = item.fieldSources() == null ? Map.of() : item.fieldSources();
        if ("update".equals(item.mode())) {
            if (item.existingRaceId() == null)
                return new BatchItemResult(name, "FAILED", null, List.of(), "更新项缺少目标赛事标识，未执行");
            RaceService.Race target = races.adminList(null).stream()
                .filter(r -> r.id() == item.existingRaceId()).findFirst().orElse(null);
            String refusal = updateRefusalReason(target, fields);
            if (refusal != null) {
                log(actor, "BATCH_CONFLICT", item.existingRaceId(), null, null, name, null, refusal);
                return new BatchItemResult(name, "CONFLICT", item.existingRaceId(), List.of(), refusal);
            }
            Map<String, Object> row = raceRow(target.id());
            Map<String, String> current = rowFields(row);
            List<Row> rows = planUpdateRows(current, fields, sourcesByField, aiWrittenFields(target.id()));
            List<Row> actionable = rows.stream().filter(AiRaceService::isActionableRow).toList();
            if (actionable.isEmpty()) {
                log(actor, "BATCH_SKIP", target.id(), null, null, name, null, "批量更新：已最新，跳过");
                return new BatchItemResult(name, "SKIPPED", target.id(), List.of(),
                    "已最新（无空缺可补、人工字段不覆盖），跳过");
            }
            Map<String, String> merged = new LinkedHashMap<>(current);
            actionable.forEach(r -> merged.put(r.field(), r.suggested()));
            Validated checked = validate(merged, null, null, null, null, false);
            Map<String, String> finalFields = new LinkedHashMap<>(current);
            for (Row r : actionable)
                if (checked.fields().containsKey(r.field())) finalFields.put(r.field(), checked.fields().get(r.field()));
            List<String> imageNotes = new ArrayList<>();
            Set<String> actionableFields = new LinkedHashSet<>();
            actionable.forEach(r -> actionableFields.add(r.field()));
            PreparedImages prep = prepareImages(finalFields, actionableFields, imageNotes);
            races.adminUpdate(target.id(), toInput(finalFields,
                prep.imageValue() != null ? prep.imageValue() : str(row.get("image_url")),
                str(row.get("series_key"))));
            if (actionableFields.contains("routeMapUrl"))
                writeRouteOfficial(target.id(), finalFields, prep.routeOfficialValue(), imageNotes);
            writeOfficialTracks(target.id(), finalFields, actionableFields, imageNotes);
            Map<String, String> after = rowFields(raceRow(target.id()));
            List<String> changed = new ArrayList<>();
            for (Row r : actionable) {
                String oldValue = current.getOrDefault(r.field(), "");
                String newValue = after.getOrDefault(r.field(), "");
                if (!oldValue.equals(newValue)) changed.add(r.field());
                log(actor, "BATCH_UPDATE", target.id(), r.field(), oldValue, newValue, r.sourceUrl(),
                    "批量更新（" + r.status() + "，可信度：" + r.confidence() + "）");
            }
            return new BatchItemResult(name, "UPDATED", target.id(), changed,
                "已更新 " + changed.size() + " 个字段（只补空缺/官方变更，人工填写未覆盖）"
                    + (imageNotes.isEmpty() ? "" : "；" + String.join("；", imageNotes)));
        }
        // create：复用入库去重（同核心名同日期已存在则跳过不重复建）
        CreateOutcome created = create(fields, actor);
        if (created.duplicate()) {
            log(actor, "BATCH_UPDATE", created.existingRaceId(), null, null, name, null,
                "批量入库：库中已有，自动替换更新");
            return new BatchItemResult(name, created.changedFields().isEmpty() ? "SKIPPED" : "UPDATED",
                created.existingRaceId(), created.changedFields(), created.message());
        }
        log(actor, "BATCH_CREATE", created.raceId(), null, null, name, fields.get("sourceUrl"),
            "批量更新清单确认入库");
        return new BatchItemResult(name, "CREATED", created.raceId(), List.of(),
            "新赛事已入库（#" + created.raceId() + "）");
    }

    /** Race 记录 → 字段 Map（批量分类比对用，空值不放）。 */
    static Map<String, String> raceFields(RaceService.Race r) {
        Map<String, String> map = new LinkedHashMap<>();
        put(map, "name", r.name()); put(map, "shortName", r.shortName()); put(map, "edition", r.edition());
        put(map, "raceDate", r.raceDate()); put(map, "startTime", r.startTime());
        put(map, "province", r.province()); put(map, "city", r.city()); put(map, "district", r.district());
        put(map, "countryRegion", r.countryRegion()); put(map, "startPoint", r.startPoint());
        put(map, "finishPoint", r.finishPoint()); put(map, "events", r.events()); put(map, "scale", r.scale());
        put(map, "levelWa", r.levelWa()); put(map, "levelCaa", r.levelCaa());
        put(map, "registrationStart", r.registrationStart()); put(map, "registrationEnd", r.registrationEnd());
        put(map, "lotteryDate", r.lotteryDate()); put(map, "paymentDeadline", r.paymentDeadline());
        put(map, "entryFee", r.entryFee()); put(map, "officialWebsite", r.officialWebsite());
        put(map, "registrationUrl", r.registrationUrl()); put(map, "routeMapUrl", r.routeMapUrl());
        put(map, "statusNote", r.statusNote()); put(map, "sourceUrl", r.sourceUrl());
        put(map, "landmark", r.landmark()); put(map, "courseIntro", r.courseIntro());
        put(map, "elevationGain", r.elevationGain()); put(map, "cutoffTime", r.cutoffTime());
        put(map, "intro", r.intro());
        put(map, "routePageUrl", r.routePageUrl()); put(map, "routeDescription", r.routeDescription());
        put(map, "fullRouteTrackUrl", r.fullRouteTrackUrl()); put(map, "halfRouteTrackUrl", r.halfRouteTrackUrl());
        // 宣传图现值可能是 data URI，不进比对原文；占位表示已有，批量更新默认保留人工图不覆盖。
        if (!blank(r.imageUrl())) map.put("imageUrl", "（已有宣传图）");
        return map;
    }

    // ================= Agent 工具数据 =================

    /** 系统概览：对话开始注入，让 AI 启动即知道赛事库全貌。 */
    public Map<String, Object> overview() {
        List<RaceService.Race> all = races.adminList(null);
        Map<String, Long> byYear = new TreeMap<>();
        Map<String, Long> byStatus = new TreeMap<>();
        long missing = 0;
        for (RaceService.Race r : all) {
            byYear.merge(r.raceDate() == null ? "无日期" : String.valueOf(r.raceDate().getYear()), 1L, Long::sum);
            byStatus.merge(String.valueOf(r.status()), 1L, Long::sum);
            if (!missingFields(r).isEmpty()) missing++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", all.size());
        out.put("byYear", byYear);
        out.put("byStatus", byStatus);
        out.put("withMissingFields", missing);
        out.put("today", today().toString());
        return out;
    }

    /** 赛事列表工具：按关键词/年份/省份过滤，限量返回摘要行。 */
    public List<Map<String, Object>> listRaces(String keyword, Integer year, String province, int limit) {
        return races.adminList(keyword).stream()
            .filter(r -> year == null || (r.raceDate() != null && r.raceDate().getYear() == year))
            .filter(r -> province == null || province.isBlank() || province.equals(r.province()))
            .limit(Math.max(1, Math.min(limit, 50)))
            .map(r -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("raceId", r.id()); row.put("name", r.name());
                row.put("raceDate", String.valueOf(r.raceDate())); row.put("province", r.province());
                row.put("city", r.city()); row.put("events", r.events()); row.put("scale", r.scale());
                row.put("status", r.status()); row.put("missing", missingFields(r));
                return row;
            }).toList();
    }

    /** 赛事详情工具：全部 AI 可维护字段 + 缺失清单。 */
    public Map<String, Object> raceDetail(long raceId) {
        Map<String, String> fields = rowFields(raceRow(raceId));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("raceId", raceId);
        out.put("fields", fields);
        List<String> missing = new ArrayList<>();
        FIELDS.forEach((k, label) -> { if (!fields.containsKey(k)) missing.add(label); });
        out.put("missingFields", missing);
        return out;
    }

    // ================= 对话 =================

    public ChatOutcome chat(List<Message> messages, long actor, String modelOverride) {
        if (messages == null || messages.isEmpty()) throw new ApiException(400, "请先输入问题");
        List<Message> context = AiModelService.truncate(messages, 12, 24000);
        if (context.isEmpty()) throw new ApiException(400, "请先输入问题");
        String lastUserText = context.stream().filter(m -> "user".equals(m.role()))
            .reduce((a, b) -> b).map(Message::content).orElse("");
        // 所有聊天（含问候）都走模型真实回复；意图分类只决定是否允许任务动作，不拦截聊天。
        List<Message> prompt = new ArrayList<>();
        prompt.add(Message.system(chatSystemPrompt()));
        prompt.addAll(context);
        AiModelService.JsonWebResult webDecision = model.chatJsonWeb(prompt, modelOverride, null);
        JsonNode decision = webDecision.node();
        String reply = decision == null ? "" : decision.path("reply").asText("").trim();
        String action = decision == null ? "none" : decision.path("action").asText("none").trim();
        JsonNode params = decision == null ? null : decision.get("params");
        String lastUser = lastUserText;
        // 规则守卫：无明确任务意图时模型不得擅自升级为检索/补全。
        if (classifyIntent(lastUser).equals("chat") && !"none".equals(action))
            action = "none";

        switch (action) {
            case "stats", "missing", "duplicates", "anomalies", "visibility" -> {
                Map<String, Object> data = queryData(action, params);
                String detail = String.valueOf(data.getOrDefault("summary", ""));
                return new ChatOutcome(joinReply(reply, detail), action, data, null, null);
            }
            case "complete" -> {
                Long raceId = longOrNull(params == null ? null : params.get("raceId"));
                if (raceId == null) {
                    String keyword = textOrNull(params == null ? null : params.get("keyword"));
                    List<RaceService.Race> matches = keyword == null ? List.of()
                        : races.adminList(keyword);
                    if (matches.size() == 1) raceId = matches.get(0).id();
                    else if (matches.size() > 1) {
                        String names = String.join("；", matches.stream().limit(8)
                            .map(r -> r.id() + " " + r.name() + "（" + r.raceDate() + "）").toList());
                        return new ChatOutcome(joinReply(reply, "找到多场匹配赛事，请指明要补全哪一场：" + names),
                            "none", Map.of(), null, null);
                    }
                }
                if (raceId == null)
                    return new ChatOutcome(joinReply(reply, "请告诉我要补全的赛事名称或 ID，我再生成补全方案。"),
                        "none", Map.of(), null, null);
                CompleteOutcome proposal = complete(raceId, actor, modelOverride);
                return new ChatOutcome(joinReply(reply, proposal.message()), "complete",
                    Map.of("raceId", raceId), proposal, null);
            }
            case "search" -> {
                String searchPrompt = textOrNull(params == null ? null : params.get("prompt"));
                SearchOutcome outcome = search(searchPrompt == null ? lastUser : searchPrompt, modelOverride);
                return new ChatOutcome(joinReply(reply, outcome.message()), "search",
                    Map.of("total", outcome.total(), "newCount", outcome.newCount(),
                        "existingCount", outcome.existingCount()), null, outcome);
            }
            default -> {
                if (reply.isBlank()) reply = "你好！有什么想聊的，或者需要我帮忙查赛事、补数据吗？";
                if (!webDecision.citations().isEmpty()) {
                    StringBuilder cited = new StringBuilder(reply);
                    cited.append("\n来源：");
                    webDecision.citations().stream().limit(5).forEach(c ->
                        cited.append("\n- ").append(c.title().isBlank() ? c.url() : c.title() + " " + c.url()));
                    reply = cited.toString();
                }
                return new ChatOutcome(reply, "none", Map.of(), null, null);
            }
        }
    }

    /** 意图分类：chat 普通对话；search 联网检索；complete 数据补全；query 库内查询/分析。 */
    static String classifyIntent(String text) {
        String t = text == null ? "" : text.trim().toLowerCase();
        if (t.isEmpty() || isGreeting(t)) return "chat";
        if (t.matches(".*(补全|补上|完善|缺失字段|填上|更新.*(报名|日期|规模|官网)).*")) return "complete";
        if (t.matches(".*(检索|查找|搜一下|搜索|查一下|找一下|有哪些|什么时候|报名时间|官网|规程).*")
                && t.matches(".*(马拉松|半马|全马|赛事|比赛|报名).*")) return "search";
        if (t.matches(".*(统计|多少场|重复|异常|完整性|缺失|没有.*日期|为什么.*不显示|分析).*")) return "query";
        if (t.matches(".*(马拉松|半马|全马|赛事).*") && t.matches(".*(20\\d\\d|广东|上海|北京|江苏|浙江|福建|山东|四川|湖北|湖南|河南|河北|安徽|江西|陕西|重庆|天津).*"))
            return "search";
        return "chat";
    }

    static boolean isGreeting(String text) {
        String t = text == null ? "" : text.trim().toLowerCase().replaceAll("[\\s!！。,.，~～?？]+$", "");
        return t.matches("(hi|hello|hey|你好|您好|哈喽|在吗|早上好|下午好|晚上好|谢谢|感谢|好的|好|嗯|ok|可以|知道了)");
    }

    private String chatSystemPrompt() {
        return "你是跑虫（跑步数据平台）管理端的 AI 赛事助手。先像正常聊天助手一样与管理员对话：问候、闲聊和通用问题直接自然回复（action=none），不要强行引导回赛事查询、不要反问赛事名称；马拉松赛事库 race_event 的查询、检索、补全只是你的能力之一，管理员明确提出赛事任务时才使用对应 action。"
            + "赛事数据按字段映射理解与回复：" + FIELD_MAPPING + "业务规则：events 只保留正式组别（欢乐跑等不入库）；"
            + "scale 是正式组别总规模，全半分项都知才相加、只知其一留空、含欢乐跑的总人数不分配；"
            + "报名日期须早于比赛日期；查不到的字段留空不编造；赛事状态由报名/比赛日期自动推导"
            + "（未开始/报名中/已截止/已完赛/待官方确认），statusOverride 仅延期/取消/抽签中/待缴费。"
            + "你只能通过后端工具动作做事，查询类直接执行，写入类只生成方案等管理员确认，绝不声称已直接改库。"
            + "需要最新赛事信息（报名/日期/官网等）核实时可用联网搜索打开官网再回答，普通闲聊不要搜索。"
            + "只输出 JSON：{\"reply\":\"给管理员的中文回复\",\"action\":\"none|stats|missing|duplicates|anomalies|visibility|complete|search\","
            + "\"params\":{\"raceId\":数字或null,\"keyword\":\"赛事名关键词或null\",\"prompt\":\"检索需求或null\","
            + "\"year\":年份或null,\"province\":\"省份或null\",\"city\":\"城市或null\"}}。"
            + "动作说明：stats 赛事库统计；missing 查字段缺失；duplicates 查疑似重复；anomalies 查规模/日期等异常；"
            + "visibility 查某场为何前台不显示或显示待官方确认（需 raceId 或 keyword）；complete 为某场生成补全方案；"
            + "search 按自然语言联网找新赛事。需求不明确（没说清哪场/什么范围）时 action=none 并在 reply 里反问，不要猜。"
            + "今天是 " + today() + "。";
    }

    /** 查询类动作的后端执行：统计/缺失/重复/异常/前台不显示原因，全部基于真实库数据。 */
    public Map<String, Object> queryData(String action, JsonNode params) {
        List<RaceService.Race> all = races.adminList(null);
        Integer year = intOrNull(params == null ? null : params.get("year"));
        String province = textOrNull(params == null ? null : params.get("province"));
        String city = textOrNull(params == null ? null : params.get("city"));
        List<RaceService.Race> scoped = all.stream()
            .filter(r -> year == null || (r.raceDate() != null && r.raceDate().getYear() == year))
            .filter(r -> province == null || province.equals(r.province()))
            .filter(r -> city == null || city.equals(r.city()))
            .toList();
        Map<String, Object> data = new LinkedHashMap<>();
        StringBuilder summary = new StringBuilder();
        switch (action) {
            case "stats" -> {
                Map<String, Long> byStatus = new TreeMap<>();
                Map<String, Long> byYear = new TreeMap<>();
                Map<String, Long> byProvince = new LinkedHashMap<>();
                for (RaceService.Race r : scoped) {
                    byStatus.merge(r.status(), 1L, Long::sum);
                    byYear.merge(r.raceDate() == null ? "无日期" : String.valueOf(r.raceDate().getYear()), 1L, Long::sum);
                    byProvince.merge(r.province() == null ? "未知" : r.province(), 1L, Long::sum);
                }
                data.put("total", scoped.size());
                data.put("byStatus", byStatus);
                data.put("byYear", byYear);
                data.put("byProvince", byProvince);
                summary.append("赛事库共 ").append(scoped.size()).append(" 场；按状态 ").append(byStatus)
                    .append("；按年份 ").append(byYear).append("。");
            }
            case "missing" -> {
                List<Map<String, Object>> items = new ArrayList<>();
                for (RaceService.Race r : scoped) {
                    List<String> missing = missingFields(r);
                    if (!missing.isEmpty())
                        items.add(Map.of("raceId", r.id(), "name", String.valueOf(r.name()),
                            "raceDate", String.valueOf(r.raceDate()), "missing", missing));
                }
                data.put("count", items.size());
                data.put("items", items.stream().limit(30).toList());
                summary.append("共 ").append(items.size()).append(" 场存在关键字段缺失");
                items.stream().limit(10).forEach(i -> summary.append("\n- ").append(i.get("name"))
                    .append("（").append(i.get("raceDate")).append("）缺：").append(i.get("missing")));
                if (items.size() > 10) summary.append("\n…其余见数据列表，可逐场用 AI 补全。");
            }
            case "duplicates" -> {
                Map<String, List<RaceService.Race>> groups = new LinkedHashMap<>();
                for (RaceService.Race r : scoped)
                    if (r.raceDate() != null)
                        groups.computeIfAbsent(coreName(r.name()) + "|" + r.raceDate(),
                            k -> new ArrayList<>()).add(r);
                List<Map<String, Object>> items = new ArrayList<>();
                groups.values().stream().filter(g -> g.size() > 1).forEach(g -> items.add(Map.of(
                    "raceDate", String.valueOf(g.get(0).raceDate()),
                    "races", g.stream().map(r -> Map.of("raceId", r.id(), "name", String.valueOf(r.name()),
                        "city", String.valueOf(r.city()))).toList())));
                data.put("count", items.size());
                data.put("items", items);
                summary.append(items.isEmpty() ? "未发现同名核心+同日期的疑似重复赛事。"
                    : "发现 " + items.size() + " 组疑似重复（同名核心+同日期）：");
                items.stream().limit(10).forEach(i -> summary.append("\n- ").append(i.get("raceDate"))
                    .append(" ").append(i.get("races")));
            }
            case "anomalies" -> {
                List<Map<String, Object>> items = new ArrayList<>();
                for (RaceService.Race r : scoped) {
                    List<String> issues = anomaliesOf(r);
                    if (!issues.isEmpty())
                        items.add(Map.of("raceId", r.id(), "name", String.valueOf(r.name()),
                            "raceDate", String.valueOf(r.raceDate()), "issues", issues));
                }
                data.put("count", items.size());
                data.put("items", items.stream().limit(30).toList());
                summary.append("共 ").append(items.size()).append(" 场存在数据异常");
                items.stream().limit(10).forEach(i -> summary.append("\n- ").append(i.get("name"))
                    .append("：").append(i.get("issues")));
            }
            case "visibility" -> {
                Long raceId = longOrNull(params == null ? null : params.get("raceId"));
                String keyword = textOrNull(params == null ? null : params.get("keyword"));
                List<RaceService.Race> matches = raceId != null
                    ? all.stream().filter(r -> r.id() == raceId).toList()
                    : keyword == null ? List.of() : races.adminList(keyword);
                if (matches.isEmpty()) {
                    summary.append("没找到这场赛事，请确认名称或 ID。");
                } else if (matches.size() > 1) {
                    summary.append("找到多场匹配，请指明哪一场：");
                    matches.stream().limit(8).forEach(r -> summary.append("\n- ").append(r.id())
                        .append(" ").append(r.name()).append("（").append(r.raceDate()).append("）"));
                    data.put("matches", matches.stream().limit(8)
                        .map(r -> Map.of("raceId", r.id(), "name", String.valueOf(r.name()))).toList());
                } else {
                    RaceService.Race r = matches.get(0);
                    List<String> reasons = visibilityReasons(r);
                    data.put("raceId", r.id());
                    data.put("status", r.status());
                    data.put("reasons", reasons);
                    summary.append(r.name()).append(" 当前前台状态「").append(r.status()).append("」。");
                    reasons.forEach(reason -> summary.append("\n- ").append(reason));
                }
            }
            default -> summary.append("暂不支持该查询。");
        }
        data.put("summary", summary.toString());
        return data;
    }

    static List<String> missingFields(RaceService.Race r) {
        List<String> missing = new ArrayList<>();
        if (r.raceDate() == null) missing.add("比赛日期");
        if (blank(r.province())) missing.add("省份");
        if (blank(r.city())) missing.add("城市");
        if (blank(r.events())) missing.add("项目组别");
        if (r.scale() == null) missing.add("规模");
        if (r.registrationStart() == null) missing.add("报名开始");
        if (r.registrationEnd() == null) missing.add("报名截止");
        if (blank(r.officialWebsite())) missing.add("官方网站");
        if (blank(r.startPoint())) missing.add("起点");
        if (blank(r.intro())) missing.add("赛事简介");
        if (blank(r.imageUrl())) missing.add("宣传主图");
        if (blank(r.routeMapUrl())) missing.add("官方路线图");
        if (blank(r.routeDescription())) missing.add("官方路线文字");
        return missing;
    }

    static List<String> anomaliesOf(RaceService.Race r) {
        List<String> issues = new ArrayList<>();
        if (r.scale() != null && (r.scale() <= 0 || r.scale() > 100000))
            issues.add("规模 " + r.scale() + " 不合理");
        if (r.scale() != null && r.scale() > 0 && r.scale() < 500)
            issues.add("规模仅 " + r.scale() + " 人，疑似只填了单个组别或单位错误");
        if (r.raceDate() == null) issues.add("无比赛日期");
        if (r.registrationEnd() != null && r.raceDate() != null && !r.registrationEnd().isBefore(r.raceDate()))
            issues.add("报名截止不早于比赛日期");
        if (r.registrationStart() != null && r.registrationEnd() != null
                && r.registrationStart().isAfter(r.registrationEnd()))
            issues.add("报名开始晚于报名截止");
        if (!blank(r.events()) && (r.events().contains("欢乐") || r.events().contains("亲子")))
            issues.add("组别含欢乐跑/亲子跑等非正式组别");
        if (!blank(r.province()) && cleanProvince(r.province()) == null)
            issues.add("省份「" + r.province() + "」不是标准省名");
        if (r.raceDate() != null && r.raceDate().isBefore(today())
                && r.registrationEnd() != null && r.registrationEnd().isAfter(today()))
            issues.add("比赛已过但报名截止在未来，日期疑似串年");
        return issues;
    }

    static List<String> visibilityReasons(RaceService.Race r) {
        List<String> reasons = new ArrayList<>();
        LocalDate t = today();
        if (r.raceDate() == null)
            reasons.add("无比赛日期：不会出现在按月日历与近期赛事里，只能在全部赛事列表末尾看到");
        else if (r.raceDate().isBefore(t))
            reasons.add("比赛日期 " + r.raceDate() + " 已过，前台状态为已完赛，不在近期赛事中展示");
        if (r.registrationStart() == null && r.registrationEnd() == null
                && (r.raceDate() == null || !r.raceDate().isBefore(t)))
            reasons.add("无报名起止日期：状态推导为「待官方确认」，前台按待确认展示，补上报名期后自动变报名中/未开始");
        if (blank(r.province())) reasons.add("无省份：按省份筛选时筛不到这场");
        if (blank(r.city())) reasons.add("无城市：城市搜索与轨迹识别受影响");
        if (blank(r.imageUrl())) reasons.add("无赛事图片：前台显示默认图");
        if (reasons.isEmpty()) reasons.add("关键字段齐全，前台应正常展示；若仍看不到请检查筛选条件（月份/省份/状态）");
        return reasons;
    }

    // ================= 后端校验（模型输出兜底） =================

    record Validated(Map<String, String> fields, List<String> notes) {}
    record ScaleResult(Integer scale, String note) {}

    /**
     * 清洗模型/前端给的字段：只留已知字段，组别剔非正式、规模分项规则、省市垃圾值丢弃、
     * 日期格式与报名<比赛校验、链接合法性。查不到/不合法一律留空并记 note，不编造。
     */
    static Validated validate(Map<String, String> raw, Integer fullScale, Integer halfScale,
                              Integer tenScale, Integer totalScale, boolean totalIncludesFunRun) {
        Map<String, String> out = new LinkedHashMap<>();
        List<String> notes = new ArrayList<>();
        if (raw == null) raw = Map.of();
        for (String field : FIELDS.keySet()) {
            String value = raw.get(field);
            if (value == null) continue;
            value = value.trim();
            if (value.isBlank() || Set.of("null", "暂无", "未知", "-", "待官方确认", "待定").contains(value))
                continue;
            out.put(field, value);
        }
        if (out.containsKey("name") && out.get("name").length() > 200)
            out.put("name", out.get("name").substring(0, 200));
        // 组别：只保留正式组别
        if (out.containsKey("events")) {
            String cleaned = cleanEvents(out.get("events"));
            if (cleaned == null) {
                notes.add("组别「" + out.get("events") + "」无正式组别（全程/半程/10公里），已留空");
                out.remove("events");
            } else if (!cleaned.equals(out.get("events"))) {
                notes.add("组别已剔除欢乐跑等非正式组别，保留：" + cleaned);
                out.put("events", cleaned);
            }
        }
        // 省市垃圾值丢弃
        if (out.containsKey("province")) {
            String province = cleanProvince(out.get("province"));
            if (province == null) {
                notes.add("省份「" + out.get("province") + "」不是标准省名，已丢弃");
                out.remove("province");
            } else out.put("province", province);
        }
        if (out.containsKey("city")) {
            String city = cleanCity(out.get("city"));
            if (city == null) {
                notes.add("城市「" + out.get("city") + "」不合法，已丢弃");
                out.remove("city");
            } else out.put("city", city);
        }
        if (out.containsKey("district") && !out.get("district").matches("[\\u4e00-\\u9fa5]{2,12}")) {
            notes.add("区县「" + out.get("district") + "」不合法，已丢弃");
            out.remove("district");
        }
        // 日期格式与逻辑
        for (String field : DATE_FIELDS) {
            if (!out.containsKey(field)) continue;
            LocalDate parsed = parseDate(out.get(field));
            if (parsed == null) {
                notes.add(FIELDS.get(field) + "「" + out.get(field) + "」日期格式不合法，已丢弃");
                out.remove(field);
            } else out.put(field, parsed.toString());
        }
        LocalDate raceDate = parseDate(out.get("raceDate"));
        LocalDate regStart = parseDate(out.get("registrationStart"));
        LocalDate regEnd = parseDate(out.get("registrationEnd"));
        if (regStart != null && regEnd != null && regStart.isAfter(regEnd)) {
            notes.add("报名开始晚于报名截止，报名截止已丢弃待核对");
            out.remove("registrationEnd");
            regEnd = null;
        }
        if (raceDate != null && regEnd != null && !regEnd.isBefore(raceDate)) {
            notes.add("报名截止不早于比赛日期，已丢弃待核对");
            out.remove("registrationEnd");
        }
        if (raceDate != null && regStart != null && !regStart.isBefore(raceDate)) {
            notes.add("报名开始不早于比赛日期，已丢弃待核对");
            out.remove("registrationStart");
        }
        for (String field : List.of("lotteryDate", "paymentDeadline")) {
            LocalDate value = parseDate(out.get(field));
            if (raceDate != null && value != null && value.isAfter(raceDate)) {
                notes.add(FIELDS.get(field) + "晚于比赛日期，已丢弃待核对");
                out.remove(field);
            }
        }
        if (out.containsKey("startTime")) {
            Matcher m = Pattern.compile("(\\d{1,2})[:：](\\d{2})").matcher(out.get("startTime"));
            if (m.find()) out.put("startTime",
                String.format("%02d:%s", Integer.parseInt(m.group(1)), m.group(2)));
            else out.remove("startTime");
        }
        // 规模分项规则
        Integer rawScale = parseInt(out.remove("scale"));
        ScaleResult scale = resolveScale(eventCategories(out.get("events")), fullScale, halfScale,
            tenScale, totalScale != null ? totalScale : rawScale, totalIncludesFunRun);
        if (scale.scale() != null) out.put("scale", String.valueOf(scale.scale()));
        if (scale.note() != null) notes.add(scale.note());
        // 链接与状态覆盖
        for (String field : URL_FIELDS) {
            if (!out.containsKey(field)) continue;
            String url = out.get(field);
            int cap = "imageUrl".equals(field) ? 2000 : 500;
            if ((!url.startsWith("https://") && !url.startsWith("http://")) || url.length() > cap) {
                notes.add(FIELDS.get(field) + "不是合法链接，已丢弃");
                out.remove(field);
            }
        }
        if (out.containsKey("statusOverride")
                && !Set.of("延期", "取消", "抽签中", "待缴费").contains(out.get("statusOverride")))
            out.remove("statusOverride");
        // 长度上限与 FIELD_MAPPING/数据库列宽对齐，超长截断兜底
        Map<String, Integer> caps = Map.ofEntries(
            Map.entry("shortName", 100), Map.entry("edition", 50), Map.entry("startTime", 20),
            Map.entry("province", 50), Map.entry("city", 50), Map.entry("district", 50),
            Map.entry("countryRegion", 50), Map.entry("startPoint", 200), Map.entry("finishPoint", 200),
            Map.entry("events", 200), Map.entry("levelWa", 20), Map.entry("levelCaa", 20),
            Map.entry("statusOverride", 20), Map.entry("statusNote", 500),
            Map.entry("landmark", 100), Map.entry("elevationGain", 50));
        caps.forEach((field, cap) -> {
            if (out.containsKey(field) && out.get(field).length() > cap)
                out.put(field, out.get(field).substring(0, cap));
        });
        // 关门/报名费统一短格式：有组别区分两行「全马：x\n半马：y」，无区分一行（防 50 字列溢出）
        if (out.containsKey("cutoffTime")) out.put("cutoffTime", RaceFieldFormat.normalizeCutoff(out.get("cutoffTime")));
        if (out.containsKey("entryFee")) out.put("entryFee", RaceFieldFormat.normalizeEntryFee(out.get("entryFee")));
        if (out.containsKey("intro")) out.put("intro", RaceFieldFormat.normalizeIntro(out.get("intro")));
        if (out.containsKey("routeDescription") && out.get("routeDescription").length() > 4000)
            out.put("routeDescription", out.get("routeDescription").substring(0, 4000));
        for (String field : List.of("fullRouteTrackUrl", "halfRouteTrackUrl")) {
            if (!out.containsKey(field)) continue;
            String path = out.get(field).split("[?#]")[0].toLowerCase(java.util.Locale.ROOT);
            if (!(path.endsWith(".gpx") || path.endsWith(".kml") || path.endsWith(".fit") || path.endsWith(".tcx"))) {
                notes.add(FIELDS.get(field) + "不是 GPX/KML/FIT/TCX 轨迹文件直链，已丢弃");
                out.remove(field);
            }
        }
        return new Validated(out, notes);
    }

    /** 组别清洗：只保留全程马拉松/半程马拉松/10公里，欢乐跑/亲子/健康跑/5公里等一律剔除。 */
    static String cleanEvents(String raw) {
        if (raw == null || raw.isBlank()) return null;
        LinkedHashSet<String> kept = new LinkedHashSet<>();
        for (String token : raw.split("[、,，/；;|+]")) {
            String t = token.trim();
            if (t.isBlank()) continue;
            if (t.contains("欢乐") || t.contains("亲子") || t.contains("健康") || t.contains("家庭")
                    || t.contains("迷你") || t.contains("趣味")) continue;
            if (t.contains("半程") || t.contains("半马") || t.contains("21.0975") || t.contains("21公里"))
                kept.add("半程马拉松");
            else if (t.contains("10公里") || t.toLowerCase().contains("10km") || t.equalsIgnoreCase("10k"))
                kept.add("10公里");
            else if (t.contains("全程") || t.contains("全马") || t.contains("42.195") || t.equals("马拉松"))
                kept.add("全程马拉松");
            // 其他（5公里/越野/徒步等）不属正式组别，直接剔除
        }
        if (kept.isEmpty()) return null;
        List<String> ordered = FORMAL_EVENTS.stream().filter(kept::contains).toList();
        return String.join("、", ordered);
    }

    static List<String> eventCategories(String events) {
        if (events == null || events.isBlank()) return List.of();
        return FORMAL_EVENTS.stream().filter(events::contains).toList();
    }

    /**
     * 规模规则：scale 是正式组别总规模。
     * 全/半/10 分项与组别对应齐全才相加；只知部分分项则留空并说明；
     * 总人数含欢乐跑等非正式组别时不分配、留空；总人数为正式组别总规模时直接采用。
     */
    static ScaleResult resolveScale(List<String> categories, Integer fullScale, Integer halfScale,
                                    Integer tenScale, Integer totalScale, boolean totalIncludesFunRun) {
        Map<String, Integer> parts = new LinkedHashMap<>();
        if (positive(fullScale)) parts.put("全程马拉松", fullScale);
        if (positive(halfScale)) parts.put("半程马拉松", halfScale);
        if (positive(tenScale)) parts.put("10公里", tenScale);
        if (!categories.isEmpty() && parts.keySet().containsAll(categories)) {
            int sum = categories.stream().mapToInt(parts::get).sum();
            return new ScaleResult(sum, null);
        }
        if (!parts.isEmpty()) {
            if (categories.isEmpty() && parts.size() == 1)
                return new ScaleResult(parts.values().iterator().next(), null);
            return new ScaleResult(null, "规模只知部分组别分项（" + parts + "），正式组别总规模留空待官方确认");
        }
        if (positive(totalScale)) {
            if (totalIncludesFunRun)
                return new ScaleResult(null, "已知总人数 " + totalScale
                    + " 含欢乐跑等非正式组别，不分配到正式组别，规模留空待官方确认");
            return new ScaleResult(totalScale, null);
        }
        return new ScaleResult(null, null);
    }

    private static boolean positive(Integer value) { return value != null && value > 0 && value <= 500000; }

    /** 省份只接受标准省名（容忍省/市/自治区/特别行政区后缀），垃圾碎片丢弃。 */
    static String cleanProvince(String raw) {
        if (raw == null) return null;
        String value = raw.trim().replaceAll("(特别行政区|自治区|省|市)$", "").trim();
        return PROVINCES.contains(value) ? value : null;
    }

    /** 城市：已知城市表或纯中文地名才接受，含符号/数字/过长的垃圾值丢弃。 */
    static String cleanCity(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        String stripped = value.replaceAll("市$", "");
        if (CityCoordinates.of(stripped) != null) return stripped;
        if (CityCoordinates.of(value) != null) return value;
        if (stripped.matches("[\\u4e00-\\u9fa5]{2,6}(（[\\u4e00-\\u9fa5]{2,8}）)?")) return stripped;
        return null;
    }

    /** 日期解析：yyyy-MM-dd / yyyy/MM/dd / yyyy年M月d日，严格校验真实日期。 */
    static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.trim();
        Matcher m = Pattern.compile("^(\\d{4})[-/年](\\d{1,2})[-/月](\\d{1,2})日?$").matcher(value);
        if (!m.matches()) return null;
        try {
            LocalDate date = LocalDate.of(Integer.parseInt(m.group(1)),
                Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            return date.getYear() >= 2000 && date.getYear() <= 2100 ? date : null;
        } catch (Exception e) {
            return null;
        }
    }

    // ================= 去重 =================

    /** 赛事核心名：去年份/届次/空白标点，用于同名判定。 */
    static String coreName(String name) {
        if (name == null) return "";
        return name.replaceAll("20\\d\\d", "").replaceAll("第\\d+届", "")
            .replaceAll("[\\s·\\-—_()（）【】\\[\\]]", "").trim();
    }

    /** 检索候选去重标记：同名核心+同日期，或同城同日，视为库中已有。 */
    static Long findExistingId(List<RaceService.Race> existing, String name, String raceDate, String city) {
        String core = coreName(name);
        LocalDate date = parseDate(raceDate);
        if (date == null) return null;
        for (RaceService.Race r : existing) {
            if (!date.equals(r.raceDate())) continue;
            if (!core.isBlank() && core.equals(coreName(r.name()))) return r.id();
            if (city != null && !city.isBlank() && city.equals(r.city())) return r.id();
        }
        return null;
    }

    /** 入库去重（更严格）：同核心名+同比赛日期才算重复，同城同年多场不误判。 */
    static Long findDuplicateId(List<RaceService.Race> existing, String name, String raceDate) {
        String core = coreName(name);
        LocalDate date = parseDate(raceDate);
        if (core.isBlank() || date == null) return null;
        for (RaceService.Race r : existing)
            if (date.equals(r.raceDate()) && core.equals(coreName(r.name()))) return r.id();
        return null;
    }

    // ================= 提示词与来源拼装 =================

    /**
     * 提取规则：web=true 为 AI 自带联网（模型用 web_search 自主搜索+打开官网），
     * web=false 为后端检索来源拼装提取。两者字段清单与不编造原则一致。
     */
    private String extractionRules(boolean web) {
        return (web
            ? "你是马拉松赛事数据提取器。你已启用联网搜索：必须先搜索并打开组委会官网、田协、政府体育局等官方页面核实，"
                + "优先官网规程/报名须知/赛事介绍页；查不到的字段一律不要输出、不要编造、不要用往年数据冒充本届、不要凭记忆作答。"
            : "你是马拉松赛事数据提取器，只能依据下面给出的联网来源提取，来源里没有的字段一律不要输出、不要编造、不要用往年数据冒充本届。")
            + "对照赛事表全部字段尽量查全，按下面字段映射的格式、示例与长度上限返回：" + FIELD_MAPPING
            + "intro 依据官网介绍概括，官网无介绍则不要输出；图片只给官网直链、不要搜索缩略图。"
            + "比赛路线必须打开官网比赛路线页核实：路线图图片、逐路文字、轨迹文件下载链接三样分别提取，查不到留空，绝不按路名拼造 GPS。"
            + "每个字段在 fieldSources 里标注来源 URL 与可信度：官方确认（组委会官网/田协/政府）/多源一致/单一可靠/非官方/冲突/暂无；"
            + "不同来源说法不一致时把冲突写进 conflicts 并选官方来源的值。只输出 JSON，不要解释。今天是 " + today() + "。";
    }

    /** 来源拼装：标题+URL+是否官方+摘要+正文摘录，控制总长避免超上下文。 */
    private String sourceBundle(List<Source> sources, int fetchCount, int perSourceChars) {
        StringBuilder bundle = new StringBuilder();
        int fetched = 0;
        for (int i = 0; i < sources.size(); i++) {
            Source s = sources.get(i);
            bundle.append("[来源").append(i + 1).append("] ").append(s.title())
                .append("\nURL: ").append(s.url())
                .append(s.official() ? "（官方来源）" : "")
                .append("\n摘要: ").append(AiModelService.abbreviate(s.snippet(), 500));
            if (fetched < fetchCount) {
                String text = raceSearch.fetchText(s.url());
                if (!text.isBlank()) {
                    fetched++;
                    bundle.append("\n正文摘录: ")
                        .append(text.length() <= perSourceChars ? text : text.substring(0, perSourceChars));
                }
            }
            bundle.append("\n\n");
            if (bundle.length() > 36000) break;
        }
        return bundle.toString();
    }

    // ================= 数据映射工具 =================

    private Map<String, Object> raceRow(long raceId) {
        var rows = jdbc.queryForList("SELECT * FROM race_event WHERE id=?", raceId);
        if (rows.isEmpty()) throw new ApiException(404, "赛事不存在");
        return rows.get(0);
    }

    /** race_event 行 → 字段 Map（只含 AI 可维护字段，空值不放）。 */
    static Map<String, String> rowFields(Map<String, Object> row) {
        Map<String, String> map = new LinkedHashMap<>();
        put(map, "name", row.get("name"));
        put(map, "shortName", row.get("short_name"));
        put(map, "edition", row.get("edition"));
        put(map, "raceDate", row.get("race_date"));
        put(map, "startTime", row.get("start_time"));
        put(map, "province", row.get("province"));
        put(map, "city", row.get("city"));
        put(map, "district", row.get("district"));
        put(map, "countryRegion", row.get("country_region"));
        put(map, "startPoint", row.get("start_point"));
        put(map, "finishPoint", row.get("finish_point"));
        put(map, "events", row.get("events"));
        put(map, "scale", row.get("scale"));
        put(map, "levelWa", row.get("level_wa"));
        put(map, "levelCaa", row.get("level_caa"));
        put(map, "statusOverride", row.get("status_override"));
        put(map, "registrationStart", row.get("registration_start"));
        put(map, "registrationEnd", row.get("registration_end"));
        put(map, "lotteryDate", row.get("lottery_date"));
        put(map, "paymentDeadline", row.get("payment_deadline"));
        put(map, "entryFee", row.get("entry_fee"));
        put(map, "officialWebsite", row.get("official_website"));
        put(map, "registrationUrl", row.get("registration_url"));
        put(map, "routeMapUrl", row.get("route_map_url"));
        put(map, "statusNote", row.get("status_note"));
        put(map, "sourceUrl", row.get("source_url"));
        put(map, "landmark", row.get("landmark"));
        put(map, "courseIntro", row.get("course_intro"));
        put(map, "elevationGain", row.get("elevation_gain"));
        put(map, "cutoffTime", row.get("cutoff_time"));
        put(map, "intro", row.get("intro"));
        put(map, "routePageUrl", row.get("route_page_url"));
        put(map, "routeDescription", row.get("route_description"));
        put(map, "fullRouteTrackUrl", row.get("full_route_track_url"));
        put(map, "halfRouteTrackUrl", row.get("half_route_track_url"));
        return map;
    }

    private static void put(Map<String, String> map, String field, Object value) {
        String text = str(value);
        if (text != null && !text.isBlank()) map.put(field, text.trim());
    }

    /** 字段 Map → RaceInput；imageUrl/seriesKey 由调用方带入现有值，避免补全时被清空。 */
    static RaceService.RaceInput toInput(Map<String, String> f, String imageUrl, String seriesKey) {
        return new RaceService.RaceInput(
            f.get("name"), f.get("shortName"), f.get("edition"), parseDate(f.get("raceDate")),
            f.get("startTime"), f.get("province"), f.get("city"), f.get("district"),
            f.get("countryRegion"), f.get("startPoint"), f.get("finishPoint"), f.get("events"),
            parseInt(f.get("scale")), f.get("levelWa"), f.get("levelCaa"), f.get("statusOverride"),
            parseDate(f.get("registrationStart")), parseDate(f.get("registrationEnd")),
            parseDate(f.get("lotteryDate")), parseDate(f.get("paymentDeadline")), f.get("entryFee"),
            f.get("officialWebsite"), f.get("registrationUrl"), f.get("routeMapUrl"),
            f.get("statusNote"), f.get("sourceUrl"), imageUrl, f.get("landmark"),
            f.get("courseIntro"), f.get("elevationGain"), f.get("cutoffTime"), seriesKey,
            f.get("intro"), f.get("routePageUrl"), f.get("routeDescription"),
            f.get("fullRouteTrackUrl"), f.get("halfRouteTrackUrl"));
    }

    static Map<String, String> rawFields(JsonNode node) {
        Map<String, String> map = new LinkedHashMap<>();
        if (node == null || !node.isObject()) return map;
        node.fields().forEachRemaining(e -> {
            if (e.getValue() == null || e.getValue().isNull()) return;
            String value = e.getValue().isNumber()
                ? String.valueOf(e.getValue().longValue()) : e.getValue().asText("");
            if (!value.isBlank()) map.put(e.getKey(), value.trim());
        });
        return map;
    }

    static Map<String, FieldSource> fieldSources(JsonNode node, Map<String, String> fields) {
        Map<String, FieldSource> map = new LinkedHashMap<>();
        if (node != null && node.isObject()) {
            node.fields().forEachRemaining(e -> {
                JsonNode v = e.getValue();
                String url = v == null ? "" : v.path("sourceUrl").asText("");
                String confidence = v == null ? "暂无" : v.path("confidence").asText("暂无");
                if (!CONFIDENCES.contains(confidence)) confidence = "暂无";
                map.put(e.getKey(), new FieldSource(url, confidence));
            });
        }
        for (String field : fields.keySet())
            map.putIfAbsent(field, new FieldSource("", "暂无"));
        return map;
    }

    private static int yearOf(String raceDate, String name) {
        LocalDate date = parseDate(raceDate);
        if (date != null) return date.getYear();
        Matcher m = Pattern.compile("(20\\d\\d)").matcher(name == null ? "" : name);
        return m.find() ? Integer.parseInt(m.group(1)) : today().getYear();
    }

    static LocalDate today() { return LocalDate.now(ZoneId.of("Asia/Shanghai")); }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private static String str(Object value) { return value == null ? null : value.toString(); }
    private static String abbreviate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
    private static String joinReply(String reply, String detail) {
        if (reply == null || reply.isBlank()) return detail;
        if (detail == null || detail.isBlank() || reply.contains(detail)) return reply;
        return reply + "\n" + detail;
    }
    static Integer parseInt(String value) {
        if (value == null || value.isBlank()) return null;
        try { return Integer.parseInt(value.replaceAll("[^0-9-]", "")); }
        catch (Exception e) { return null; }
    }
    static Integer intOrNull(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (node.isNumber()) return node.intValue();
        return parseInt(node.asText(""));
    }
    static Long longOrNull(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (node.isNumber()) return node.longValue();
        try { return Long.parseLong(node.asText("").trim()); }
        catch (Exception e) { return null; }
    }
    static String textOrNull(JsonNode node) {
        if (node == null || node.isNull()) return null;
        String value = node.asText("").trim();
        return value.isBlank() || "null".equals(value) ? null : value;
    }
    private static Instant instantOf(Object value) {
        if (value instanceof Timestamp ts) return ts.toInstant();
        if (value instanceof java.time.LocalDateTime ldt)
            return ldt.atZone(ZoneId.of("Asia/Shanghai")).toInstant();
        return null;
    }
}
