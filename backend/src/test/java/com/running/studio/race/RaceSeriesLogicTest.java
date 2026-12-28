package com.running.studio.race;

import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** 同系列年份届次判定：冠名变化可归组，不同赛事不串组，手填标识兜底。 */
class RaceSeriesLogicTest {
    private static RaceSeries.Facts f(long id, String name, String city, String district) {
        return new RaceSeries.Facts(id, name, null, null, city, district, LocalDate.of(2026, 12, 27));
    }

    @Test void sponsorChangeSameSeries() {
        assertTrue(RaceSeries.sameSeries(
            f(1, "2026荣耀深圳马拉松", "深圳", null),
            f(2, "2025深圳马拉松", "深圳", null)));
        assertTrue(RaceSeries.sameSeries(
            f(1, "2027建发厦门马拉松", "厦门", null),
            f(2, "2026厦门马拉松赛", "厦门", null)));
        assertTrue(RaceSeries.sameSeries(
            f(1, "2026横琴人寿保险横琴马拉松", "珠海", "横琴"),
            f(2, "2025横琴马拉松", "珠海", "横琴")));
    }

    @Test void differentRacesNotGrouped() {
        // 同城不同赛事
        assertFalse(RaceSeries.sameSeries(
            f(1, "2027南京仙林半程马拉松", "南京", null),
            f(2, "2027南京半程马拉松", "南京", null)));
        assertFalse(RaceSeries.sameSeries(
            f(1, "2026深圳马拉松", "深圳", null),
            f(2, "2026深圳南山半程马拉松", "深圳", "南山")));
        // 不同城市同核心名
        assertFalse(RaceSeries.sameSeries(
            f(1, "2026环湖马拉松", "无锡", null),
            f(2, "2025环湖马拉松", "苏州", null)));
    }

    @Test void manualSeriesKeyOverrides() {
        var a = new RaceSeries.Facts(1, "2026某冠名横琴马拉松", null, "横琴马拉松", "珠海", null, null);
        var b = new RaceSeries.Facts(2, "2025横琴马拉松", null, null, "珠海", "横琴", null);
        assertTrue(RaceSeries.sameSeries(a, b), "只给一届填系列标识也应归组");
        var c = new RaceSeries.Facts(3, "2024珠海横琴马拉松", null, "横琴马拉松", "珠海", null, null);
        assertTrue(RaceSeries.sameSeries(a, c));
    }

    @Test void shortNameAndYear() {
        var a = new RaceSeries.Facts(1, "2026第10届上海国际马拉松", "上海马拉松", null, "上海", null,
            LocalDate.of(2026, 12, 6));
        var b = new RaceSeries.Facts(2, "2025上海马拉松", null, null, "上海市", null, null);
        assertTrue(RaceSeries.sameSeries(a, b));
        assertEquals(2026, RaceSeries.yearOf(a));
        assertEquals(2025, RaceSeries.yearOf(b));
    }
}
