package com.running.studio.integration.coros;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.system.service.DatabaseBackupService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

/** Rebind existing records using stored official IDs, without contacting COROS. */
@Service
public class CorosLocalBackfill {
    public record Result(long records,int bound,int unresolved,long cachedDetails,long cachedRoutes) {}
    private record Binding(long device,Integer type) {}
    private final JdbcTemplate jdbc;private final ObjectMapper json;private final CorosSportRecordParser parser;
    private final CorosDetailService details;private final ActivityRouteService routes;private final DatabaseBackupService backups;
    public CorosLocalBackfill(JdbcTemplate jdbc,ObjectMapper json,CorosSportRecordParser parser,CorosDetailService details,ActivityRouteService routes,DatabaseBackupService backups){this.jdbc=jdbc;this.json=json;this.parser=parser;this.details=details;this.routes=routes;this.backups=backups;}
    public synchronized Result run() throws Exception {
        var users=jdbc.query("SELECT DISTINCT user_id FROM running_activity WHERE provider_code='COROS' AND deleted=FALSE",(row,index)->row.getLong(1));
        if(!users.isEmpty()&&jdbc.queryForObject("SELECT COUNT(*) FROM sys_setting WHERE setting_key='coros.local-backfill.v1'",Integer.class)==0)backups.createSnapshot();
        int bound=0,unresolved=0;
        for(Long user:users){
            Map<String,Set<Binding>> evidence=new HashMap<>();
            jdbc.query("SELECT s.device_config_id,s.tool_name,s.arguments_json,s.response_json FROM coros_data_snapshot s JOIN user_device_config d ON d.id=s.device_config_id AND d.user_id=s.user_id WHERE s.user_id=? AND d.provider_code='COROS' AND d.deleted=FALSE AND s.tool_name IN ('querySportRecords','getActivityDetail','queryActivityLapData')",(org.springframework.jdbc.core.RowCallbackHandler)row->{
                try{long device=row.getLong(1);if(row.getString(2).equals("querySportRecords")){
                    for(var record:parser.parse(row.getString(4)).records())add(evidence,record.externalActivityId(),device,record.nativeSportType());
                }else{var args=json.readTree(row.getString(3));if(args.hasNonNull("labelId"))add(evidence,args.path("labelId").asText(),device,args.path("sportType").canConvertToInt()?args.path("sportType").asInt():null);}}
                catch(Exception ignored){ /* Unreadable evidence cannot justify assigning a record. */ }
            },user);
            jdbc.query("SELECT a.external_activity_id,c.device_config_id FROM coros_activity_detail c JOIN running_activity a ON a.id=c.activity_id AND a.user_id=c.user_id JOIN user_device_config d ON d.id=c.device_config_id AND d.user_id=c.user_id WHERE c.user_id=? AND a.provider_code='COROS' AND a.deleted=FALSE AND d.provider_code='COROS' AND d.deleted=FALSE",(org.springframework.jdbc.core.RowCallbackHandler)row->add(evidence,row.getString(1),row.getLong(2),null),user);
            for(var row:jdbc.queryForList("SELECT id,external_activity_id,device_config_id,external_sport_type FROM running_activity WHERE user_id=? AND provider_code='COROS' AND deleted=FALSE AND (device_config_id IS NULL OR external_sport_type IS NULL)",user)){
                Long device=row.get("device_config_id")==null?null:((Number)row.get("device_config_id")).longValue();Integer type=row.get("external_sport_type")==null?null:((Number)row.get("external_sport_type")).intValue();
                Set<Long> devices=new HashSet<>();Set<Integer> types=new HashSet<>();
                for(var candidate:evidence.getOrDefault(row.get("external_activity_id").toString(),Set.of()))if((device==null||device==candidate.device())&&(type==null||candidate.type()==null||type.equals(candidate.type()))){devices.add(candidate.device());if(candidate.type()!=null)types.add(candidate.type());}
                if(devices.size()!=1||types.size()>1){unresolved++;continue;}
                long target=devices.iterator().next();Integer nativeType=type!=null?type:types.isEmpty()?null:types.iterator().next();
                if(device!=null&&nativeType==null){unresolved++;continue;}
                bound+=jdbc.update("UPDATE running_activity SET device_config_id=COALESCE(device_config_id,?),external_sport_type=COALESCE(external_sport_type,?),updated_at=CURRENT_TIMESTAMP,version=version+1 WHERE id=? AND user_id=? AND deleted=FALSE AND (device_config_id IS NULL OR external_sport_type IS NULL) AND (device_config_id IS NULL OR device_config_id=?)",target,nativeType,row.get("id"),user,target);
                if(nativeType==null)unresolved++;
            }
            for(Long device:jdbc.query("SELECT DISTINCT device_config_id FROM running_activity WHERE user_id=? AND provider_code='COROS' AND deleted=FALSE AND device_config_id IS NOT NULL",(row,index)->row.getLong(1),user)){details.normalizeSaved(user,device);routes.backfill(user,device);}
        }
        if(!users.isEmpty())jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) SELECT COALESCE(MAX(id),0)+1,'coros.local-backfill.v1','completed' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_setting) _seed WHERE setting_key='coros.local-backfill.v1')");
        return new Result(count("running_activity","provider_code='COROS' AND deleted=FALSE"),bound,unresolved,count("coros_activity_detail","1=1"),count("running_activity_route","status IN ('AVAILABLE','NO_GPS','NOT_SUPPORTED')"));
    }
    private void add(Map<String,Set<Binding>> evidence,String id,long device,Integer type){if(id!=null&&!id.isBlank())evidence.computeIfAbsent(id,key->new HashSet<>()).add(new Binding(device,type));}
    private long count(String table,String condition){return jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE "+condition,Long.class);}
}
