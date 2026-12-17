package com.running.studio.dashboard.service;

import com.running.studio.analytics.RunningAnalyticsService;
import org.springframework.stereotype.Service;

@Service
public class DashboardService {
    public record Overview(RunningAnalyticsService.Overview current,
        RunningAnalyticsService.Metrics lifetime, RunningAnalyticsService.Metrics month,
        RunningAnalyticsService.Metrics recentWeek) {}
    private final RunningAnalyticsService analytics;
    public DashboardService(RunningAnalyticsService analytics) { this.analytics = analytics; }
    public Overview overview(Long user, String range) {
        var current = analytics.overview(user, range, "Asia/Shanghai", null);
        var lifetime = range.equals("ALL") ? current : analytics.overview(user, "ALL", "Asia/Shanghai", null);
        var month = range.equals("MONTH") ? current : analytics.overview(user, "MONTH", "Asia/Shanghai", null);
        var week = range.equals("7D") ? current : analytics.overview(user, "7D", "Asia/Shanghai", null);
        return new Overview(current, lifetime.metrics(), month.metrics(), week.metrics());
    }
}
