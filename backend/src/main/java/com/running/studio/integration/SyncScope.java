package com.running.studio.integration;
/** 同步范围：limit=最多拉取条数（最新优先），days=最近天数；都为空=全部（近3年）。 */
public record SyncScope(Integer limit, Integer days) {
    public int limitOr(int fallback){return limit==null||limit<=0?fallback:Math.min(limit,5000);}
    public boolean hasLimit(){return limit!=null&&limit>0;}
    public int daysOr(int fallback){return days==null||days<=0?fallback:Math.min(days,3650);}
}
