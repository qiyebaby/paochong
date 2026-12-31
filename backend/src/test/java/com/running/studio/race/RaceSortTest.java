package com.running.studio.race;

import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 近期赛事排序：未举办优先、日期近在前、同日有轨迹优先；已完赛在后、最近完赛在前。 */
class RaceSortTest {
    private static RaceService.Race race(long id, LocalDate date, boolean hasRoute) {
        return new RaceService.Race(id, "赛事" + id, null, null, date, null, null, null, null, null,
            null, null, null, null, null, null, null, null, null, null, null, null, null, null,
            null, null, null, null, null, null, false, null, null, null, null, null, hasRoute, null, null, null, null, null, null);
    }

    @Test void upcomingFirstNearestFirstRouteTieBreak() {
        LocalDate today = LocalDate.of(2026, 12, 30);
        List<RaceService.Race> races = new ArrayList<>(List.of(
            race(1, LocalDate.of(2026, 12, 27), true),   // 已完赛有轨迹
            race(2, LocalDate.of(2025, 12, 28), true),   // 已完赛更早
            race(3, LocalDate.of(2027, 3, 21), false),   // 未来较远
            race(4, LocalDate.of(2027, 1, 10), false),   // 未来同日无轨迹
            race(5, LocalDate.of(2027, 1, 10), true),    // 未来同日有轨迹
            race(6, today, false),                        // 今天
            race(7, null, true),                          // 无日期
            race(8, LocalDate.of(2026, 12, 27), false)   // 已完赛同日无轨迹
        ));
        races.sort(RaceService.raceOrder(today));
        assertEquals(List.of(6L, 5L, 4L, 3L, 1L, 8L, 2L, 7L),
            races.stream().map(RaceService.Race::id).toList());
    }
}
