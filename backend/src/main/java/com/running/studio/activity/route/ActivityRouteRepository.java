package com.running.studio.activity.route;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Repository
public class ActivityRouteRepository {
    private final JdbcTemplate jdbc;private final ObjectMapper json;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.running.studio.race.RaceMatchService raceMatch;
    private static final String TERMINAL="('AVAILABLE','NO_GPS','NOT_SUPPORTED')";
    public ActivityRouteRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    public ActivityRouteService.View get(Long user,Long id){var rows=jdbc.query("SELECT payload_json FROM running_activity_route WHERE user_id=? AND activity_id=?",(row,index)->{try{return json.readValue(row.getString(1),ActivityRouteService.View.class);}catch(Exception e){throw new ApiException(503,"轨迹缓存读取失败");}},user,id);return rows.isEmpty()?null:rows.get(0);}
    @Transactional public void save(Long user,Long id,ActivityRouteService.View value){String payload;try{payload=json.writeValueAsString(value);}catch(Exception e){throw new ApiException(500,"无法保存轨迹数据");}boolean failed=List.of("UNAVAILABLE","RATE_LIMITED").contains(value.status());Timestamp at=value.fetchedAt()==null?null:Timestamp.from(value.fetchedAt()),retry=value.retryAfter()==null?null:Timestamp.from(value.retryAfter());
        int changed=jdbc.update("UPDATE running_activity_route SET status=?,payload_json=?,point_count=?,fetched_at=?,next_attempt_at=?,attempts=CASE WHEN ? THEN attempts+1 ELSE 0 END WHERE user_id=? AND activity_id=?",value.status(),payload,value.pointCount(),at,retry,failed,user,id);
        if(changed==0)jdbc.update("INSERT INTO running_activity_route(activity_id,user_id,status,payload_json,point_count,fetched_at,next_attempt_at,attempts) SELECT ?,?,?,?,?,?,?,? WHERE EXISTS(SELECT 1 FROM running_activity WHERE id=? AND user_id=? AND deleted=FALSE)",id,user,value.status(),payload,value.pointCount(),at,retry,failed?1:0,id,user);
        jdbc.update("UPDATE running_activity SET route_status=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=? AND deleted=FALSE",value.status(),id,user);
        // 赛事自动识别：轨迹落库是各品牌同步/手动导入的统一写入点（活动本体可能先于轨迹到达），
        // 轨迹可用后尝试标注；tryMatch 内部吞异常，绝不阻断同步。
        if(raceMatch!=null&&"AVAILABLE".equals(value.status()))raceMatch.tryMatch(user,id);
    }
    public List<Long> pending(Long user,Long device,int limit){return jdbc.query("SELECT a.id FROM running_activity a LEFT JOIN running_activity_route r ON r.activity_id=a.id AND r.user_id=a.user_id WHERE a.user_id=? AND a.device_config_id=? AND a.provider_code='COROS' AND a.deleted=FALSE AND a.external_sport_type IS NOT NULL AND (r.activity_id IS NULL OR (r.status NOT IN "+TERMINAL+" AND (r.next_attempt_at IS NULL OR r.next_attempt_at<=CURRENT_TIMESTAMP))) ORDER BY a.start_time DESC LIMIT "+Math.max(1,Math.min(10,limit)),(row,index)->row.getLong(1),user,device);}
    public long pendingCount(Long user,Long device){return jdbc.queryForObject("SELECT COUNT(*) FROM running_activity a LEFT JOIN running_activity_route r ON r.activity_id=a.id AND r.user_id=a.user_id WHERE a.user_id=? AND a.device_config_id=? AND a.provider_code='COROS' AND a.deleted=FALSE AND (r.activity_id IS NULL OR r.status NOT IN "+TERMINAL+")",Long.class,user,device);}
    public long completeCount(Long user,Long device){return jdbc.queryForObject("SELECT COUNT(*) FROM running_activity a JOIN coros_activity_detail c ON c.activity_id=a.id AND c.user_id=a.user_id JOIN running_activity_route r ON r.activity_id=a.id AND r.user_id=a.user_id WHERE a.user_id=? AND a.device_config_id=? AND a.provider_code='COROS' AND a.deleted=FALSE AND c.status IN ('COMPLETE','NOT_SUPPORTED') AND r.status IN "+TERMINAL,Long.class,user,device);}
    public Instant blockedUntil(Long user,Long device){return jdbc.queryForObject("SELECT MAX(r.next_attempt_at) FROM running_activity_route r JOIN running_activity a ON a.id=r.activity_id AND a.user_id=r.user_id WHERE a.user_id=? AND a.device_config_id=? AND a.deleted=FALSE AND r.status='RATE_LIMITED'",(row,index)->{Timestamp at=row.getTimestamp(1);return at==null?null:at.toInstant();},user,device);}
    public List<Long> savedIds(Long user,Long device,long after){return jdbc.query("SELECT id FROM running_activity WHERE user_id=? AND device_config_id=? AND provider_code='COROS' AND deleted=FALSE AND id>? ORDER BY id LIMIT 200",(row,index)->row.getLong(1),user,device,after);}
    public List<Long> between(Long user,Long device,Instant start,Instant end){return jdbc.query("SELECT id FROM running_activity WHERE user_id=? AND device_config_id=? AND provider_code='COROS' AND deleted=FALSE AND start_time>=? AND start_time<? ORDER BY start_time DESC LIMIT 200",(row,index)->row.getLong(1),user,device,Timestamp.from(start),Timestamp.from(end));}
}
