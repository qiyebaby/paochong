package com.running.studio.admin;
import java.util.*;import com.running.studio.common.ApiException;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;
@Service public class PlatformPolicyService{
 public record Platform(String code,String name,boolean enabled,int version,boolean integrated,String description){}
 private final JdbcTemplate jdbc;public PlatformPolicyService(JdbcTemplate jdbc){this.jdbc=jdbc;}
 public List<Platform> list(){return jdbc.query("SELECT * FROM sys_platform ORDER BY CASE code WHEN 'COROS' THEN 0 WHEN 'GARMIN' THEN 1 WHEN 'HUAWEI' THEN 2 WHEN 'XIAOMI' THEN 3 WHEN 'LOCAL_IMPORT' THEN 4 ELSE 5 END,code",(row,index)->new Platform(row.getString("code"),row.getString("name"),row.getBoolean("enabled"),row.getInt("version"),(row.getString("code").equals("COROS")||row.getString("code").equals("XIAOMI")||row.getString("code").equals("HUAWEI")||row.getString("code").equals("GARMIN")),row.getString("code").equals("COROS")?"支持官方授权与运动同步":row.getString("code").equals("XIAOMI")||row.getString("code").equals("HUAWEI")?"非官方实验同步，连接后拉取运动记录，可能失效":row.getString("code").equals("GARMIN")?"官方 Personal API 密钥连接，拉取活动与 FIT":"平台配置可管理，实际数据接入尚未开放"));}
 public boolean enabled(String code){var rows=jdbc.query("SELECT enabled FROM sys_platform WHERE code=?",(row,index)->row.getBoolean(1),code);return !rows.isEmpty()&&rows.get(0);}
 public void requireEnabled(String code){if(!enabled(code))throw new ApiException(409,"此设备平台已由管理员关闭，已保存的运动数据仍可查看");}
 @Transactional public void update(Long actor,String code,boolean enabled,int version){int changed=jdbc.update("UPDATE sys_platform SET enabled=?,version=version+1,updated_at=CURRENT_TIMESTAMP WHERE code=? AND version=?",enabled,code,version);if(changed!=1)throw new ApiException(409,"平台配置已更新，请刷新后重试");jdbc.update("INSERT INTO sys_admin_audit(actor_id,operation,target) VALUES(?,?,?)",actor,"PLATFORM_UPDATE",code);}
}
