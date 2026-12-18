package com.running.studio.integration;
/** 同步范围：limit=最多拉取条数（最新优先），days=最近天数，all=true=全部（近3年/全部历史）；
 *  都为空时默认最近 90 天，避免一次拉取过多数据。 */
public record SyncScope(Integer limit, Integer days, Boolean all) {
    public SyncScope(Integer limit, Integer days) { this(limit, days, null); }
    public static SyncScope normalized(SyncScope scope) {
        return scope == null ? new SyncScope(null, 90, null) : scope;
    }
    public boolean isAll() { return Boolean.TRUE.equals(all); }
    public boolean hasLimit() { return limit != null && limit > 0; }
    public int limitOr(int fallback) { return hasLimit() ? Math.min(limit, 5000) : fallback; }
    /** 生效天数：all 返回 0（由调用方决定全部口径），未指定默认 90。 */
    public int daysOrDefault() {
        if (isAll()) return 0;
        return days == null || days <= 0 ? 90 : Math.min(days, 3650);
    }
    public String label() {
        if (hasLimit()) return "最新 " + limit + " 条";
        if (isAll()) return "全部";
        return "最近 " + daysOrDefault() + " 天";
    }
}
