package com.running.studio.integration.coros;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.common.ApiException;
import com.running.studio.device.service.DeviceService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Internal persistence boundary. Only a verified MCP adapter may construct these normalized drafts.
 * No public endpoint accepts drafts, and raw MCP responses are not guessed into this contract. */
@Service
public class CorosActivityWriter {
    public record Draft(String externalActivityId,String sportType,String activityName,Instant startTime,
        BigDecimal distanceM,Integer durationS,Integer averageHeartRate,Integer maxHeartRate,
        Integer averageCadence,BigDecimal totalAscent,BigDecimal calories,Integer nativeSportType) {
        public Draft(String id,String type,String name,Instant start,BigDecimal distance,Integer duration,Integer heart,Integer maxHeart,Integer cadence,BigDecimal ascent,BigDecimal calories){this(id,type,name,start,distance,duration,heart,maxHeart,cadence,ascent,calories,null);}
    }
    public record Result(int received,int created,int existing,List<String> createdIds) {}
    private final DeviceService devices;
    private final RunningActivityMapper activities;
    public CorosActivityWriter(DeviceService devices,RunningActivityMapper activities){this.devices=devices;this.activities=activities;}

    @Transactional
    public Result write(Long user,Long device,List<Draft> drafts){
        var configuration=devices.owned(user,device,false);
        if(!"COROS".equals(configuration.getProviderCode()))throw new ApiException(400,"仅允许高驰来源记录入库");
        if(drafts==null||drafts.isEmpty()||drafts.size()>1000)throw new ApiException(400,"规范记录批次数量须1–1000");
        // Validate the entire batch before writing, with the transaction also guarding DB failures.
        drafts.forEach(this::validate);
        List<String> created=new ArrayList<>();int existing=0;
        for(var draft:drafts){
            var query=new QueryWrapper<RunningActivity>().eq("user_id",user).eq("provider_code","COROS")
                .eq("external_activity_id",draft.externalActivityId());
            var prior=activities.selectOne(query);
            if(prior!=null&&Boolean.TRUE.equals(prior.getDeleted())){
                // 用户删除后重新同步：恢复该记录并按最新数据回填，计入新增以便一条龙补详情
                activities.update(null,new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<RunningActivity>().eq("id",prior.getId()).eq("user_id",user)
                    .set("deleted",false).set("deleted_at",null).set("device_config_id",device).set("external_sport_type",draft.nativeSportType())
                    .set("sport_type",draft.sportType()).set("activity_name",draft.activityName())
                    .set("distance_m",draft.distanceM()).set("duration_s",draft.durationS())
                    .set("average_heart_rate",draft.averageHeartRate()).set("calories",draft.calories())
                    .setSql("version=version+1").set("updated_at",DeviceService.now()));
                created.add(prior.getId().toString());continue;
            }
            if(prior!=null){
                if(!Boolean.TRUE.equals(prior.getDeleted())&&(prior.getDeviceConfigId()==null||prior.getExternalSportType()==null)&&draft.nativeSportType()!=null){
                    activities.update(null,new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<RunningActivity>().eq("id",prior.getId()).eq("user_id",user).eq("deleted",false).and(q->q.isNull("device_config_id").or().isNull("external_sport_type")).and(q->q.isNull("device_config_id").or().eq("device_config_id",device)).and(q->q.isNull("external_sport_type").or().eq("external_sport_type",draft.nativeSportType())).set("device_config_id",device).set("external_sport_type",draft.nativeSportType()).set("updated_at",DeviceService.now()));
                }
                if(!Boolean.TRUE.equals(prior.getDeleted())){
                    var update=new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<RunningActivity>().eq("id",prior.getId()).eq("user_id",user).eq("deleted",false).eq("version",prior.getVersion());boolean fill=false;
                    if(prior.getDistanceM()==null&&draft.distanceM()!=null){update.set("distance_m",draft.distanceM());fill=true;}
                    if(prior.getDurationS()==null&&draft.durationS()!=null){update.set("duration_s",draft.durationS());fill=true;}
                    if(prior.getAverageHeartRate()==null&&draft.averageHeartRate()!=null){update.set("average_heart_rate",draft.averageHeartRate());fill=true;}
                    if(prior.getCalories()==null&&draft.calories()!=null){update.set("calories",draft.calories());fill=true;}
                    if("OTHER".equals(prior.getSportType())&&!"OTHER".equals(draft.sportType())){update.set("sport_type",draft.sportType()).set("activity_name",draft.activityName());fill=true;}
                    if(fill){update.set("version",prior.getVersion()+1).set("updated_at",DeviceService.now());activities.update(null,update);}
                }
                existing++;continue;
            }
            var row=new RunningActivity();row.setUserId(user);row.setProviderCode("COROS");
            row.setExternalActivityId(draft.externalActivityId());row.setSportType(draft.sportType());
            row.setDeviceConfigId(device);row.setExternalSportType(draft.nativeSportType());
            row.setActivityName(draft.activityName());row.setStartTime(LocalDateTime.ofInstant(draft.startTime(),ZoneOffset.UTC));
            row.setDistanceM(draft.distanceM());row.setDurationS(draft.durationS());
            row.setAverageHeartRate(draft.averageHeartRate());row.setMaxHeartRate(draft.maxHeartRate());
            row.setAverageCadence(draft.averageCadence());row.setTotalAscent(draft.totalAscent());row.setCalories(draft.calories());
            row.setVersion(0);row.setDeleted(false);row.setCreatedAt(DeviceService.now());row.setUpdatedAt(row.getCreatedAt());
            activities.insert(row);created.add(row.getId().toString());
        }
        return new Result(drafts.size(),created.size(),existing,List.copyOf(created));
    }
    private void validate(Draft draft){
        if(draft==null||draft.externalActivityId()==null||draft.externalActivityId().isBlank()
            ||draft.externalActivityId().length()>128||draft.externalActivityId().chars().anyMatch(Character::isISOControl))
            throw new ApiException(400,"缺少已核实的高驰运动ID");
        if(draft.sportType()==null||!List.of("OUTDOOR_RUN","INDOOR_RUN","TRAIL_RUN","CYCLING","SWIMMING","WALKING","STRENGTH","OTHER").contains(draft.sportType()))throw new ApiException(400,"高驰运动类型尚未识别");
        if(draft.startTime()==null||draft.startTime().isAfter(Instant.now()))throw new ApiException(400,"缺少有效的运动开始时间");
        if(draft.activityName()==null||draft.activityName().isBlank()||draft.activityName().length()>100
            ||draft.activityName().chars().anyMatch(Character::isISOControl))throw new ApiException(400,"运动名称不合法");
        nonNegative(draft.distanceM(),"距离");nonNegative(draft.totalAscent(),"爬升");nonNegative(draft.calories(),"热量");
        if(draft.durationS()!=null&&draft.durationS()<0)throw new ApiException(400,"运动时长不能为负数");
        metric(draft.averageHeartRate());metric(draft.maxHeartRate());metric(draft.averageCadence());
        if(draft.averageHeartRate()!=null&&draft.maxHeartRate()!=null&&draft.averageHeartRate()>draft.maxHeartRate())
            throw new ApiException(400,"最大心率不能低于平均心率");
    }
    private void nonNegative(BigDecimal value,String label){if(value!=null&&value.signum()<0)throw new ApiException(400,label+"不能为负数");}
    private void metric(Integer value){if(value!=null&&(value<1||value>300))throw new ApiException(400,"运动指标超出有效范围");}
}
