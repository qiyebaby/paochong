package com.running.studio.race;

import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 赛事自动识别纯逻辑：以 2026 横琴马拉松（2026-12-27，珠海，马拉松+半程）为样本。
 * 横琴起点约 22.14,113.54；广州起点约 23.13,113.26（距珠海中心 >100km）。
 */
class RaceMatchLogicTest {
    private static final LocalDate RACE_DAY = LocalDate.of(2026, 12, 27);
    private static final RaceMatchService.Candidate HENGQIN = new RaceMatchService.Candidate(
        1L, "2026横琴人寿保险横琴马拉松", "横琴马拉松", RACE_DAY, "珠海", 22.27, 113.58, "马拉松、半程马拉松");
    private static final double[] HENGQIN_START = {22.14, 113.54};
    private static final double[] GUANGZHOU_START = {23.13, 113.26};

    @Test void hengqinHalfMatches() {
        var match = RaceMatchService.decide(RACE_DAY, 21200, HENGQIN_START[0], HENGQIN_START[1], List.of(HENGQIN));
        assertTrue(match.isPresent());
        assertEquals(1L, match.get().raceId());
        assertEquals("半程", match.get().category());
    }

    @Test void sameDaySameDistanceWrongCityNoMatch() {
        assertTrue(RaceMatchService.decide(RACE_DAY, 21200, GUANGZHOU_START[0], GUANGZHOU_START[1],
            List.of(HENGQIN)).isEmpty());
    }

    @Test void sameDaySameCityWrongDistanceNoMatch() {
        // 横琴无 10K 组别，10km 不标
        assertTrue(RaceMatchService.decide(RACE_DAY, 10000, HENGQIN_START[0], HENGQIN_START[1],
            List.of(HENGQIN)).isEmpty());
    }

    @Test void hengqinFullMatches() {
        var match = RaceMatchService.decide(RACE_DAY, 42500, HENGQIN_START[0], HENGQIN_START[1], List.of(HENGQIN));
        assertTrue(match.isPresent());
        assertEquals("全程", match.get().category());
    }

    @Test void noRouteNoMatch() {
        assertTrue(RaceMatchService.decide(RACE_DAY, 21200, null, null, List.of(HENGQIN)).isEmpty());
    }

    @Test void wrongDateNoMatch() {
        assertTrue(RaceMatchService.decide(RACE_DAY.plusDays(1), 21200,
            HENGQIN_START[0], HENGQIN_START[1], List.of(HENGQIN)).isEmpty());
    }

    @Test void multipleCandidatesNoAutoTag() {
        var other = new RaceMatchService.Candidate(2L, "2026珠海半程马拉松", null, RACE_DAY,
            "珠海", 22.27, 113.58, "半程马拉松");
        assertTrue(RaceMatchService.decide(RACE_DAY, 21200, HENGQIN_START[0], HENGQIN_START[1],
            List.of(HENGQIN, other)).isEmpty());
    }

    @Test void cityCoordinateFallbackWhenRaceHasNone() {
        var noCoords = new RaceMatchService.Candidate(3L, "2026漳州半程马拉松", null, RACE_DAY,
            "漳州", null, null, "半程马拉松");
        // 漳州起点约 24.51,117.65
        var match = RaceMatchService.decide(RACE_DAY, 21100, 24.52, 117.66, List.of(noCoords));
        assertTrue(match.isPresent());
        assertEquals("半程", match.get().category());
    }

    @Test void categoryParsing() {
        assertEquals(List.of("全程", "半程"),
            RaceMatchService.categories("马拉松、半程马拉松").stream().map(RaceMatchService.Category::label).toList());
        assertEquals(List.of("全程", "半程", "10公里"),
            RaceMatchService.categories("马拉松、半程马拉松、10公里").stream().map(RaceMatchService.Category::label).toList());
        assertEquals(List.of("半程", "5公里"),
            RaceMatchService.categories("半程马拉松、5公里").stream().map(RaceMatchService.Category::label).toList());
        assertEquals(List.of("全程"),
            RaceMatchService.categories("全程马拉松").stream().map(RaceMatchService.Category::label).toList());
        // 竞速轮椅不是跑步组别；女子半程仍是半程
        assertEquals(List.of("全程"),
            RaceMatchService.categories("马拉松、竞速轮椅马拉松").stream().map(RaceMatchService.Category::label).toList());
        assertEquals(List.of("半程"),
            RaceMatchService.categories("女子半程马拉松").stream().map(RaceMatchService.Category::label).toList());
        assertTrue(RaceMatchService.categories(null).isEmpty());
        assertTrue(RaceMatchService.categories("欢乐跑").isEmpty());
    }

    @Test void distanceToleranceIsMaxOfFivePercentAndOneKm() {
        assertTrue(RaceMatchService.distanceMatches(42500, 42195));
        assertTrue(RaceMatchService.distanceMatches(42195 + 2109, 42195)); // 5% 边界内
        assertFalse(RaceMatchService.distanceMatches(42195 + 2200, 42195));
        assertTrue(RaceMatchService.distanceMatches(21200, 21097.5));
        assertTrue(RaceMatchService.distanceMatches(11000, 10000)); // 1km 容差
        assertFalse(RaceMatchService.distanceMatches(11100, 10000));
        assertTrue(RaceMatchService.distanceMatches(4200, 5000));
        assertFalse(RaceMatchService.distanceMatches(3900, 5000));
    }

    @Test void cityTableCoversSeedCities() {
        assertNotNull(CityCoordinates.of("珠海"));
        assertNotNull(CityCoordinates.of("珠海市"));
        assertNotNull(CityCoordinates.of("眉山（仁寿县）"));
        assertNotNull(CityCoordinates.of("漳州"));
        assertNull(CityCoordinates.of("不存在的城市"));
        assertTrue(CityCoordinates.size() >= 250);
        // 横琴起点距珠海中心在 50km 半径内，广州起点不在
        var zhuhai = CityCoordinates.of("珠海");
        assertTrue(RaceMatchService.haversineKm(HENGQIN_START[0], HENGQIN_START[1], zhuhai.lat(), zhuhai.lng()) <= 50);
        assertTrue(RaceMatchService.haversineKm(GUANGZHOU_START[0], GUANGZHOU_START[1], zhuhai.lat(), zhuhai.lng()) > 50);
    }
}
