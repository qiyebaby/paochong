package com.running.studio.analytics;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.running.studio.activity.dto.ActivityDtos;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.common.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class RunningAnalyticsService {
    public record Metrics(int runCount,BigDecimal distanceM,Long durationS,BigDecimal averagePaceSeconds,
        BigDecimal averageHeartRate,int distanceSamples,int durationSamples,int paceSamples,int heartRateSamples) {}
    public record Point(String period,Metrics metrics) {}
    public record Source(String providerCode,Metrics metrics) {}
    public record Overview(String range,String timezone,String startDate,String endDate,String granularity,
        Metrics metrics,List<Point> trend,List<Source> sources,List<ActivityDtos.View> recentActivities) {}
    private static final Set<String> RANGES=Set.of("7D","30D","90D","MONTH","YEAR","ALL");
    private static final Set<String> PROVIDERS=Set.of("COROS","GARMIN","HUAWEI","XIAOMI","MANUAL","FIT_FILE","LOCAL_IMPORT");
    private static final List<String> SOURCE_ORDER=List.of("COROS","GARMIN","HUAWEI","XIAOMI","MANUAL","LOCAL_IMPORT");
    private final RunningActivityMapper records;private final ActivityService activities;private final Clock clock;
    public RunningAnalyticsService(RunningActivityMapper records,ActivityService activities,Clock clock){this.records=records;this.activities=activities;this.clock=clock;}

    public Overview overview(Long user,String range,String timezone,String provider){
        if(range==null||!RANGES.contains(range))throw new ApiException(400,"时间范围不合法");
        if(provider!=null&&!PROVIDERS.contains(provider))throw new ApiException(400,"数据来源不合法");
        ZoneId zone;try{if(timezone==null||timezone.length()>64)throw new IllegalArgumentException();zone=ZoneId.of(timezone);}catch(Exception exception){throw new ApiException(400,"时区不合法");}
        LocalDate today=LocalDate.now(clock.withZone(zone));LocalDate start=switch(range){case "7D"->today.minusDays(6);case "30D"->today.minusDays(29);case "90D"->today.minusDays(89);case "MONTH"->today.withDayOfMonth(1);case "YEAR"->today.withDayOfYear(1);default->null;};
        var query=new QueryWrapper<RunningActivity>().eq("user_id",user).eq("deleted",false).in("sport_type",List.of("OUTDOOR_RUN","INDOOR_RUN","TRAIL_RUN"))
            .lt("start_time",utc(today.plusDays(1).atStartOfDay(zone).toInstant()));
        if(start!=null)query.ge("start_time",utc(start.atStartOfDay(zone).toInstant()));
        if("MANUAL".equals(provider))query.in("provider_code",List.of("MANUAL","FIT_FILE"));
        else if(provider!=null)query.eq("provider_code",provider);
        // 聚合只取需要的 6 列（旧写法拉全 30 字段实体）；recent 8 条另查全字段供 view。
        var rows=records.selectList(query.select("start_time","provider_code","distance_m","duration_s","moving_duration_s","average_heart_rate").orderByAsc("start_time","id").last("LIMIT 100001"));
        if(rows.size()>100000)throw new ApiException(400,"记录范围过大，请缩小筛选范围");
        LocalDate first=start!=null?start:rows.isEmpty()?today.minusDays(6):localDate(rows.get(0),zone);
        boolean monthly=range.equals("YEAR")||java.time.temporal.ChronoUnit.DAYS.between(first,today)>90;
        if(monthly&&java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.from(first),YearMonth.from(today))>2400)throw new ApiException(400,"历史跨度过大，请缩小时间范围");
        Map<String,List<RunningActivity>> groups=new LinkedHashMap<>();
        if(monthly){for(YearMonth month=YearMonth.from(first);!month.isAfter(YearMonth.from(today));month=month.plusMonths(1))groups.put(month.toString(),new ArrayList<>());}
        else{for(LocalDate day=first;!day.isAfter(today);day=day.plusDays(1))groups.put(day.toString(),new ArrayList<>());}
        Map<String,List<RunningActivity>> bySource=new LinkedHashMap<>();
        for(var row:rows){String key=monthly?YearMonth.from(localDate(row,zone)).toString():localDate(row,zone).toString();groups.get(key).add(row);bySource.computeIfAbsent("FIT_FILE".equals(row.getProviderCode())?"MANUAL":row.getProviderCode(),ignored->new ArrayList<>()).add(row);}
        var recentQuery=new QueryWrapper<RunningActivity>().eq("user_id",user).eq("deleted",false).in("sport_type",List.of("OUTDOOR_RUN","INDOOR_RUN","TRAIL_RUN"))
            .lt("start_time",utc(today.plusDays(1).atStartOfDay(zone).toInstant()));
        if(start!=null)recentQuery.ge("start_time",utc(start.atStartOfDay(zone).toInstant()));
        if("MANUAL".equals(provider))recentQuery.in("provider_code",List.of("MANUAL","FIT_FILE"));
        else if(provider!=null)recentQuery.eq("provider_code",provider);
        List<ActivityDtos.View> recent=records.selectList(recentQuery.orderByDesc("start_time","id").last("LIMIT 8"))
            .stream().map(activities::view).toList();
        return new Overview(range,zone.getId(),first.toString(),today.toString(),monthly?"MONTH":"DAY",metrics(rows),
            groups.entrySet().stream().map(entry->new Point(entry.getKey(),metrics(entry.getValue()))).toList(),
            bySource.entrySet().stream().sorted(Comparator.comparingInt(entry->{int i=SOURCE_ORDER.indexOf(entry.getKey());return i<0?SOURCE_ORDER.size():i;})).map(entry->new Source(entry.getKey(),metrics(entry.getValue()))).toList(),recent);
    }
    private LocalDateTime utc(Instant instant){return LocalDateTime.ofInstant(instant,ZoneOffset.UTC);}
    private LocalDate localDate(RunningActivity row,ZoneId zone){return row.getStartTime().toInstant(ZoneOffset.UTC).atZone(zone).toLocalDate();}
    private Integer seconds(RunningActivity row){return row.getMovingDurationS()!=null?row.getMovingDurationS():row.getDurationS();}
    private Metrics metrics(List<RunningActivity> rows){
        BigDecimal distance=BigDecimal.ZERO,paceDistance=BigDecimal.ZERO,paceTime=BigDecimal.ZERO,heartSum=BigDecimal.ZERO,heartTime=BigDecimal.ZERO;
        long duration=0;int distances=0,durations=0,paces=0,hearts=0;
        for(var row:rows){Integer time=seconds(row);BigDecimal meters=row.getDistanceM();
            if(meters!=null&&meters.signum()>=0){distance=distance.add(meters);distances++;}
            if(time!=null&&time>=0){duration+=time;durations++;}
            if(meters!=null&&meters.signum()>0&&time!=null&&time>0){paceDistance=paceDistance.add(meters);paceTime=paceTime.add(BigDecimal.valueOf(time));paces++;}
            if(row.getAverageHeartRate()!=null&&row.getAverageHeartRate()>0&&time!=null&&time>0){heartSum=heartSum.add(BigDecimal.valueOf(row.getAverageHeartRate()).multiply(BigDecimal.valueOf(time)));heartTime=heartTime.add(BigDecimal.valueOf(time));hearts++;}
        }
        return new Metrics(rows.size(),rows.isEmpty()||distances>0?distance:null,rows.isEmpty()||durations>0?duration:null,
            paces>0?paceTime.multiply(BigDecimal.valueOf(1000)).divide(paceDistance,3,RoundingMode.HALF_UP):null,
            hearts>0?heartSum.divide(heartTime,1,RoundingMode.HALF_UP):null,distances,durations,paces,hearts);
    }
}
