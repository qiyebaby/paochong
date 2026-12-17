package com.running.studio.integration.coros;

import com.running.studio.common.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CorosRepository {
    public record Login(String id,Long userId,Long deviceId,String payload,String loginUrl,Instant expiresAt,int interval,String status,String message) {}
    private final JdbcTemplate jdbc;
    public CorosRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public void save(Login value){jdbc.update("INSERT INTO coros_login_session(id,user_id,device_config_id,encrypted_payload,browser_login_url,expires_at,interval_seconds,status,message,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",value.id(),value.userId(),value.deviceId(),value.payload(),value.loginUrl(),Timestamp.from(value.expiresAt()),value.interval(),value.status(),value.message());}
    public Login owned(Long user,Long device,String id){var values=jdbc.query("SELECT * FROM coros_login_session WHERE id=? AND user_id=? AND device_config_id=?",(row,index)->new Login(row.getString("id"),row.getLong("user_id"),row.getLong("device_config_id"),row.getString("encrypted_payload"),row.getString("browser_login_url"),row.getTimestamp("expires_at").toInstant(),row.getInt("interval_seconds"),row.getString("status"),row.getString("message")),id,user,device);if(values.isEmpty())throw new ApiException(404,"授权会话不存在");return values.get(0);}
    public void update(Login value,String payload,String status,String message){jdbc.update("UPDATE coros_login_session SET encrypted_payload=?,status=?,message=?,browser_login_url=CASE WHEN ? IN ('COMPLETED','FAILED','EXPIRED') THEN NULL ELSE browser_login_url END,updated_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=?",payload,status,message,status,value.id(),value.userId());}
    public void cancel(Long user,Long device,String except){jdbc.update("UPDATE coros_login_session SET status='FAILED',encrypted_payload=NULL,browser_login_url=NULL,message='已被新授权或本地断开操作终止',updated_at=CURRENT_TIMESTAMP WHERE user_id=? AND device_config_id=? AND status IN ('PENDING','VERIFYING') AND id<>?",user,device,except);}
    public void endpoint(Long user,Long device,String client,String issuer){jdbc.update("UPDATE device_authorization SET client_id=?,issuer=?,mcp_url=? WHERE user_id=? AND device_config_id=?",client,issuer,issuer+"/mcp",user,device);}
    public Map<String,Object> endpoint(Long user,Long device){var rows=jdbc.queryForList("SELECT client_id,issuer,mcp_url FROM device_authorization WHERE user_id=? AND device_config_id=?",user,device);if(rows.isEmpty())throw new ApiException(409,"请先完成高驰授权");return rows.get(0);}
    public void snapshot(String id,Long user,Long device,String tool,String arguments,String data){jdbc.update("INSERT INTO coros_data_snapshot(id,user_id,device_config_id,tool_name,arguments_json,response_json,mapping_status,captured_at) VALUES(?,?,?,?,?,?,'RAW_CAPTURED',CURRENT_TIMESTAMP)",id,user,device,tool,arguments,data);}
    public record Snapshot(String id,String tool,String arguments,String response,String mappingStatus,Instant capturedAt) {}
    public record SnapshotSummary(String id,String tool,String mappingStatus,Instant capturedAt) {}
    public record SportSnapshot(Long device,String response) {}
    public List<SportSnapshot> sportSnapshots(Long user){return jdbc.query("SELECT device_config_id,response_json FROM coros_data_snapshot WHERE user_id=? AND tool_name='querySportRecords' ORDER BY captured_at DESC LIMIT 200",(row,index)->new SportSnapshot(row.getLong(1),row.getString(2)),user);}
    public void mapping(Long user,Long device,String id,String status){jdbc.update("UPDATE coros_data_snapshot SET mapping_status=? WHERE id=? AND user_id=? AND device_config_id=?",status,id,user,device);}
    public List<SnapshotSummary> snapshots(Long user,Long device){return jdbc.query("SELECT id,tool_name,mapping_status,captured_at FROM coros_data_snapshot WHERE user_id=? AND device_config_id=? ORDER BY captured_at DESC,id DESC LIMIT 20",(row,index)->new SnapshotSummary(row.getString("id"),row.getString("tool_name"),row.getString("mapping_status"),row.getTimestamp("captured_at").toInstant()),user,device);}
    public Snapshot snapshot(Long user,Long device,String id){var rows=jdbc.query("SELECT * FROM coros_data_snapshot WHERE id=? AND user_id=? AND device_config_id=?",(row,index)->new Snapshot(row.getString("id"),row.getString("tool_name"),row.getString("arguments_json"),row.getString("response_json"),row.getString("mapping_status"),row.getTimestamp("captured_at").toInstant()),id,user,device);if(rows.isEmpty())throw new ApiException(404,"高驰数据快照不存在");return rows.get(0);}
}
