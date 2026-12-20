package com.running.studio.integration.coros;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.running.studio.common.ApiException;
import com.running.studio.device.service.DeviceService;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class CorosSyncService {
    private final com.running.studio.activity.route.ActivityRouteRepository routes;
    private final com.running.studio.admin.PlatformPolicyService policy;
    private final org.springframework.beans.factory.ObjectProvider<CorosDetailService> detailProvider;private final CorosSyncRepository repository;private final DeviceService devices;private final CorosService coros;private final CorosImportService imports;private final ObjectMapper json;private final CorosSportRecordParser parser;private final ZoneId zone;private final int defaultDays,defaultInterval;
    public CorosSyncService(CorosSyncRepository repository,DeviceService devices,CorosService coros,CorosImportService imports,ObjectMapper json,CorosSportRecordParser parser,@Value("${studio.coros.timezone:Asia/Shanghai}") String timezone,@Value("${studio.coros.history-days:90}") int days,@Value("${studio.coros.interval-minutes:15}") int interval,com.running.studio.admin.PlatformPolicyService policy,com.running.studio.activity.route.ActivityRouteRepository routes,org.springframework.beans.factory.ObjectProvider<CorosDetailService> detailProvider){this.detailProvider=detailProvider;this.routes=routes;this.policy=policy;this.repository=repository;this.devices=devices;this.coros=coros;this.imports=imports;this.json=json;this.parser=parser;zone=ZoneId.of(timezone);defaultDays=Math.max(0,Math.min(36600,days));defaultInterval=Math.max(5,interval);}
    private static final LocalDate EARLIEST_DATE=LocalDate.of(1970,1,1);
    private LocalDate historyStart(int days){LocalDate start=days==0?EARLIEST_DATE:LocalDate.now(zone).minusDays(days-1);return start.isBefore(EARLIEST_DATE)?EARLIEST_DATE:start;}
    private CorosSyncRepository.State configured(CorosSyncRepository.State state,int days){return new CorosSyncRepository.State(state.user(),state.device(),state.autoEnabled(),state.intervalMinutes(),days,state.data(),state.status(),state.nextRunAt(),state.revision());}
    private LocalDate queryEnd(ObjectNode data,String day){LocalDate start=LocalDate.parse(day);String failedEnd=data.path("failedEndDates").path(day).asText(null);if(failedEnd!=null)return LocalDate.parse(failedEnd);if(dates(data.path("dailyDates")).contains(day))return start;LocalDate end=start.plusDays(data.path("batchDays").asInt(1)-1);LocalDate last=LocalDate.parse(data.path("endDate").asText(day));return end.isAfter(last)?last:end;}
    private void failedWindow(ObjectNode data,String day,LocalDate end){ObjectNode windows=data.has("failedEndDates")?(ObjectNode)data.get("failedEndDates"):json.createObjectNode();windows.put(day,end.toString());data.set("failedEndDates",windows);}
    private void splitWindow(ObjectNode data,List<String> pending,String day,LocalDate end){
        var daily=new LinkedHashSet<>(dates(data.path("dailyDates")));List<String> children=new ArrayList<>();
        for(LocalDate date=end;!date.isBefore(LocalDate.parse(day));date=date.minusDays(1)){children.add(date.toString());daily.add(date.toString());}
        pending.addAll(1,children);data.set("dailyDates",json.valueToTree(daily));data.put("plannedDays",data.path("plannedDays").asInt()+children.size());
        if(data.has("failedEndDates"))((ObjectNode)data.get("failedEndDates")).remove(day);
        var failed=new LinkedHashSet<>(dates(data.path("failedDates")));failed.remove(day);data.set("failedDates",json.valueToTree(failed));
    }
    private void owned(Long user,Long device){if(!"COROS".equals(devices.owned(user,device,false).getProviderCode()))throw new ApiException(400,"不是高驰来源");}
    public CorosSyncRepository.State state(Long user,Long device){owned(user,device);repository.ensure(user,device,defaultDays,defaultInterval);return repository.get(user,device);}
    public ObjectNode view(Long user,Long device){var state=state(user,device);ObjectNode result=state.data().deepCopy();result.put("autoEnabled",state.autoEnabled());result.put("intervalMinutes",state.intervalMinutes());result.put("historyDays",state.historyDays());result.put("status",state.status());result.put("nextRunAt",state.nextRunAt().toString());result.put("pendingDetails",repository.pendingDetailCount(user,device));result.put("syncedRecords",repository.syncedRecords(user,device));String technical=result.path("error").asText("");result.remove("error");result.remove("rejected");String message=state.status().equals("SUCCEEDED")?"运动记录同步完成，详情由系统继续补充":state.status().equals("PAUSED")?"自动同步已暂停":state.status().equals("FAILED")||state.status().equals("PARTIAL")?"部分日期暂未同步完成，系统会自动重试，已同步记录可正常查看":"系统正在同步运动记录";if(technical.contains("授权失效")||technical.contains("重新授权"))message="高驰授权已失效，请重新连接账号";boolean enabled=policy.enabled("COROS");result.put("platformEnabled",enabled);if(!enabled){result.put("status","PAUSED");message="高驰平台已由管理员关闭，已保存数据仍可查看";}long pendingRoutes=routes.pendingCount(user,device),pendingDetails=repository.pendingDetailCount(user,device);result.put("pendingRoutes",pendingRoutes);result.put("completeRecords",routes.completeCount(user,device));if(enabled&&state.status().equals("SUCCEEDED")&&(pendingRoutes>0||pendingDetails>0)){result.put("status","SUPPLEMENTING");message="运动记录已保存，系统正在同步详情、训练标签和轨迹";}result.put("message",message);return result;}
    public ObjectNode settings(Long user,Long device,boolean auto,int interval,int days){if(interval<5||interval>1440||days<0||days>36600)throw new ApiException(400,"同步间隔须5–1440分钟，历史范围须0–36600天（0表示全部历史）");var state=state(user,device);var data=state.data().deepCopy();if(days!=state.historyDays()){data=plan(configured(state,days),historyStart(days),LocalDate.now(zone),"HISTORY",List.of());data.put("historyAttempted",false);data.put("historyComplete",false);}data.put("pauseManual",!auto);repository.save(state,data,auto?"QUEUED":"PAUSED",Instant.now(),auto,interval,days);return view(user,device);}
    public ObjectNode request(Long user,Long device,String start,String end){return request(user,device,start,end,null);}
    public ObjectNode request(Long user,Long device,String start,String end,String key){return request(user,device,start,end,key,null);}
    public ObjectNode request(Long user,Long device,String start,String end,String key,com.running.studio.integration.SyncScope scope){var state=state(user,device);if(key!=null){if(!key.matches("[A-Za-z0-9_-]{8,100}"))throw new ApiException(400,"请求幂等标识不合法");if(key.equals(state.data().path("requestKey").asText())){if(!Objects.equals(start,state.data().path("requestStart").isNull()?null:state.data().path("requestStart").asText(null))||!Objects.equals(end,state.data().path("requestEnd").isNull()?null:state.data().path("requestEnd").asText(null)))throw new ApiException(409,"幂等标识已用于其他日期范围");return view(user,device);}}if(!devices.owned(user,device,false).getEnabled()||!"AUTHORIZED".equals(devices.authorization(user,device).status()))throw new ApiException(409,"请先启用配置并完成高驰授权");if(state.status().equals("RUNNING"))throw new ApiException(409,"当前同步正在处理，请稍后或先暂停");LocalDate last=LocalDate.now(zone),first=last.minusDays(89);String mode="MANUAL_HISTORY";int scopeLimit=0;
        if(scope!=null&&(scope.hasLimit()||scope.isAll()||(scope.days()!=null&&scope.days()>0))){
            if(scope.hasLimit()){scopeLimit=scope.limitOr(0);first=last.minusYears(3);}
            else if(scope.isAll())first=historyStart(0);
            else first=last.minusDays(scope.daysOrDefault()-1);
        }
        if(start!=null||end!=null){try{first=LocalDate.parse(start);last=LocalDate.parse(end);}catch(Exception e){throw new ApiException(400,"日期格式须yyyy-MM-dd");}mode="MANUAL";scopeLimit=0;}
        if(first.isAfter(last)||first.isBefore(EARLIEST_DATE)||last.isAfter(LocalDate.now(zone)))throw new ApiException(400,"同步日期须从1970年起且不能在未来");
        var data=plan(state,first,last,mode,List.of());data.put("scopeLimit",scopeLimit);data.put("requestKey",key);data.put("requestStart",start);data.put("requestEnd",end);repository.save(state,data,"QUEUED",Instant.now());return view(user,device);
    }
    public record IncrementalResult(boolean triggered,String state,Instant lastSyncAt,String message){}
    private Instant dataInstant(ObjectNode data,String key){String value=data.path(key).asText(null);if(value==null||value.isBlank())return null;try{return Instant.parse(value);}catch(Exception ignored){return null;}}
    /** 进入页面时调用：超过阈值未同步则把增量同步提前排队，不打断正在进行的同步，也不覆盖用户暂停。 */
    public IncrementalResult requestIncrementalIfStale(Long user,Long device,java.time.Duration staleAfter){
        var state=state(user,device);var data=state.data();
        Instant last=dataInstant(data,"lastSuccessAt");Instant finished=dataInstant(data,"lastFinishedAt");
        if(finished!=null&&(last==null||finished.isAfter(last)))last=finished;
        if(data.path("pauseManual").asBoolean(false)||!state.autoEnabled())
            return new IncrementalResult(false,"PAUSED",last,"自动同步已暂停");
        if(state.status().equals("RUNNING")||state.status().equals("QUEUED"))
            return new IncrementalResult(false,"SYNCING",last,"正在同步最新运动记录");
        if(last!=null&&last.isAfter(Instant.now().minus(staleAfter)))
            return new IncrementalResult(false,"FRESH",last,"运动记录已是最新");
        repository.save(state,data.deepCopy(),"QUEUED",Instant.now());
        return new IncrementalResult(true,"SYNCING",last,"正在同步最新运动记录");
    }
    public void authorized(Long user,Long device){var state=state(user,device);if(state.autoEnabled()){var data=plan(state,historyStart(state.historyDays()),LocalDate.now(zone),"HISTORY",List.of());data.put("historyAttempted",false);data.put("historyComplete",false);repository.save(state,data,"QUEUED",Instant.now());}}
    private List<String> dates(JsonNode node){List<String> result=new ArrayList<>();if(node.isArray())node.forEach(value->result.add(value.asText()));return result;}
    private ObjectNode plan(CorosSyncRepository.State state,LocalDate start,LocalDate end,String mode,List<String> retry){
        ObjectNode data=state.data().deepCopy();LocalDate cutoff=mode.equals("HISTORY")||mode.equals("MANUAL_HISTORY")?start:historyStart(state.historyDays());List<String> failed=dates(state.data().path("failedDates"));
        if(!mode.equals("MANUAL"))failed=failed.stream().filter(day->!LocalDate.parse(day).isBefore(cutoff)&&!LocalDate.parse(day).isAfter(end)).toList();
        // 批量同步：统一按30天窗口拉取（单次limit最高100条），窗口截断/不完整时由splitWindow自动拆天重试，不逐日逐条请求
        int batch=30;
        LinkedHashSet<String> queue=new LinkedHashSet<>();for(LocalDate last=end;!last.isBefore(start);){LocalDate first=last.minusDays(batch-1);if(first.isBefore(start))first=start;queue.add(first.toString());last=first.minusDays(1);}
        data.put("batchDays",batch);data.remove("dailyDates");data.remove("scopeLimit");
        for(String day:retry)if(!LocalDate.parse(day).isBefore(cutoff)&&!LocalDate.parse(day).isAfter(end))queue.add(day);
        data.set("pendingDates",json.valueToTree(queue));data.set("failedDates",json.valueToTree(failed));data.put("mode",mode);data.put("startDate",start.toString());data.put("endDate",end.toString());data.put("plannedDays",queue.size());
        for(String key:List.of("processedDays","received","created","existing","rejected","detailErrors","detailsFetched","retryCount"))data.put(key,0);if(mode.equals("HISTORY")||mode.equals("MANUAL_HISTORY")||mode.equals("INCREMENTAL"))data.put("historyAuditDate",LocalDate.now(zone).toString());data.put("pauseManual",false);data.putNull("error");return data;
    }
    public void resume(Long user,Long device){var state=state(user,device);var data=state.data().deepCopy();if(data.path("mode").asText().equals("MANUAL")||dates(data.path("pendingDates")).isEmpty())return;LocalDate today=LocalDate.now(zone),end=LocalDate.parse(data.path("endDate").asText(today.toString()));if(!end.isBefore(today))return;LocalDate cutoff=historyStart(state.historyDays());LinkedHashSet<String> pending=new LinkedHashSet<>();for(LocalDate day=today;day.isAfter(end)&&!day.isBefore(cutoff);day=day.minusDays(1))pending.add(day.toString());for(String day:dates(data.path("pendingDates")))if(!LocalDate.parse(day).isBefore(cutoff))pending.add(day);List<String> failed=dates(data.path("failedDates")).stream().filter(day->!LocalDate.parse(day).isBefore(cutoff)).toList();pending.addAll(failed);data.set("pendingDates",json.valueToTree(pending));data.set("failedDates",json.valueToTree(failed));data.put("plannedDays",data.path("processedDays").asInt()+pending.size());data.put("startDate",cutoff.toString());data.put("endDate",today.toString());data.put("retryCount",0);if(state.historyDays()>0&&pending.size()==state.historyDays())data.put("historyAuditDate",today.toString());repository.save(state,data,state.status().equals("PAUSED")?"PAUSED":"QUEUED",Instant.now());}
    public void step(Long user,Long device){var state=state(user,device);if(state.data().path("pauseManual").asBoolean(false))return;if(!state.autoEnabled()&&!state.data().path("mode").asText().startsWith("MANUAL"))return;if(state.nextRunAt().isAfter(Instant.now()))return;
        var pending=dates(state.data().path("pendingDates"));
        if(pending.isEmpty()){
            if(!state.autoEnabled())return;
            boolean attempted=state.data().path("historyAttempted").asBoolean(false);LocalDate end=LocalDate.now(zone),start=historyStart(state.historyDays());boolean audit=!end.toString().equals(state.data().path("historyAuditDate").asText());
            if(attempted&&audit&&(state.historyDays()==0||state.historyDays()>90)){LocalDate recent=end.minusDays(29);if(recent.isAfter(start))start=recent;}
            if(attempted&&!audit){LocalDate covered=LocalDate.parse(state.data().path("lastCoveredDate").asText(state.data().path("endDate").asText(end.minusDays(6).toString())));LocalDate overlap=covered.minusDays(6);if(overlap.isBefore(end.minusDays(6))){if(overlap.isAfter(start))start=overlap;}else start=end.minusDays(6);}
            if(start.isBefore(historyStart(state.historyDays())))start=historyStart(state.historyDays());
            repository.save(state,plan(state,start,end,attempted?"INCREMENTAL":"HISTORY",dates(state.data().path("failedDates"))),"QUEUED",Instant.now());return;
        }
        ObjectNode data=state.data().deepCopy();String day=pending.get(0);LocalDate end=queryEnd(data,day);data.put("activeDate",day);data.put("activeEndDate",end.toString());repository.save(state,data,"RUNNING",Instant.now());state=repository.get(user,device);data=state.data().deepCopy();
        try{
            String query=LocalDate.parse(day).format(DateTimeFormatter.BASIC_ISO_DATE);int limit=coros.recordLimit(user,device);var result=coros.read(user,device,"querySportRecords",query,end.format(DateTimeFormatter.BASIC_ISO_DATE),limit);
            var parsed=parser.parse(json.writeValueAsString(result.rawResult()));boolean incomplete=!parsed.issues().isEmpty()||parsed.total()>=limit;
            data.put("received",data.path("received").asInt()+parsed.total());data.put("rejected",data.path("rejected").asInt()+parsed.issues().size());
            if(!parsed.records().isEmpty()){int scopeLimit=data.path("scopeLimit").asInt(0);int already=data.path("created").asInt()+data.path("existing").asInt();var imported=imports.importSnapshot(user,device,result.snapshotId(),scopeLimit>0?Math.max(1,scopeLimit-already):0);data.put("created",data.path("created").asInt()+imported.created());data.put("existing",data.path("existing").asInt()+imported.existing());
                // 一条龙同步：新记录入库后立即补详情（训练标签/步频/爬升），不等后台轮询阶段；失败不拖住整批，由详情队列重试
                if(!imported.createdIds().isEmpty()){var detailService=detailProvider.getIfAvailable();if(detailService!=null){var pool=java.util.concurrent.Executors.newFixedThreadPool(Math.min(3,imported.createdIds().size()));try{var futures=imported.createdIds().stream().map(id->pool.submit(()->{try{detailService.refresh(user,Long.parseLong(id),false);}catch(Exception ignored){}})).toList();for(var future:futures)try{future.get(120,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception ignored){}}finally{pool.shutdownNow();}}}}
            if(incomplete&&end.isAfter(LocalDate.parse(day))){
                // A wide response may be truncated or contain incompatible records: retry every day before marking coverage complete.
                splitWindow(data,pending,day,end);incomplete=false;
            }
            if(!incomplete){if(data.has("failedEndDates"))((ObjectNode)data.get("failedEndDates")).remove(day);var resolved=new LinkedHashSet<>(dates(data.path("failedDates")));resolved.remove(day);data.set("failedDates",json.valueToTree(resolved));if(resolved.isEmpty())data.putNull("error");}if(incomplete){failedWindow(data,day,end);var failed=new LinkedHashSet<>(dates(data.path("failedDates")));failed.add(day);data.set("failedDates",json.valueToTree(failed));data.put("error",parsed.total()>=limit?"单日返回达到limit，可能截断，未标为完整":"部分运动字段无法映射，原始快照已保留");}
            int limitTotal=data.path("scopeLimit").asInt(0);
            if(limitTotal>0&&data.path("created").asInt()+data.path("existing").asInt()>=limitTotal&&pending.size()>1)pending=new ArrayList<>(pending.subList(0,1));
            advance(state,data,pending);
        }catch(Exception exception){int retry=data.path("retryCount").asInt()+1;data.put("retryCount",retry);data.put("error",exception instanceof ApiException?exception.getMessage():"同步失败，请查看后端日志");
            if(retry>=3){if(end.isAfter(LocalDate.parse(day)))splitWindow(data,pending,day,end);else{failedWindow(data,day,end);var failed=new LinkedHashSet<>(dates(data.path("failedDates")));failed.add(day);data.set("failedDates",json.valueToTree(failed));}advance(state,data,pending);}else repository.save(state,data,"FAILED",Instant.now().plusSeconds(60L*retry));
        }
    }
    private void advance(CorosSyncRepository.State state,ObjectNode data,List<String> pending){pending.remove(0);data.set("pendingDates",json.valueToTree(pending));data.put("processedDays",data.path("processedDays").asInt()+1);data.put("retryCount",0);boolean done=pending.isEmpty();if(done){boolean history=data.path("mode").asText().equals("HISTORY")||data.path("mode").asText().equals("MANUAL_HISTORY")||data.path("historyAttempted").asBoolean(false);data.put("historyAttempted",history);data.put("historyComplete",history&&dates(data.path("failedDates")).isEmpty());data.put("lastFinishedAt",Instant.now().toString());if(dates(data.path("failedDates")).isEmpty()){data.put("lastSuccessAt",Instant.now().toString());if(!data.path("mode").asText().equals("MANUAL")){String end=data.path("endDate").asText();String old=data.path("lastCoveredDate").asText(end);data.put("lastCoveredDate",LocalDate.parse(old).isAfter(LocalDate.parse(end))?old:end);}}}repository.save(state,data,done?dates(data.path("failedDates")).isEmpty()?"SUCCEEDED":"PARTIAL":"QUEUED",Instant.now().plusSeconds(done?state.intervalMinutes()*60L:1));}
    public void detailResult(Long user,Long device,boolean success){var state=state(user,device);var data=state.data().deepCopy();String key=success?"detailsFetched":"detailErrors";data.put(key,data.path(key).asInt()+1);repository.save(state,data,state.status(),state.nextRunAt());}
}
