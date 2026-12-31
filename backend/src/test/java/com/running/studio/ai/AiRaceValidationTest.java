package com.running.studio.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.running.studio.race.RaceService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** AI 赛事校验：规模分项规则、组别剔欢乐跑、省市垃圾丢弃、日期校验、去重同城多场保留。 */
class AiRaceValidationTest {

    @Test void scalePartsRules() {
        // 全半都知相加
        assertEquals(30000, AiRaceService.resolveScale(
            List.of("全程马拉松", "半程马拉松"), 12000, 18000, null, null, false).scale());
        // 只知其一留空并说明
        var partial = AiRaceService.resolveScale(
            List.of("全程马拉松", "半程马拉松"), 12000, null, null, null, false);
        assertNull(partial.scale());
        assertTrue(partial.note().contains("留空"));
        // 只有全程组别时全程规模即总规模
        assertEquals(12000, AiRaceService.resolveScale(
            List.of("全程马拉松"), 12000, null, null, null, false).scale());
        // 总人数含欢乐跑不分配
        var fun = AiRaceService.resolveScale(
            List.of("全程马拉松", "半程马拉松"), null, null, null, 35000, true);
        assertNull(fun.scale());
        assertTrue(fun.note().contains("欢乐跑"));
        // 总人数为正式组别总规模直接采用
        assertEquals(30000, AiRaceService.resolveScale(
            List.of("全程马拉松", "半程马拉松"), null, null, null, 30000, false).scale());
        // 全半分项齐全时即使总人数含欢乐跑也按分项相加
        assertEquals(30000, AiRaceService.resolveScale(
            List.of("全程马拉松", "半程马拉松"), 12000, 18000, null, 35000, true).scale());
    }

    @Test void eventsDropFunRun() {
        assertEquals("全程马拉松、半程马拉松",
            AiRaceService.cleanEvents("全程马拉松、半程马拉松、欢乐跑、亲子跑"));
        assertEquals("半程马拉松、10公里", AiRaceService.cleanEvents("半马/10km/健康跑"));
        assertEquals("全程马拉松", AiRaceService.cleanEvents("马拉松"));
        assertNull(AiRaceService.cleanEvents("欢乐跑、5公里"));
    }

    @Test void provinceCityGarbageDropped() {
        assertEquals("广东", AiRaceService.cleanProvince("广东省"));
        assertEquals("北京", AiRaceService.cleanProvince("北京市"));
        assertEquals("内蒙古", AiRaceService.cleanProvince("内蒙古自治区"));
        assertNull(AiRaceService.cleanProvince("馈丨海南"));
        assertNull(AiRaceService.cleanProvince("严查"));
        assertEquals("广州", AiRaceService.cleanCity("广州市"));
        assertEquals("横琴", AiRaceService.cleanCity("横琴"));
        assertNull(AiRaceService.cleanCity("馈丨海南/严查海口"));
        assertNull(AiRaceService.cleanCity("2027广州"));
        assertNull(AiRaceService.cleanCity("这是一个特别长的垃圾城市名字段"));
    }

    @Test void dateValidation() {
        var ok = AiRaceService.validate(Map.of(
            "name", "2027广州马拉松", "raceDate", "2027年12月12日",
            "registrationStart", "2027/08/01", "registrationEnd", "2027-09-01"),
            null, null, null, null, false);
        assertEquals("2027-12-12", ok.fields().get("raceDate"));
        assertEquals("2027-08-01", ok.fields().get("registrationStart"));

        var bad = AiRaceService.validate(Map.of(
            "name", "2027广州马拉松", "raceDate", "2027-02-30",
            "registrationStart", "2027-08-01", "registrationEnd", "2027-07-01"),
            null, null, null, null, false);
        assertFalse(bad.fields().containsKey("raceDate"), "不存在的日期应丢弃");
        assertFalse(bad.fields().containsKey("registrationEnd"), "报名开始晚于截止应丢弃截止");

        var late = AiRaceService.validate(Map.of(
            "name", "2027广州马拉松", "raceDate", "2027-12-12",
            "registrationStart", "2027-11-01", "registrationEnd", "2027-12-20"),
            null, null, null, null, false);
        assertFalse(late.fields().containsKey("registrationEnd"), "报名截止须早于比赛日期");
        assertEquals("2027-11-01", late.fields().get("registrationStart"));
    }

    @Test void validateDropsGarbageAndKeepsNotes() {
        var validated = AiRaceService.validate(Map.of(
            "name", "2027横琴马拉松", "province", "馈丨广东", "city", "珠海",
            "events", "全程马拉松、半程马拉松、欢乐跑", "officialWebsite", "不是链接"),
            8000, null, null, null, false);
        assertFalse(validated.fields().containsKey("province"));
        assertEquals("珠海", validated.fields().get("city"));
        assertEquals("全程马拉松、半程马拉松", validated.fields().get("events"));
        assertFalse(validated.fields().containsKey("scale"), "只知全程分项规模应留空");
        assertFalse(validated.fields().containsKey("officialWebsite"));
        assertFalse(validated.notes().isEmpty());
    }

    private RaceService.Race race(long id, String name, String city, LocalDate date) {
        return new RaceService.Race(id, name, null, null, date, null, "广东", city, null, "中国大陆",
            null, null, null, null, null, null, "待官方确认", null, null, null, null, null, null,
            null, null, null, null, null, null, null, false, null, null, null, null, null, false, null, null, null, null, null, null);
    }

    @Test void dedupeKeepsSameCityMultipleRaces() {
        List<RaceService.Race> existing = List.of(
            race(1, "2027深圳马拉松", "深圳", LocalDate.of(2027, 3, 7)),
            race(2, "2027深圳南山半程马拉松", "深圳", LocalDate.of(2027, 12, 19)));
        // 同名核心+同日期 -> 已有/重复
        assertEquals(1L, AiRaceService.findExistingId(existing, "深圳马拉松", "2027-03-07", "深圳"));
        assertEquals(1L, AiRaceService.findDuplicateId(existing, "2027深圳马拉松", "2027-03-07"));
        // 同城同年另一场（不同日期不同名）保留，不判重复
        assertNull(AiRaceService.findDuplicateId(existing, "2027深圳宝安马拉松", "2027-11-28"));
        assertNull(AiRaceService.findExistingId(existing, "2027深圳宝安马拉松", "2027-11-28", "深圳"));
        // 同城同日标记已有（检索候选去重）
        assertEquals(2L, AiRaceService.findExistingId(existing, "深圳某半程马拉松", "2027-12-19", "深圳"));
        // 入库去重更严格：同城同日但不同名不算重复
        assertNull(AiRaceService.findDuplicateId(existing, "深圳某半程马拉松", "2027-12-19"));
    }

    @Test void intentClassificationChatFirst() {
        assertEquals("chat", AiRaceService.classifyIntent("hi"));
        assertEquals("chat", AiRaceService.classifyIntent("你好"));
        assertEquals("chat", AiRaceService.classifyIntent("谢谢"));
        assertEquals("chat", AiRaceService.classifyIntent("你觉得这个界面怎么样"));
        assertEquals("search", AiRaceService.classifyIntent("帮我检索2027年广东马拉松"));
        assertEquals("search", AiRaceService.classifyIntent("2027年3月广东有哪些马拉松"));
        assertEquals("complete", AiRaceService.classifyIntent("把横琴马拉松缺失的报名时间补上"));
        assertEquals("query", AiRaceService.classifyIntent("今年有多少场全马"));
        assertTrue(AiRaceService.isGreeting("hi！"));
        assertFalse(AiRaceService.isGreeting("hi，查一下上海马拉松"));
    }

    @Test void routeFieldsWuxiSample() {
        // 无锡官网比赛路线页样本：逐路文字+路线页保留，轨迹文件只认 GPX/KML/FIT/TCX 直链
        var v = AiRaceService.validate(Map.of(
            "name", "2027海澜之家无锡马拉松", "events", "全程马拉松、半程马拉松",
            "routePageUrl", "https://wuximarathon.com/page/4NeEAkw0R9yGjv9x3WJM.html",
            "routeDescription", "全程马拉松：太湖大道隐秀路路口（起点）—太湖大道—鸿桥路—无锡太湖国际博览中心（终点）\n半程马拉松：太湖大道隐秀路路口（起点）—太湖大道—江南大学体育中心（终点）",
            "routeMapUrl", "https://stor.ihuipao.com/image/route.jpg",
            "fullRouteTrackUrl", "https://example.com/wuxi-full.gpx?dl=1",
            "halfRouteTrackUrl", "https://example.com/wuxi-half.html"), null, null, null, null, false);
        assertEquals("https://wuximarathon.com/page/4NeEAkw0R9yGjv9x3WJM.html", v.fields().get("routePageUrl"));
        assertTrue(v.fields().get("routeDescription").contains("太湖大道"));
        assertEquals("https://example.com/wuxi-full.gpx?dl=1", v.fields().get("fullRouteTrackUrl"));
        assertFalse(v.fields().containsKey("halfRouteTrackUrl")); // 网页链接不当轨迹文件
        assertTrue(AiRaceService.FIELD_MAPPING.contains("比赛路线必查"));
        assertTrue(AiRaceService.FIELD_MAPPING.contains("严禁按路名推测"));
    }
}
