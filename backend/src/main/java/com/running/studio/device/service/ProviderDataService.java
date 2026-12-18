package com.running.studio.device.service;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
/** 按来源硬删除测试数据：活动及关联轨迹/详情/快照，不影响其他来源。 */
@Service
public class ProviderDataService {
    private final DeviceService devices; private final JdbcTemplate jdbc;
    public ProviderDataService(DeviceService devices,JdbcTemplate jdbc){this.devices=devices;this.jdbc=jdbc;}
    public Map<String,Object> count(Long user,Long deviceId){
        var device=devices.owned(user,deviceId,false);
        Long count=jdbc.queryForObject("SELECT COUNT(*) FROM running_activity WHERE user_id=? AND provider_code=?",Long.class,user,device.getProviderCode());
        return Map.of("providerCode",device.getProviderCode(),"displayName",device.getDisplayName(),"count",count==null?0:count);
    }
    @Transactional public Map<String,Object> deleteAll(Long user,Long deviceId){
        var device=devices.owned(user,deviceId,false); String provider=device.getProviderCode();
        String ids="SELECT id FROM running_activity WHERE user_id=? AND provider_code=?";
        jdbc.update("DELETE FROM running_activity_route WHERE user_id=? AND activity_id IN ("+ids+")",user,user,provider);
        try{jdbc.update("DELETE FROM coros_activity_detail WHERE user_id=? AND activity_id IN ("+ids+")",user,user,provider);}catch(Exception ignored){}
        try{jdbc.update("DELETE FROM coros_data_snapshot WHERE user_id=? AND device_config_id=?",user,deviceId);}catch(Exception ignored){}
        int deleted=jdbc.update("DELETE FROM running_activity WHERE user_id=? AND provider_code=?",user,provider);
        return Map.of("providerCode",provider,"displayName",device.getDisplayName(),"deleted",deleted,
            "message","已删除「"+device.getDisplayName()+"」同步的 "+deleted+" 条运动记录");
    }
}
