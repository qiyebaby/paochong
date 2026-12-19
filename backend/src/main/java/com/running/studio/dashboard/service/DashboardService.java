package com.running.studio.dashboard.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.running.studio.activity.dto.ActivityDtos;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.analytics.RunningAnalyticsService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class DashboardService {
    public record DuplicateGroup(String startTime, List<ActivityDtos.View> records) {}
    public record Overview(RunningAnalyticsService.Overview current,
        RunningAnalyticsService.Metrics lifetime, RunningAnalyticsService.Metrics month,
        RunningAnalyticsService.Metrics recentWeek, RunningAnalyticsService.Metrics week,
        RunningAnalyticsService.Metrics lastMonth, int streakDays,
        List<RunningAnalyticsService.Point> weeklyTrend, List<DuplicateGroup> duplicates) {}
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final RunningAnalyticsService analytics;
    private final RunningActivityMapper records;
    private final ActivityService activities;
    private final Clock clock;
    public DashboardService(RunningAnalyticsService analytics, RunningActivityMapper records,
            ActivityService activities, Clock clock) {
        this.analytics = analytics; this.records = records; this.activities = activities; this.clock = clock;
    }
    public Overview overview(Long user, String range) {
        var current = analytics.overview(user, range, "Asia/Shanghai", null);
        var lifetime = range.equals("ALL") ? current : analytics.overview(user, "ALL", "Asia/Shanghai", null);
        var month = range.equals("MONTH") ? current : analytics.overview(user, "MONTH", "Asia/Shanghai", null);
        var weekRolling = range.equals("7D") ? current : analytics.overview(user, "7D", "Asia/Shanghai", null);

        LocalDate today = LocalDate.now(clock.withZone(ZONE));
        var rows = records.selectList(new QueryWrapper<RunningActivity>()
            .eq("user_id", user).eq("deleted", false)
            .in("sport_type", List.of("OUTDOOR_RUN", "INDOOR_RUN", "TRAIL_RUN"))
            .lt("start_time", utc(today.plusDays(1).atStartOfDay(ZONE).toInstant()))
            .orderByAsc("start_time", "id").last("LIMIT 100001"));

        LocalDate monday = today.with(DayOfWeek.MONDAY);
        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDate lastMonthStart = monthStart.minusMonths(1);
        var weekRows = filter(rows, monday, today);
        var lastMonthRows = filter(rows, lastMonthStart, monthStart.minusDays(1));

        // 近 12 周趋势（周一为一周起点）
        List<RunningAnalyticsService.Point> weekly = new ArrayList<>();
        for (int i = 11; i >= 0; i--) {
            LocalDate start = monday.minusWeeks(i);
            weekly.add(new RunningAnalyticsService.Point(start.toString(),
                metrics(filter(rows, start, start.plusDays(6)))));
        }
        return new Overview(current, lifetime.metrics(), month.metrics(), weekRolling.metrics(),
            metrics(weekRows), metrics(lastMonthRows), streak(rows, today),
            List.copyOf(weekly), duplicates(rows));
    }
    private List<RunningActivity> filter(List<RunningActivity> rows, LocalDate from, LocalDate to) {
        return rows.stream().filter(r -> {
            LocalDate d = localDate(r); return !d.isBefore(from) && !d.isAfter(to);
        }).toList();
    }
    private int streak(List<RunningActivity> rows, LocalDate today) {
        Set<LocalDate> days = new HashSet<>();
        rows.forEach(r -> days.add(localDate(r)));
        LocalDate cursor = days.contains(today) ? today : today.minusDays(1);
        int count = 0;
        while (days.contains(cursor)) { count++; cursor = cursor.minusDays(1); }
        return count;
    }
    /** 疑似重复：不同来源、开始时间接近且时长区间大幅重叠。不自动删除，只提示确认。 */
    private List<DuplicateGroup> duplicates(List<RunningActivity> rows) {
        List<DuplicateGroup> groups = new ArrayList<>();
        Set<Long> grouped = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            var a = rows.get(i);
            if (grouped.contains(a.getId())) continue;
            List<RunningActivity> group = new ArrayList<>(List.of(a));
            for (int j = i + 1; j < rows.size(); j++) {
                var b = rows.get(j);
                long gapMin = Math.abs(Duration.between(a.getStartTime(), b.getStartTime()).toMinutes());
                if (gapMin > 30) break;
                if (grouped.contains(b.getId()) || sameSource(a, b)) continue;
                if (overlapRatio(a, b) >= 0.5) group.add(b);
            }
            if (group.size() > 1) {
                group.forEach(r -> grouped.add(r.getId()));
                groups.add(new DuplicateGroup(
                    a.getStartTime().toInstant(ZoneOffset.UTC).toString(),
                    group.stream().map(activities::view).toList()));
            }
        }
        Collections.reverse(groups);
        return groups.size() > 5 ? List.copyOf(groups.subList(0, 5)) : List.copyOf(groups);
    }
    private boolean sameSource(RunningActivity a, RunningActivity b) {
        return normalize(a.getProviderCode()).equals(normalize(b.getProviderCode()));
    }
    private String normalize(String provider) {
        return "FIT_FILE".equals(provider) ? "MANUAL" : provider == null ? "" : provider;
    }
    private double overlapRatio(RunningActivity a, RunningActivity b) {
        long aDur = seconds(a), bDur = seconds(b);
        if (aDur <= 0 || bDur <= 0) return 0;
        LocalDateTime start = a.getStartTime().isAfter(b.getStartTime()) ? a.getStartTime() : b.getStartTime();
        LocalDateTime aEnd = a.getStartTime().plusSeconds(aDur), bEnd = b.getStartTime().plusSeconds(bDur);
        LocalDateTime end = aEnd.isBefore(bEnd) ? aEnd : bEnd;
        long overlap = Duration.between(start, end).getSeconds();
        return overlap <= 0 ? 0 : (double) overlap / Math.min(aDur, bDur);
    }
    private long seconds(RunningActivity r) {
        Integer s = r.getMovingDurationS() != null ? r.getMovingDurationS() : r.getDurationS();
        return s == null ? 0 : s;
    }
    private LocalDateTime utc(Instant instant) { return LocalDateTime.ofInstant(instant, ZoneOffset.UTC); }
    private LocalDate localDate(RunningActivity r) {
        return r.getStartTime().toInstant(ZoneOffset.UTC).atZone(ZONE).toLocalDate();
    }
    private RunningAnalyticsService.Metrics metrics(List<RunningActivity> rows) {
        BigDecimal distance = BigDecimal.ZERO, paceDistance = BigDecimal.ZERO, paceTime = BigDecimal.ZERO,
            heartSum = BigDecimal.ZERO, heartTime = BigDecimal.ZERO;
        long duration = 0; int distances = 0, durations = 0, paces = 0, hearts = 0;
        for (var row : rows) {
            long time = seconds(row); BigDecimal meters = row.getDistanceM();
            if (meters != null && meters.signum() >= 0) { distance = distance.add(meters); distances++; }
            if (time > 0) { duration += time; durations++; }
            if (meters != null && meters.signum() > 0 && time > 0) {
                paceDistance = paceDistance.add(meters); paceTime = paceTime.add(BigDecimal.valueOf(time)); paces++;
            }
            if (row.getAverageHeartRate() != null && row.getAverageHeartRate() > 0 && time > 0) {
                heartSum = heartSum.add(BigDecimal.valueOf(row.getAverageHeartRate()).multiply(BigDecimal.valueOf(time)));
                heartTime = heartTime.add(BigDecimal.valueOf(time)); hearts++;
            }
        }
        return new RunningAnalyticsService.Metrics(rows.size(),
            rows.isEmpty() || distances > 0 ? distance : null,
            rows.isEmpty() || durations > 0 ? duration : null,
            paces > 0 ? paceTime.multiply(BigDecimal.valueOf(1000)).divide(paceDistance, 3, RoundingMode.HALF_UP) : null,
            hearts > 0 ? heartSum.divide(heartTime, 1, RoundingMode.HALF_UP) : null,
            distances, durations, paces, hearts);
    }
}
