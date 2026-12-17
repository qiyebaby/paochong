package com.running.studio.activity.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import com.running.studio.activity.entity.RunningActivity;
import java.util.Map;
import org.apache.ibatis.annotations.*;

@Mapper
public interface RunningActivityMapper extends BaseMapper<RunningActivity> {
    @Select("SELECT COUNT(*) AS run_count,SUM(distance_m) AS distance_total,SUM(COALESCE(moving_duration_s,duration_s)) AS duration_total,COUNT(distance_m) AS distance_samples,COUNT(COALESCE(moving_duration_s,duration_s)) AS duration_samples FROM running_activity ${ew.customSqlSegment}")
    Map<String,Object> summary(@Param(Constants.WRAPPER) Wrapper<RunningActivity> wrapper);
}
