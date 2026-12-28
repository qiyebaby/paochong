package com.running.studio.activity.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.running.studio.activity.dto.ActivityDtos.*;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.activity.TrainingLabelDeriver;
import com.running.studio.common.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ActivityService {
    public record Filter(int page,int pageSize,Instant start,Instant end,BigDecimal minDistanceM,BigDecimal maxDistanceM,String sportType,String provider,String keyword,String sort,String direction) {}
    private static final String PACE_SQL="CASE WHEN sport_type IN ('OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN') AND distance_m>0 AND duration_s>0 THEN 1000.0*duration_s/distance_m ELSE NULL END";
    private static final Map<String,String> SORTS=Map.of("DATE","start_time","DISTANCE","distance_m","PACE",PACE_SQL,"HEART_RATE","average_heart_rate");
    private static final Map<String,String> SOURCES=Map.of("COROS","COROS 高驰","GARMIN","Garmin 佳明","HUAWEI","华为运动健康","XIAOMI","小米运动健康","MANUAL","手动录入","FIT_FILE","手动录入","LOCAL_IMPORT","本地导入");
    private final RunningActivityMapper mapper;
    private final org.springframework.context.ApplicationEventPublisher events;
    private final ActivityRecordFiles files;
    private final ActivityHardDelete hardDelete;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.running.studio.race.RaceMatchService raceMatch;
    // 华为推导基准缓存（用户 -> [基准, 过期毫秒]），列表逐行推导不重复查库
    private final java.util.concurrent.ConcurrentHashMap<Long,long[]> huaweiBaseCache=new java.util.concurrent.ConcurrentHashMap<>();
    public record Deleted(Long user,Long id,Long device,String externalId) {}
    @org.springframework.beans.factory.annotation.Autowired
    public ActivityService(RunningActivityMapper mapper,org.springframework.context.ApplicationEventPublisher events,ActivityRecordFiles files,ActivityHardDelete hardDelete,org.springframework.jdbc.core.JdbcTemplate jdbc) { this.mapper=mapper;this.events=events;this.files=files;this.hardDelete=hardDelete;this.jdbc=jdbc; }
    public ActivityService(RunningActivityMapper mapper) { this(mapper,null,null,null,null); }
    private static LocalDateTime now() { return LocalDateTime.now(Clock.systemUTC()).truncatedTo(ChronoUnit.MILLIS); }
    private static Instant instant(LocalDateTime value) { return value==null?null:value.toInstant(ZoneOffset.UTC); }
    private void validate(Filter input) {
        if(input.start()!=null&&input.end()!=null&&!input.start().isBefore(input.end())) throw new ApiException(400,"开始时间须早于结束时间");
        if(input.minDistanceM()!=null&&input.minDistanceM().signum()<0||input.maxDistanceM()!=null&&input.maxDistanceM().signum()<0) throw new ApiException(400,"距离筛选不能为负数");
        if(input.minDistanceM()!=null&&input.maxDistanceM()!=null&&input.minDistanceM().compareTo(input.maxDistanceM())>0) throw new ApiException(400,"最小距离不能大于最大距离");
        if(input.provider()!=null&&!input.provider().matches("[A-Z][A-Z0-9_]{0,31}")) throw new ApiException(400,"来源筛选不合法");
        if(input.sportType()!=null&&!java.util.List.of("OUTDOOR_RUN","INDOOR_RUN","TRAIL_RUN","CYCLING","SWIMMING","WALKING","STRENGTH","OTHER").contains(input.sportType())) throw new ApiException(400,"运动类型不合法");
        if(!SORTS.containsKey(input.sort())||!java.util.List.of("ASC","DESC").contains(input.direction())) throw new ApiException(400,"排序参数不合法");
    }
    private QueryWrapper<RunningActivity> filter(Long user,Filter input) {
        var query=new QueryWrapper<RunningActivity>().eq("user_id",user).eq("deleted",false);
        if(input.start()!=null) query.ge("start_time",LocalDateTime.ofInstant(input.start(),ZoneOffset.UTC));
        if(input.end()!=null) query.lt("start_time",LocalDateTime.ofInstant(input.end(),ZoneOffset.UTC));
        if(input.minDistanceM()!=null) query.ge("distance_m",input.minDistanceM());
        if(input.maxDistanceM()!=null) query.le("distance_m",input.maxDistanceM());
        if(input.sportType()!=null) query.eq("sport_type",input.sportType());
        if("MANUAL".equals(input.provider())) query.in("provider_code",java.util.List.of("MANUAL","FIT_FILE"));
        else if(input.provider()!=null) query.eq("provider_code",input.provider());
        if(input.keyword()!=null&&!input.keyword().isBlank()) query.like("activity_name",input.keyword().trim());
        return query;
    }
    private Object value(Map<String,Object> row,String key) { for(var entry:row.entrySet())if(entry.getKey().equalsIgnoreCase(key))return entry.getValue();return null; }
    public Page list(Long user,Filter input) {
        validate(input);
        var aggregate=mapper.summary(filter(user,input));
        long count=((Number)value(aggregate,"run_count")).longValue();
        var distance=value(aggregate,"distance_total");var duration=value(aggregate,"duration_total");
        Long totalDuration=count==0?Long.valueOf(0):duration==null?null:Long.valueOf(((Number)duration).longValue());
        var summary=new Summary(count,count==0?BigDecimal.ZERO:distance==null?null:new BigDecimal(distance.toString()),totalDuration,((Number)value(aggregate,"distance_samples")).longValue(),((Number)value(aggregate,"duration_samples")).longValue());
        String expression=SORTS.get(input.sort());
        // start_time 非空列不包 CASE，保留索引有序扫描；可空指标仍 NULL 排最后。
        String order="DATE".equals(input.sort())
            ? "ORDER BY start_time "+input.direction()+",id DESC"
            : "ORDER BY CASE WHEN ("+expression+") IS NULL THEN 1 ELSE 0 END,("+expression+") "+input.direction()+",id DESC";
        var records=mapper.selectList(filter(user,input).last(order+" LIMIT "+input.pageSize()+" OFFSET "+((long)(input.page()-1)*input.pageSize())));
        return new Page(records.stream().map(this::view).toList(),count,input.page(),input.pageSize(),summary);
    }
    public RunningActivity owned(Long user,Long id) {
        var row=mapper.selectOne(new QueryWrapper<RunningActivity>().eq("user_id",user).eq("id",id).eq("deleted",false));
        if(row==null) throw new ApiException(404,"运动记录不存在");return row;
    }
    public View get(Long user,Long id) { return view(owned(user,id)); }
    public View view(RunningActivity row) {
        Integer effective=row.getDurationS(); // 平均配速统一按总用时口径，与详情一致；移动平均配速单独展示
        BigDecimal pace=java.util.List.of("OUTDOOR_RUN","INDOOR_RUN","TRAIL_RUN").contains(row.getSportType())&&row.getDistanceM()!=null&&row.getDistanceM().signum()>0&&effective!=null&&effective>0?BigDecimal.valueOf(effective).multiply(BigDecimal.valueOf(1000)).divide(row.getDistanceM(),3,RoundingMode.HALF_UP):null;
        // 华为/佳明存量记录无显式训练标签（佳明部分记录无 trainingEffectLabel），
        // 读时按同一口径推导补齐，刷新列表即显示，不必重新同步；已有显式标签不覆盖
        String trainingCode=row.getTrainingCode(),trainingKind=row.getTrainingKind(),
            trainingLabel=row.getTrainingLabel(),trainingLabelEn=row.getTrainingLabelEn();
        if(java.util.List.of("HUAWEI","GARMIN").contains(row.getProviderCode())&&jdbc!=null&&row.getAverageHeartRate()!=null
                &&java.util.List.of("OUTDOOR_RUN","INDOOR_RUN","TRAIL_RUN").contains(row.getSportType())
                &&(trainingCode==null||trainingCode.startsWith("DERIVED_"))){
            long nowMs=System.currentTimeMillis();
            long[] cached=huaweiBaseCache.get(row.getUserId());
            int base;
            if(cached!=null&&cached[1]>nowMs) base=(int)cached[0];
            else { base=com.running.studio.integration.huawei.HuaweiTrainingDeriver.baseMaxHeartRate(jdbc,row.getUserId());
                huaweiBaseCache.put(row.getUserId(),new long[]{base,nowMs+60_000}); }
            var derived=com.running.studio.integration.huawei.HuaweiTrainingDeriver.derive(
                row.getAverageHeartRate(),row.getMaxHeartRate(),row.getDurationS(),
                row.getDistanceM()==null?null:row.getDistanceM().doubleValue(),base);
            if(derived!=null){trainingCode=derived.code();trainingKind="focus";
                trainingLabel=derived.label();trainingLabelEn=derived.english();}
        }
        String raceName=null,raceShortName=null;
        if(row.getRaceEventId()!=null&&jdbc!=null){
            var names=jdbc.queryForList("SELECT name,short_name FROM race_event WHERE id=?",row.getRaceEventId());
            if(!names.isEmpty()){Object n=names.get(0).get("name"),sn=names.get(0).get("short_name");
                raceName=n==null?null:n.toString();raceShortName=sn==null?null:sn.toString();}
        }
        return new View(row.getId().toString(),row.getActivityName(),row.getSportType(),row.getProviderCode(),SOURCES.getOrDefault(row.getProviderCode(),row.getProviderCode()),instant(row.getStartTime()),row.getDistanceM(),row.getDurationS(),row.getMovingDurationS(),pace,pace==null?"UNKNOWN":"RECORDED_TIME",row.getAverageHeartRate(),row.getMaxHeartRate(),row.getAverageCadence(),row.getTotalAscent(),row.getCalories(),row.getVo2max(),row.getTrainingLoadValue(),row.getNotes(),row.getVersion(),"MANUAL".equals(row.getProviderCode()),"AVAILABLE".equals(row.getRouteStatus()),files!=null&&files.hasSamples(row.getUserId(),row.getId()),instant(row.getCreatedAt()),instant(row.getUpdatedAt()),trainingCode,trainingKind,trainingLabel,trainingLabelEn,row.getRouteStatus()==null?"NOT_FETCHED":row.getRouteStatus(),row.getRaceEventId(),raceName,raceShortName,row.getRaceCategory(),row.getRaceMatchType());
    }
    private void fill(RunningActivity row,Write input) {
        if(input.movingDurationS()!=null&&input.movingDurationS()>input.durationS()) throw new ApiException(400,"移动时长不能大于计时时长");
        if(input.averageHeartRate()!=null&&input.maxHeartRate()!=null&&input.maxHeartRate()<input.averageHeartRate()) throw new ApiException(400,"最大心率不能低于平均心率");
        String name=input.activityName().trim();if(name.isBlank()||name.chars().anyMatch(Character::isISOControl)) throw new ApiException(400,"运动名称不合法");
        row.setActivityName(name);row.setSportType(input.sportType());row.setStartTime(LocalDateTime.ofInstant(input.startTime(),ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS));row.setDistanceM(input.distanceM().setScale(3,RoundingMode.HALF_UP));row.setDurationS(input.durationS());row.setMovingDurationS(input.movingDurationS());row.setAverageHeartRate(input.averageHeartRate());row.setMaxHeartRate(input.maxHeartRate());row.setAverageCadence(input.averageCadence());row.setTotalAscent(input.totalAscent());row.setCalories(input.calories());row.setNotes(input.notes()==null||input.notes().isBlank()?null:input.notes().trim());row.setUpdatedAt(now());
    }
    @Transactional public View create(Long user,Write input) {
        if(input.version()!=null) throw new ApiException(400,"新增记录不接受版本或来源字段");
        var row=new RunningActivity();row.setUserId(user);row.setProviderCode("MANUAL");row.setExternalActivityId(UUID.randomUUID().toString());row.setVersion(0);row.setDeleted(false);row.setCreatedAt(now());fill(row,input);mapper.insert(row);if(raceMatch!=null)raceMatch.tryMatch(user,row.getId());return get(user,row.getId());
    }
    @Transactional public View update(Long user,Long id,Write input) {
        var row=owned(user,id);if(!"MANUAL".equals(row.getProviderCode())) throw new ApiException(409,"设备或导入来源的记录暂不支持手工改写");
        if(input.version()==null) throw new ApiException(400,"更新记录必须提供版本");
        fill(row,input);row.setVersion(input.version()+1);
        int changed=mapper.update(null,new UpdateWrapper<RunningActivity>().eq("id",id).eq("user_id",user).eq("deleted",false).eq("version",input.version())
            .set("activity_name",row.getActivityName()).set("sport_type",row.getSportType()).set("start_time",row.getStartTime())
            .set("distance_m",row.getDistanceM()).set("duration_s",row.getDurationS()).set("moving_duration_s",row.getMovingDurationS())
            .set("average_heart_rate",row.getAverageHeartRate()).set("max_heart_rate",row.getMaxHeartRate()).set("average_cadence",row.getAverageCadence())
            .set("total_ascent",row.getTotalAscent()).set("calories",row.getCalories()).set("notes",row.getNotes()).set("version",row.getVersion()).set("updated_at",row.getUpdatedAt()));
        if(changed!=1) throw new ApiException(409,"记录已被修改，请刷新后重试");if(raceMatch!=null)raceMatch.tryMatch(user,id);return get(user,id);
    }
    @Transactional public void delete(Long user,Long id,int version) {
        var row=owned(user,id);
        if(row.getVersion()==null||row.getVersion()!=version) throw new ApiException(409,"记录已被修改，请刷新后重试");
        // 彻底删除：活动及轨迹/详情关联一并硬删除，文件与快照由事件监听清理；重新同步/导入按新记录处理
        if(hardDelete.delete(user,id)!=1) throw new ApiException(409,"记录已被修改，请刷新后重试");
        if(events!=null) events.publishEvent(new Deleted(user,id,row.getDeviceConfigId(),row.getExternalActivityId()));
    }
}
