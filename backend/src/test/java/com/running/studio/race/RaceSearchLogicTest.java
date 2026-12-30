package com.running.studio.race;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

/** 联网检索补全：搜索页解析、官方页字段解析、SSRF 防护（mock 页面，不真联网）。 */
class RaceSearchLogicTest {
    @Test void parseSearchPages() {
        String bing = "<li class=\"b_algo\"><h2><a href=\"https://www.hengqin.gov.cn/marathon2027\">2027横琴马拉松</a></h2></li>"
            + "<li class=\"b_algo\"><h2><a href=\"https://www.zuicool.com/event/1\">最酷赛事</a></h2></li>";
        var results = RaceSearchService.parseBing(bing);
        assertEquals(2, results.size());
        assertTrue(results.get(0).official(), "gov.cn 应判官方");
        assertFalse(results.get(1).official(), "聚合站不应判官方");

        String ddg = "<a class=\"result__a\" href=\"//duckduckgo.com/l/?uddg=https%3A%2F%2Fwww.athletics.org.cn%2Frace&amp;rut=x\">田协</a>";
        var ddgResults = RaceSearchService.parseDdg(ddg);
        assertEquals(1, ddgResults.size());
        assertEquals("https://www.athletics.org.cn/race", ddgResults.get(0).url());
    }

    @Test void parseOfficialPageFields() {
        String text = "2027横琴马拉松竞赛规程 第9届 比赛时间：2027年12月26日 上午07:30发令。"
            + "项目设全程马拉松、半程马拉松，规模20000人。报名时间2027年8月18日至9月12日，报名费全程150元 半程120元。"
            + "起点：横琴金融岛中央公园，终点：横琴金融岛中央公园。本赛事为中国田径协会A类赛事。";
        var f = RaceSearchService.parseFields(text, 2027);
        assertEquals("2027-12-26", f.get("raceDate"));
        assertEquals("07:30", f.get("startTime"));
        assertTrue(f.get("events").contains("全程马拉松") && f.get("events").contains("半程马拉松"));
        assertEquals("20000", f.get("scale"));
        assertEquals("2027-08-18", f.get("registrationStart"));
        assertEquals("2027-09-12", f.get("registrationEnd"));
        assertTrue(f.get("entryFee").contains("150"));
        assertEquals("横琴金融岛中央公园", f.get("startPoint"));
        assertEquals("A", f.get("levelCaa"));
        assertEquals("第9届", f.get("edition"));
    }

    @Test void wrongYearNotParsed() {
        var f = RaceSearchService.parseFields("比赛时间：2025年12月28日 举行", 2027);
        assertFalse(f.containsKey("raceDate"), "年份不符的日期不应采纳");
    }

    @Test void ssrfRejected() {
        assertThrows(Exception.class, () -> RaceSearchService.assertPublicUrl("http://localhost:8080/admin"));
        assertThrows(Exception.class, () -> RaceSearchService.assertPublicUrl("http://127.0.0.1/"));
        assertThrows(Exception.class, () -> RaceSearchService.assertPublicUrl("http://192.168.1.1/"));
        assertThrows(Exception.class, () -> RaceSearchService.assertPublicUrl("file:///etc/passwd"));
        assertThrows(Exception.class, () -> RaceSearchService.assertPublicUrl("https://user:pass@example.com/"));
    }

    @Test void searchWithMockTransport() {
        RaceSearchService.Transport mock = url -> {
            if (url.contains("bing.com"))
                return "<li class=\"b_algo\"><h2><a href=\"https://www.hengqin.gov.cn/m2027\">2027横琴马拉松官方</a></h2></li>";
            return "<html><body>2027横琴马拉松 比赛时间：2027年12月26日 上午07:30。"
                + "全程马拉松、半程马拉松，规模20000人。起点：横琴金融岛中央公园。</body></html>";
        };
        var result = new RaceSearchService(mock).search(
            new RaceSearchService.SearchInput("2027横琴马拉松副本", "珠海", "广东", 2027));
        assertEquals("2027-12-26", result.fields().get("raceDate"));
        assertEquals("https://www.hengqin.gov.cn/m2027", result.fields().get("sourceUrl"));
        assertEquals("https://www.hengqin.gov.cn", result.fields().get("officialWebsite"));
        assertEquals(1, result.sources().size());
    }

    @Test void notFoundMessage() {
        RaceSearchService.Transport mock = url -> "";
        var result = new RaceSearchService(mock).search(
            new RaceSearchService.SearchInput("不存在的赛事", "某市", "某省", 2027));
        assertTrue(result.fields().isEmpty());
        assertTrue(result.message().contains("未检索到相关记录"));
    }

    @Test void ddgLiteAndBingCkParse() {
        String lite = "<a rel=\"nofollow\" href=\"//duckduckgo.com/l/?uddg=https%3A%2F%2Fwww.hengqin.gov.cn%2Fpost_3838713.html&amp;rut=x\" class=\"result-link\">报名开始!12月28日，横琴马拉松鸣枪开跑</a>";
        var r = RaceSearchService.parseDdgLite(lite);
        assertEquals(1, r.size());
        assertEquals("https://www.hengqin.gov.cn/post_3838713.html", r.get(0).url());
        assertTrue(r.get(0).official());
        String b64 = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("https://www.hengqin.gov.cn/m".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("https://www.hengqin.gov.cn/m",
            RaceSearchService.decodeBingUrl("https://www.bing.com/ck/a?!&&p=x&u=a1" + b64 + "&ntb=1"));
    }

    /** 2025 横琴马拉松真实官方页形态（横琴政府网/规程转录）：无年份日期、报名月日、规模、起点括号写法。 */
    @Test void parseHengqin2025() {
        String text = "2025横琴人寿横琴马拉松将于12月28日（周日）上午7:30，在横琴金融岛中央公园鸣枪起跑。"
            + "赛事报名于9月26日15:00正式启动，至10月8日23:59截止。比赛时间：2025年12月28日(星期日)7:30。"
            + "项目及组别 马拉松(42.195公里);半程马拉松(21.0975公里);欢乐跑(约6公里)。"
            + "赛事规模：20000人。其中马拉松项目4000人，半程马拉松项目12000人。"
            + "横琴金融岛中央公园(起点)-汇通五路-横琴金融岛中央公园(终点)。报名费用：马拉松200元/人、半程马拉松200元/人。";
        var f = RaceSearchService.parseFields(text, 2025, "横琴马拉松", "珠海", "广东");
        assertEquals("2025横琴人寿横琴马拉松", f.get("name"), "全称应改为官方全称");
        assertEquals("横琴马拉松", f.get("shortName"));
        assertEquals("广东", f.get("province"));
        assertEquals("珠海", f.get("city"));
        assertEquals("2025-12-28", f.get("raceDate"));
        assertEquals("07:30", f.get("startTime"));
        assertTrue(f.get("events").contains("全程马拉松") && f.get("events").contains("半程马拉松"));
        assertFalse(f.get("events").contains("欢乐跑"), "欢乐跑不写入项目");
        assertEquals("16000", f.get("scale"), "规模只算全马4000+半马12000，不含欢乐跑");
        assertEquals("2025-09-26", f.get("registrationStart"));
        assertEquals("2025-10-08", f.get("registrationEnd"));
        assertTrue(f.get("entryFee").contains("200"));
        assertEquals("横琴金融岛中央公园", f.get("startPoint"));
        assertEquals("横琴金融岛中央公园", f.get("finishPoint"), "路线串终点取最后一段，不塞中间点");
    }

    /** 2025 南山半马形态：起终点分别标注带括号、预报名、抽签缴费、只有半马。 */
    @Test void parseNanshan2025() {
        String text = "2025深圳南山半程马拉松竞赛规程 比赛时间：2025年12月14日 上午7:30。"
            + "比赛地点：广东省深圳市南山区。项目：半程马拉松(21.0975公里)，规模20000人，另设欢乐跑。"
            + "预报名时间：2025年11月4日10:00至11月8日18:00。抽签缴费时间：11月18日至11月20日。"
            + "报名费：半程马拉松198元/人，欢乐跑80元/人。"
            + "起点：沙河西路后海二桥（深圳人才公园东门），终点：海德三道（深圳湾体育中心）。"
            + "组委会官网：www.szns-marathon.com。半程马拉松关门时间为分枪发令后3小时10分，第二枪关门北京时间11:00。";
        var f = RaceSearchService.parseFields(text, 2025, "南山半程马拉松", "深圳", "广东");
        assertEquals("2025深圳南山半程马拉松", f.get("name"));
        assertEquals("南山半程马拉松", f.get("shortName"));
        assertEquals("广东", f.get("province"));
        assertEquals("深圳", f.get("city"));
        assertEquals("南山区", f.get("district"));
        assertEquals("2025-12-14", f.get("raceDate"));
        assertEquals("07:30", f.get("startTime"));
        assertEquals("半程马拉松", f.get("events"), "只有半马，不误加全马/欢乐跑");
        assertEquals("20000", f.get("scale"));
        assertEquals("2025-11-04", f.get("registrationStart"));
        assertEquals("2025-11-08", f.get("registrationEnd"));
        assertEquals("2025-11-18", f.get("lotteryDate"));
        assertEquals("2025-11-20", f.get("paymentDeadline"));
        assertTrue(f.get("entryFee").contains("198") && !f.get("entryFee").contains("80"), f.get("entryFee"));
        assertEquals("沙河西路后海二桥（深圳人才公园东门）", f.get("startPoint"));
        assertEquals("海德三道（深圳湾体育中心）", f.get("finishPoint"));
        assertEquals("https://www.szns-marathon.com", f.get("officialWebsite"));
        assertEquals("半马：3小时10分", f.get("cutoffTime"), "取分枪时长不取第二枪钟点");
    }

    /** 关门时间多种写法 + 起跑时间写法。 */
    @Test void parseCutoffAndStartVariants() {
        // 横琴关门表
        var a = RaceSearchService.parseFields(
            "2025横琴马拉松 全程马拉松 半程马拉松 关门时间：半程马拉松 21.0975公里 3小时、马拉松 42.195公里 6小时。第一枪7:30发令。",
            2025, "横琴马拉松", "珠海", "广东");
        assertEquals("全马：6小时\n半马：3小时", a.get("cutoffTime"));
        assertEquals("07:30", a.get("startTime"));
        // 分枪发令后双值
        var b = RaceSearchService.parseFields(
            "2025横琴马拉松 全程马拉松 半程马拉松 关门时间为分枪发令后6小时15分/3小时15分。比赛时间：2025年12月28日 7:30。",
            2025, "横琴马拉松", "珠海", "广东");
        assertEquals("全马：6小时15分\n半马：3小时15分", b.get("cutoffTime"));
        assertEquals("07:30", b.get("startTime"));
        // 分段关门表取终点行，不取 5 公里行
        var c = RaceSearchService.parseFields(
            "2025横琴马拉松 全程马拉松 分段关门时间：5公里 50分钟，10公里 1小时30分，终点 6小时。7时30分发令。",
            2025, "横琴马拉松", "珠海", "广东");
        assertEquals("全马：6小时", c.get("cutoffTime"));
        assertEquals("07:30", c.get("startTime"));
    }

    /** 起终点合写形态。 */
    @Test void parseSameStartFinish() {
        var f = RaceSearchService.parseFields(
            "2025横琴马拉松 比赛起终点：横琴金融岛中央公园。报名时间9月26日至10月8日。", 2025, "横琴马拉松", "珠海", "广东");
        assertEquals("横琴金融岛中央公园", f.get("startPoint"));
        assertEquals("横琴金融岛中央公园", f.get("finishPoint"));
    }

    /** Bing 返回无关英文结果时不能挡住 DDG lite 的官方候选（本地未检索到根源回归）。 */
    @Test void irrelevantBingDoesNotBlockDdgLite() {
        RaceSearchService.Transport mock = url -> {
            if (url.contains("lite.duckduckgo"))
                return "<a href=\"//duckduckgo.com/l/?uddg=https%3A%2F%2Fwww.hengqin.gov.cn%2Fpost_1.html&amp;rut=x\">报名开始!12月28日，横琴马拉松鸣枪开跑</a>";
            if (url.contains("bing.com"))
                return "<li class=\"b_algo\"><h2><a href=\"https://en.wikipedia.org/wiki/2025\">2025 - Wikipedia</a></h2></li>";
            return "<html><body>2025横琴马拉松 比赛时间：2025年12月28日 上午7:30 全程马拉松 半程马拉松 规模20000人</body></html>";
        };
        var result = new RaceSearchService(mock).search(
            new RaceSearchService.SearchInput("2025横琴马拉松", "珠海", "广东", 2025));
        assertEquals("2025-12-28", result.fields().get("raceDate"));
        assertFalse(result.candidates().isEmpty());
        assertEquals("https://www.hengqin.gov.cn/post_1.html", result.candidates().get(0).url());
    }

    /** 国内引擎结果页解析：百度 mu 真实地址、搜狗 /link 跳转、360 data-mdurl。 */
    @Test void parseCnSearchPages() {
        String baidu = "<div class=\"result c-container new-pmd\" mu=\"https://www.hengqin.gov.cn/post_3838713.html\">"
            + "<h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=abc\">报名开始！<em>2025横琴马拉松</em>鸣枪开跑</a></h3></div>"
            + "<div class=\"result\"><h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=def\">2025横琴马拉松官网</a></h3></div>";
        var b = RaceSearchService.parseBaidu(baidu);
        assertEquals(2, b.size());
        assertEquals("https://www.hengqin.gov.cn/post_3838713.html", b.get(0).url());
        assertTrue(b.get(0).official(), "mu 指向 gov.cn 应判官方");
        assertTrue(b.get(0).title().contains("2025横琴马拉松"));

        String sogou = "<div class=\"vrwrap\"><h3 class=\"vr-title\"><a href=\"/link?url=hedJjaC291abc\" target=\"_blank\">2025横琴马拉松报名开启</a></h3></div>"
            + "<h3 class=\"vr-title\"><a data-url=\"https://www.hengqinmarathon.com/news\" href=\"/link?url=x\">横琴马拉松官网</a></h3>";
        var sg = RaceSearchService.parseSogou(sogou);
        assertEquals(2, sg.size());
        assertEquals("https://www.sogou.com/link?url=hedJjaC291abc", sg.get(0).url());
        assertEquals("https://www.hengqinmarathon.com/news", sg.get(1).url());

        String so = "<li class=\"res-list\"><h3 class=\"res-title\"><a href=\"https://www.so.com/link?m=xyz\" data-mdurl=\"https://www.marathon.org.cn/race/hengqin2025\">2025横琴马拉松</a></h3></li>";
        var soR = RaceSearchService.parseSo360(so);
        assertEquals(1, soR.size());
        assertEquals("https://www.marathon.org.cn/race/hengqin2025", soR.get(0).url());
    }

    /** 国内网络场景：DDG/Bing 超时不可达，百度返回官方候选即可补全，且引擎状态可见。 */
    @Test void baiduWorksWhenDdgUnreachable() {
        RaceSearchService.Transport mock = url -> {
            if (url.contains("baidu.com/s"))
                return "<div class=\"result c-container\" mu=\"https://www.hengqin.gov.cn/post_1.html\">"
                    + "<h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=a\">2025横琴马拉松报名开始</a></h3></div>";
            if (url.contains("duckduckgo") || url.contains("bing.com"))
                throw new java.net.http.HttpTimeoutException("request timed out");
            if (url.contains("sogou.com") || url.contains("so.com")) return "<html>无结果</html>";
            return "<html><body>2025横琴马拉松 比赛时间：2025年12月28日 上午7:30 全程马拉松 半程马拉松 规模20000人</body></html>";
        };
        var result = new RaceSearchService(mock).search(
            new RaceSearchService.SearchInput("2025横琴马拉松", "珠海", "广东", 2025));
        assertEquals("2025-12-28", result.fields().get("raceDate"));
        var baidu = result.engines().stream().filter(e -> e.engine().equals("百度")).findFirst().orElseThrow();
        assertEquals("成功", baidu.state());
        var ddg = result.engines().stream().filter(e -> e.engine().equals("DuckDuckGo")).findFirst().orElseThrow();
        assertEquals("超时", ddg.state());
    }

    /** 全部引擎被验证码拦截时，失败提示带每引擎状态，管理员能判断是网络拦截。 */
    @Test void captchaDiagnosticsInMessage() {
        RaceSearchService.Transport mock = url -> "<html><body>安全验证 请输入验证码后继续访问</body></html>";
        var result = new RaceSearchService(mock).search(
            new RaceSearchService.SearchInput("2025横琴马拉松", "珠海", "广东", 2025));
        assertTrue(result.fields().isEmpty());
        assertTrue(result.message().contains("百度 验证码拦截"), result.message());
        assertTrue(result.message().contains("搜狗 验证码拦截"), result.message());
        assertEquals(6, result.engines().size());
        assertTrue(result.engines().stream().allMatch(e -> e.state().equals("验证码拦截")));
    }

    /** 2025-12-28 本地实测垃圾值回归：省份「馈丨海南」城市「严查海口」丢弃，横琴→广东/珠海/横琴区。 */
    @Test void garbageProvinceCityDiscarded() {
        String text = "2025横琴人寿保险横琴马拉松 比赛时间：2025年12月28日 上午7:30。"
            + "反馈丨海南省严查海口市相关新闻。横琴马拉松全程马拉松 半程马拉松。"
            + "起点：珠海市横琴金融岛中央公园，终点：珠海市横琴金融岛中央公园。";
        var f = RaceSearchService.parseFields(text, 2025, "横琴马拉松", "", "");
        assertEquals("广东", f.get("province"));
        assertEquals("珠海", f.get("city"));
        assertEquals("横琴区", f.get("district"));
    }

    /** 规模分项不全不误报：只有半马12000+总规模20000含欢乐跑4000 → 16000；无总规模留空。 */
    @Test void partialScaleNotReported() {
        var a = RaceSearchService.parseFields(
            "2025横琴马拉松 全程马拉松 半程马拉松项目12000人，赛事规模20000人，欢乐跑4000人。",
            2025, "横琴马拉松", "", "");
        assertEquals("16000", a.get("scale"));
        var b = RaceSearchService.parseFields(
            "2025横琴马拉松 全程马拉松 半程马拉松项目12000人。", 2025, "横琴马拉松", "", "");
        assertFalse(b.containsKey("scale"), "分项不全不应把12000当总规模");
    }

    /** 日期串值校验：报名在比赛之后、抽签早于报名开始 → 丢弃。 */
    @Test void crossedDatesDiscarded() {
        var f = RaceSearchService.parseFields(
            "2025横琴马拉松 比赛时间：2025年12月28日。报名时间2026年1月5日至1月10日。"
            + "全程马拉松 半程马拉松。", 2025, "横琴马拉松", "", "");
        assertFalse(f.containsKey("registrationStart"));
        var g = RaceSearchService.parseFields(
            "2025横琴马拉松 比赛时间：2025年12月28日。报名时间2025年9月26日至10月8日。"
            + "抽签结果9月1日公布。全程马拉松 半程马拉松。", 2025, "横琴马拉松", "", "");
        assertEquals("2025-09-26", g.get("registrationStart"));
        assertFalse(g.containsKey("lotteryDate"), "抽签早于报名开始为串值应丢弃");
    }

    /** 规程关门表终点行 + 报名费表格写法 + 中文届次。 */
    @Test void rulePageCutoffFeeEdition() {
        String text = "2025横琴人寿横琴马拉松竞赛规程 第六届 全程马拉松 半程马拉松。"
            + "关门时间表：5公里 55分 10公里 1小时30分 半程马拉松 21.0975公里 3小时 "
            + "25公里 3小时35分 40公里 5小时45分 42.195公里 6小时。"
            + "报名费：马拉松项目 人民币200元 半程马拉松 人民币200元。";
        var f = RaceSearchService.parseFields(text, 2025, "横琴马拉松", "", "");
        assertEquals("全马：6小时\n半马：3小时", f.get("cutoffTime"));
        assertTrue(f.get("entryFee").contains("200"), f.get("entryFee"));
        assertEquals("第六届", f.get("edition"));
    }

    /** 无关城市页字段不采用、来源链接只认官方：聚合站串日期被官网规程页覆盖。 */
    @Test void aggregatorFieldsOverriddenByOfficial() {
        RaceSearchService.Transport mock = url -> {
            if (url.contains("baidu.com/s"))
                return "<div class=\"result c-container\" mu=\"https://www.360changshi.com/news1\">"
                    + "<h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=a\">2025横琴马拉松报名</a></h3></div>"
                    + "<div class=\"result c-container\" mu=\"https://www.hengqinmarathon.com/race-255.html\">"
                    + "<h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=b\">2025横琴马拉松竞赛规程</a></h3></div>";
            if (url.contains("360changshi"))
                return "<html><body>2025横琴马拉松 横琴马拉松 比赛时间：2025年12月28日。"
                    + "报名时间2025年10月29日至11月7日。海南省海口市新闻。全程马拉松 半程马拉松项目12000人。</body></html>";
            if (url.contains("hengqinmarathon"))
                return "<html><body>2025横琴人寿横琴马拉松竞赛规程 比赛时间：2025年12月28日 上午7:30。"
                    + "报名时间2025年9月26日至10月8日。马拉松项目4000人，半程马拉松项目12000人，欢乐跑4000人。"
                    + "关门时间：21.0975公里 3小时 42.195公里 6小时。报名费：马拉松项目 人民币200元。</body></html>";
            return "<html>无结果</html>";
        };
        var result = new RaceSearchService(mock).search(
            new RaceSearchService.SearchInput("横琴马拉松", "", "", 2025));
        assertEquals("广东", result.fields().get("province"));
        assertEquals("珠海", result.fields().get("city"));
        assertEquals("16000", result.fields().get("scale"));
        assertEquals("2025-09-26", result.fields().get("registrationStart"), "官网规程报名日期应覆盖聚合站串值");
        assertEquals("全马：6小时\n半马：3小时", result.fields().get("cutoffTime"));
        assertTrue(result.fields().get("sourceUrl").contains("hengqinmarathon.com"),
            "核实来源应为组委会官网而非聚合站：" + result.fields().get("sourceUrl"));
    }

    /** 同年两场消歧：2025横琴3月延期届与12月当年届不得混选，优先同系列同月份/最晚场次。 */
    @Test void sameYearTwoEditionsDisambiguated() {
        RaceSearchService.Transport mock = url -> {
            if (url.contains("baidu.com/s"))
                return "<div class=\"result c-container\" mu=\"https://www.hengqin.gov.cn/mar.html\">"
                    + "<h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=a\">2025横琴马拉松3月开跑</a></h3></div>"
                    + "<div class=\"result c-container\" mu=\"https://www.hengqin.gov.cn/dec.html\">"
                    + "<h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=b\">2025横琴马拉松12月开跑</a></h3></div>"
                    + "<div class=\"result c-container\" mu=\"https://www.hengqinmarathon.com/race-255.html\">"
                    + "<h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=c\">横琴人寿横琴马拉松竞赛规程</a></h3></div>";
            if (url.contains("mar.html"))
                return "<html><body>2025横琴人寿横琴马拉松 比赛时间：2025年3月23日 上午7:00。"
                    + "全程马拉松 半程马拉松 规模14000人。报名时间2025年1月6日至1月15日。报名费200元。</body></html>";
            if (url.contains("dec.html"))
                return "<html><body>2025横琴人寿保险横琴马拉松 比赛时间：2025年12月28日 上午7:30。"
                    + "马拉松项目4000人，半程马拉松项目12000人，欢乐跑4000人。"
                    + "报名时间2025年9月26日至10月8日。报名费200元。起点：横琴金融岛中央公园。</body></html>";
            if (url.contains("hengqinmarathon"))
                return "<html><body>横琴人寿横琴马拉松竞赛规程 比赛时间：2026年12月27日 上午7:30。"
                    + "全程马拉松 半程马拉松 关门时间表：21.0975公里 3小时 42.195公里 6小时。</body></html>";
            return "<html>无结果</html>";
        };
        var result = new RaceSearchService(mock).search(new RaceSearchService.SearchInput(
            "横琴马拉松", "", "", 2025, null, java.util.List.of("2026-12-27")));
        assertEquals("2025-12-28", result.fields().get("raceDate"), "应选12月当年届而非3月延期届");
        assertEquals("07:30", result.fields().get("startTime"));
        assertEquals("16000", result.fields().get("scale"), "不得混入3月规模14000");
        assertEquals("2025-09-26", result.fields().get("registrationStart"), "不得混入3月报名日期");
        assertEquals("2025横琴人寿保险横琴马拉松", result.fields().get("name"), "全称取最长含保险");
        assertEquals("全马：6小时\n半马：3小时", result.fields().get("cutoffTime"),
            "规程页已更新为下一届也应补关门时间");
        assertTrue(result.note().contains("同年多场") && result.note().contains("2025-12-28"), result.note());
        // 检索检查锚点：已有日期为3月时只取3月场次
        var anchored = new RaceSearchService(mock).search(new RaceSearchService.SearchInput(
            "横琴马拉松", "", "", 2025, "2025-03-23", java.util.List.of("2026-12-27")));
        assertEquals("2025-03-23", anchored.fields().get("raceDate"));
        assertEquals("14000", anchored.fields().get("scale"));
        assertEquals("2025-01-06", anchored.fields().get("registrationStart"));
    }

    /** 抽签/缴费与报名起止完全相同为误提取丢弃；关门表空格数字形态可解析。 */
    @Test void lotteryIdenticalToRegistrationDiscardedAndCutoffSpaced() {
        var f = RaceSearchService.parseFields(
            "2025横琴马拉松 比赛时间：2025年12月28日。报名时间2025年9月26日至10月8日。"
            + "抽签缴费时间2025年9月26日至10月8日。全程马拉松 半程马拉松。",
            2025, "横琴马拉松", "", "");
        assertFalse(f.containsKey("lotteryDate"), "抽签=报名开始为误提取");
        assertFalse(f.containsKey("paymentDeadline"), "缴费=报名截止为误提取");
        var g = RaceSearchService.parseFields(
            "2025横琴 人寿 保险 横琴马拉松 全程马拉松 半程马拉松 关门时间：21.0975 公里 3 小时，42.195 公里 6 小时。",
            2025, "横琴马拉松", "", "");
        assertEquals("全马：6小时\n半马：3小时", g.get("cutoffTime"));
        assertEquals("2025横琴人寿保险横琴马拉松", g.get("name"), "汉字间空格归一化后全称含保险");
    }

    /** 单个分项不当总规模：只抓到全马4000留空；分项规模误采为总规模也留空。 */
    @Test void singleScalePartLeftBlank() {
        var a = RaceSearchService.parseFields(
            "2025横琴马拉松 比赛时间：2025年12月28日。全程马拉松 半程马拉松 马拉松项目4000人。",
            2025, "横琴马拉松", "", "");
        assertFalse(a.containsKey("scale"), "只抓到全马分项4000不应填总规模");
        var b = RaceSearchService.parseFields(
            "2025横琴马拉松 全程马拉松 半程马拉松 赛事规模4000人 马拉松项目4000人。",
            2025, "横琴马拉松", "", "");
        assertFalse(b.containsKey("scale"), "总规模等于单分项多半误采，宁留空");
        var c = RaceSearchService.parseFields(
            "2025横琴马拉松 全程马拉松 半程马拉松 全马4000、半马12000，1.6万人参赛。",
            2025, "横琴马拉松", "", "");
        assertEquals("16000", c.get("scale"), "摘要写法分项无「人」也应相加");
    }

    /** 起终点尾部残留清洗。 */
    @Test void pointTailResidueCleaned() {
        var f = RaceSearchService.parseFields(
            "2025横琴马拉松 起点：横琴金融岛中央公园　　【点击报名】，终点：横琴金融岛中央公园　　【。",
            2025, "横琴马拉松", "", "");
        assertEquals("横琴金融岛中央公园", f.get("startPoint"));
        assertEquals("横琴金融岛中央公园", f.get("finishPoint"));
    }

    /** 官网直抓：搜索只给官网首页，站内规程/报名须知链接深挖补报名期费用关门规模级别。 */
    @Test void officialSiteDeepFetch() {
        RaceSearchService.Transport mock = url -> {
            if (url.contains("baidu.com/s"))
                return "<div class=\"result c-container\" mu=\"https://www.hengqinmarathon.com/\">"
                    + "<h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=a\">2025横琴马拉松官网</a></h3></div>";
            if (url.equals("https://www.hengqinmarathon.com/"))
                return "<html><body>2025横琴人寿保险横琴马拉松 比赛时间：2025年12月28日 上午7:30。"
                    + "全程马拉松 半程马拉松。"
                    + "<a href=\"/race-255.html\">竞赛规程</a><a href=\"/news/reg.html\">报名须知</a></body></html>";
            if (url.contains("race-255"))
                return "<html><body>横琴人寿保险横琴马拉松竞赛规程 全程马拉松 半程马拉松。"
                    + "马拉松项目4000人，半程马拉松项目12000人，欢乐跑4000人。"
                    + "关门时间表：21.0975公里 3小时 42.195公里 6小时。中国田径协会A类赛事。</body></html>";
            if (url.contains("news/reg"))
                return "<html><body>2025横琴马拉松报名须知 报名时间2025年9月26日至10月8日。"
                    + "报名费：马拉松项目 人民币200元 半程马拉松 人民币200元。</body></html>";
            return "<html>无结果</html>";
        };
        var result = new RaceSearchService(mock).search(
            new RaceSearchService.SearchInput("横琴马拉松", "", "", 2025));
        assertEquals("2025-09-26", result.fields().get("registrationStart"), "报名须知页深挖报名期");
        assertEquals("2025-10-08", result.fields().get("registrationEnd"));
        assertTrue(result.fields().getOrDefault("entryFee", "").contains("200"), result.fields().toString());
        assertEquals("全马：6小时\n半马：3小时", result.fields().get("cutoffTime"), "规程页深挖关门");
        assertEquals("16000", result.fields().get("scale"), "规程页分项相加");
        assertEquals("A", result.fields().get("levelCaa"));
    }

    /** 搜索摘要作字段来源 + 百度百科候选解析：候选页抓不到时摘要补报名期/规模分项。 */
    @Test void searchSnippetAndBaikeParsed() {
        RaceSearchService.Transport mock = url -> {
            if (url.contains("baidu.com/s"))
                return "<div class=\"result c-container\" mu=\"https://www.hengqin.gov.cn/post_9.html\">"
                    + "<h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=a\">2025横琴马拉松报名开启</a></h3>"
                    + "<div class=\"c-abstract\">2025横琴人寿保险横琴马拉松12月28日开跑，报名9月26日至10月8日，"
                    + "全马4000、半马12000，1.6万人参赛，报名费200元。</div></div>"
                    + "<div class=\"result c-container\" mu=\"https://baike.baidu.com/item/hengqin\">"
                    + "<h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=b\">横琴马拉松_百度百科</a></h3>"
                    + "<div class=\"c-abstract\">横琴马拉松创办于2018年，2025年为第六届，赛事规模16000人。</div></div>";
            if (url.contains("hengqin.gov.cn") || url.contains("baike.baidu.com"))
                throw new java.io.IOException("blocked");
            return "<html>无结果</html>";
        };
        var result = new RaceSearchService(mock).search(
            new RaceSearchService.SearchInput("横琴马拉松", "", "", 2025));
        assertEquals("2025-09-26", result.fields().get("registrationStart"), "百度摘要补报名期");
        assertEquals("2025-10-08", result.fields().get("registrationEnd"));
        assertEquals("16000", result.fields().get("scale"), "摘要分项相加");
        assertTrue(result.fields().getOrDefault("entryFee", "").contains("200"));
        assertEquals("第六届", result.fields().get("edition"), "百度百科摘要补届次");
    }

    /** 可用引擎少时不提前停：仅百度+360成功也要继续换查询变体（报名须知）。 */
    @Test void fewEnginesKeepTryingQueryVariants() {
        java.util.List<String> baiduQueries = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        RaceSearchService.Transport mock = url -> {
            if (url.contains("baidu.com/s")) {
                baiduQueries.add(java.net.URLDecoder.decode(url, java.nio.charset.StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 9; i++)
                    sb.append("<div class=\"result c-container\" mu=\"https://www.hengqinmarathon.com/race-")
                      .append(i).append(".html\"><h3 class=\"t\"><a href=\"http://www.baidu.com/link?url=")
                      .append(i).append("\">2025横琴马拉松竞赛规程</a></h3></div>");
                return sb.toString();
            }
            if (url.contains("so.com"))
                return "<li><h3 class=\"res-title\"><a href=\"https://www.so.com/link?m=x\" "
                    + "data-mdurl=\"https://www.hengqin.gov.cn/p.html\">2025横琴马拉松</a></h3></li>";
            if (url.contains("sogou.com") || url.contains("duckduckgo") || url.contains("bing.com"))
                throw new java.net.http.HttpTimeoutException("request timed out");
            return "<html><body>2025横琴马拉松 比赛时间：2025年12月28日 全程马拉松 半程马拉松</body></html>";
        };
        new RaceSearchService(mock).search(new RaceSearchService.SearchInput("横琴马拉松", "", "", 2025));
        assertTrue(baiduQueries.stream().anyMatch(q -> q.contains("报名须知")),
            "仅2个引擎成功时应继续尝试报名须知查询变体：" + baiduQueries);
    }
}
