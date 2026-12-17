package com.running.studio.device.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.running.studio.device.entity.DeviceAuthorization;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;
@Mapper
public interface DeviceAuthorizationMapper extends BaseMapper<DeviceAuthorization> {
    @Select("SELECT COUNT(*) FROM device_authorization a JOIN user_device_config d ON a.device_config_id=d.id AND a.user_id=d.user_id WHERE a.user_id=#{userId} AND d.deleted=FALSE AND a.authorization_status='AUTHORIZED'")
    long authorizedCount(@Param("userId") Long userId);
}
