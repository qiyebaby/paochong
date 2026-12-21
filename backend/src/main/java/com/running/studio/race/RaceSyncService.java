package com.running.studio.race;

import com.running.studio.common.ApiException;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 赛事同步核查：只核查已配置官方链接（官网/报名/来源）的可达性，并按日期推导报名状态，
 * 与上次核查的状态对比记状态变化，结果写入 race_sync_log。
 * 赛事内容（日期、报名时间、公告等）更新走人工/AI 检索录入，同步不抓取、不改写内容。
 * 管理端可手动触发；每周一凌晨自动执行一次。
 */
@Service
public class RaceSyncService {
    private static final int CONCURRENCY = 4;

    public record SyncLog(long id, String triggeredAt, String triggerType, int checkedCount,
        int reachableCount, int statusChanges, String message) {}

    private final JdbcTemplate jdbc;
    private final RaceLinkChecker checker;
    private final AtomicBoolean running = new AtomicBoolean();

    public RaceSyncService(JdbcTemplate jdbc, RaceLinkChecker checker) {
        this.jdbc = jdbc;
        this.checker = checker;
    }

    @Scheduled(cron = "0 0 4 * * MON", zone = "Asia/Shanghai")
    public void weeklySync() {
        try {
            sync("WEEKLY");
        } catch (Exception e) {
            System.err.println("赛事每周同步核查失败：" + e.getMessage());
        }
    }

    public SyncLog sync(String triggerType) {
        if (!Set.of("MANUAL", "WEEKLY").contains(triggerType))
            throw new ApiException(400, "同步触发方式不合法");
        if (!running.compareAndSet(false, true))
            throw new ApiException(409, "赛事同步正在进行，请稍后再试");
        try {
            return doSync(triggerType);
        } finally {
            running.set(false);
        }
    }

    public List<SyncLog> recentLogs(int limit) {
        int capped = Math.max(1, Math.min(limit, 50));
        return jdbc.queryForList("SELECT * FROM race_sync_log ORDER BY id DESC LIMIT ?", capped)
            .stream().map(RaceSyncService::map).toList();
    }

    private SyncLog doSync(String triggerType) {
        try {
            var rows = jdbc.queryForList(
                "SELECT id,name,race_date,registration_start,registration_end,status_override,"
                + "official_website,registration_url,source_url,last_status FROM race_event ORDER BY id");
            // 全局去重后限流并发核查，同一链接只查一次。
            Set<String> links = new LinkedHashSet<>();
            for (var r : rows) links.addAll(linksOf(r));
            Map<String, Boolean> reachable = checkAll(links);

            LocalDate today = RaceService.today();
            int statusChanges = 0;
            List<String> changeDetails = new ArrayList<>();
            List<String> unreachableRaces = new ArrayList<>();
            for (var r : rows) {
                long id = ((Number) r.get("id")).longValue();
                String name = str(r.get("name"));
                String status = RaceService.deriveStatus(str(r.get("status_override")),
                    date(r.get("race_date")), date(r.get("registration_start")), date(r.get("registration_end")), today);
                String last = str(r.get("last_status"));
                if (last != null && !last.equals(status)) {
                    statusChanges++;
                    changeDetails.add(name + "：" + last + "→" + status);
                }
                List<String> own = linksOf(r);
                Boolean linkOk = own.isEmpty() ? null : own.stream().anyMatch(u -> Boolean.TRUE.equals(reachable.get(u)));
                if (Boolean.FALSE.equals(linkOk)) unreachableRaces.add(name);
                jdbc.update("UPDATE race_event SET last_status=?,last_link_ok=?,last_checked_at=CURRENT_TIMESTAMP WHERE id=?",
                    status, linkOk, id);
            }
            int reachableCount = (int) reachable.values().stream().filter(Boolean::booleanValue).count();
            String message = buildMessage(rows.size(), links.size(), reachableCount, unreachableRaces, changeDetails);
            return insertLog(triggerType, rows.size(), reachableCount, statusChanges, message);
        } catch (Exception e) {
            return insertLog(triggerType, 0, 0, 0, "同步失败：" + truncate(String.valueOf(e.getMessage()), 200));
        }
    }

    private Map<String, Boolean> checkAll(Set<String> links) {
        Map<String, Boolean> result = new ConcurrentHashMap<>();
        if (links.isEmpty()) return result;
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(CONCURRENCY, links.size()));
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (String url : links)
                futures.add(pool.submit(() -> result.put(url, checker.reachable(url))));
            for (Future<?> f : futures) {
                try { f.get(30, TimeUnit.SECONDS); }
                catch (Exception e) { /* 单个链接超时/失败按不可达处理，不中断整轮核查 */ }
            }
        } finally {
            pool.shutdownNow();
        }
        links.forEach(u -> result.putIfAbsent(u, false));
        return result;
    }

    private String buildMessage(int races, int linkTotal, int reachableCount,
            List<String> unreachableRaces, List<String> changeDetails) {
        StringBuilder sb = new StringBuilder()
            .append("核查 ").append(races).append(" 场；配置官方链接 ").append(linkTotal)
            .append(" 个，可达 ").append(reachableCount).append(" 个");
        if (!unreachableRaces.isEmpty())
            sb.append("；链接不可达：").append(joinCapped(unreachableRaces, 5));
        if (!changeDetails.isEmpty())
            sb.append("；状态变化：").append(joinCapped(changeDetails, 5));
        if (unreachableRaces.isEmpty() && changeDetails.isEmpty())
            sb.append("；无异常，状态无变化");
        return truncate(sb.toString(), 1000);
    }

    private static String joinCapped(List<String> items, int cap) {
        String joined = String.join("、", items.subList(0, Math.min(cap, items.size())));
        return items.size() > cap ? joined + " 等" + items.size() + "项" : joined;
    }

    private SyncLog insertLog(String triggerType, int checked, int reachable, int changes, String message) {
        jdbc.update("INSERT INTO race_sync_log(trigger_type,checked_count,reachable_count,status_changes,message) VALUES(?,?,?,?,?)",
            triggerType, checked, reachable, changes, message);
        var rows = jdbc.queryForList("SELECT * FROM race_sync_log ORDER BY id DESC LIMIT 1");
        return map(rows.get(0));
    }

    private static SyncLog map(Map<String, Object> r) {
        return new SyncLog(((Number) r.get("id")).longValue(),
            r.get("triggered_at") == null ? null : r.get("triggered_at").toString(),
            str(r.get("trigger_type")), ((Number) r.get("checked_count")).intValue(),
            ((Number) r.get("reachable_count")).intValue(), ((Number) r.get("status_changes")).intValue(),
            str(r.get("message")));
    }

    private static List<String> linksOf(Map<String, Object> r) {
        Set<String> links = new LinkedHashSet<>();
        for (String key : List.of("official_website", "registration_url", "source_url")) {
            String url = str(r.get(key));
            if (url != null && !url.isBlank()) links.add(url.trim());
        }
        return List.copyOf(links);
    }

    private static LocalDate date(Object v) { return v == null ? null : ((Date) v).toLocalDate(); }
    private static String str(Object v) { return v == null ? null : v.toString(); }
    private static String truncate(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }
}
