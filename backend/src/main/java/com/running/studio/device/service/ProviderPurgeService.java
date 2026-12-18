package com.running.studio.device.service;

import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 彻底删除某数据来源已同步的全部数据（硬删除），供重新同步测试。 */
@Service
public class ProviderPurgeService {
    private final JdbcTemplate jdbc; private final DeviceService devices;
    public ProviderPurgeService(JdbcTemplate jdbc, DeviceService devices){this.jdbc=jdbc;this.devices=devices;}

    public Map<String,Object> count(Long user, Long deviceId){
        var device=devices.owned(user,deviceId,false);
        long total=jdbc.queryForObject("SELECT COUNT(*) FROM running_activity WHERE user_id=? AND provider_code=?",Long.class,user,device.getProviderCode());
        return Map.of("providerCode",device.getProviderCode(),"displayName",device.getDisplayName(),"activityCount",total);
    }

    @Transactional public Map<String,Object> purge(Long user, Long deviceId){
        var device=devices.owned(user,deviceId,false);
        String provider=device.getProviderCode();
        // 关联数据先删：轨迹、详情、快照（按活动或设备关联）
        jdbc.update("DELETE FROM running_activity_route WHERE user_id=? AND activity_id IN (SELECT id FROM running_activity WHERE user_id=? AND provider_code=?)",user,user,provider);
        try{jdbc.update("DELETE FROM coros_activity_detail WHERE user_id=? AND activity_id IN (SELECT id FROM running_activity WHERE user_id=? AND provider_code=?)",user,user,provider);}catch(Exception ignored){}
        try{jdbc.update("DELETE FROM coros_data_snapshot WHERE user_id=? AND device_config_id IN (SELECT id FROM user_device_config WHERE user_id=? AND provider_code=?)",user,user,provider);}catch(Exception ignored){}
        int deleted=jdbc.update("DELETE FROM running_activity WHERE user_id=? AND provider_code=?",user,provider);
        return Map.of("providerCode",provider,"displayName",device.getDisplayName(),"deletedCount",deleted);
    }
}
