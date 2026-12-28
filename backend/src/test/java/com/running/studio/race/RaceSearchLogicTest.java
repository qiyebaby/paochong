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
        var f = RaceSearchService.parseFields(text, 2025);
        assertEquals("2025-12-28", f.get("raceDate"));
        assertEquals("07:30", f.get("startTime"));
        assertTrue(f.get("events").contains("全程马拉松") && f.get("events").contains("半程马拉松"));
        assertEquals("20000", f.get("scale"));
        assertEquals("2025-09-26", f.get("registrationStart"));
        assertEquals("2025-10-08", f.get("registrationEnd"));
        assertTrue(f.get("entryFee").contains("200"));
        assertEquals("横琴金融岛中央公园", f.get("startPoint"));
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
}
