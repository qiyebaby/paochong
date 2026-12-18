package com.running.studio.integration.coros;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.common.ApiException;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class CorosDetailService {
    public record Field(String key,String label,String value,String category) {}
    public record Column(String key,String title) {}
    public record Series(String lap,Double heartRate,Double pace) {}
    public record View(String status,Instant fetchedAt,List<Field> fields,List<Column> columns,List<Map<String,String>> laps,List<Series> series,String paceUnit,List<String> fitUrls,ObjectNode raw,Map<String,java.math.BigDecimal> summary,boolean fitCached) {}
    private final CorosSummaryMapper summaryMapper;
    private final CorosTrainingMapper trainingMapper;private final ActivityRouteService routes;
    private final ActivityService activities;private final RunningActivityMapper mapper;private final CorosService coros;private final CorosRepository snapshots;private final CorosSyncRepository repository;private final CorosSportRecordParser parser;private final ObjectMapper json;
    private final java.util.concurrent.ConcurrentHashMap<Long,Object> locks=new java.util.concurrent.ConcurrentHashMap<>();
    public CorosDetailService(ActivityService activities,RunningActivityMapper mapper,CorosService coros,CorosRepository snapshots,CorosSyncRepository repository,CorosSportRecordParser parser,ObjectMapper json,CorosSummaryMapper summaryMapper,CorosTrainingMapper trainingMapper,ActivityRouteService routes){this.trainingMapper=trainingMapper;this.routes=routes;this.summaryMapper=summaryMapper;this.activities=activities;this.mapper=mapper;this.coros=coros;this.snapshots=snapshots;this.repository=repository;this.parser=parser;this.json=json;}
    public View get(Long user,Long activity){activities.owned(user,activity);var saved=repository.detail(user,activity);View value=saved==null?view("NOT_FETCHED",null,json.createObjectNode()):view(saved.status(),saved.fetchedAt(),saved.raw());return new View(value.status(),value.fetchedAt(),value.fields(),value.columns(),value.laps(),value.series(),value.paceUnit(),value.fitUrls(),value.raw(),value.summary(),routes.hasOriginal(user,activity));}
    private RunningActivity source(Long user,Long activity){var row=activities.owned(user,activity);if(!"COROS".equals(row.getProviderCode()))throw new ApiException(409,"此记录不是高驰来源");
        if(row.getDeviceConfigId()==null||row.getExternalSportType()==null){for(var source:snapshots.sportSnapshots(user)){var parsed=parser.parse(source.response());for(var draft:parsed.records())if(draft.externalActivityId().equals(row.getExternalActivityId())&&draft.nativeSportType()!=null){repository.refreshMetadata(user,source.device(),draft.externalActivityId(),draft.nativeSportType());row=activities.owned(user,activity);break;}if(row.getDeviceConfigId()!=null&&row.getExternalSportType()!=null)break;}}
        if(row.getDeviceConfigId()==null||row.getExternalSportType()==null)throw new ApiException(409,"缺少官方设备来源或运动类型，请先同步此记录日期");return row;
    }
    public View refresh(Long user,Long activity,boolean fitOnly){activities.owned(user,activity);synchronized(locks.computeIfAbsent(activity,ignored->new Object())){return refreshLocked(user,activity,fitOnly);}}
    private View refreshLocked(Long user,Long activity,boolean fitOnly){var row=source(user,activity);var prior=repository.detail(user,activity);ObjectNode raw=prior==null?json.createObjectNode():prior.raw().deepCopy();if(!fitOnly)raw.put("metricToolVersion",2);boolean failed=false;
        for(String tool:fitOnly?List.of("queryActivityFitFileDownloadUrls"):List.of("getActivityDetail","queryActivityLapData")){
            ObjectNode part=json.createObjectNode();try{part.set("result",coros.invoke(user,row.getDeviceConfigId(),tool,Map.of("labelId",row.getExternalActivityId(),"sportType",row.getExternalSportType())));part.put("status","AVAILABLE");}
            catch(ApiException e){boolean missing=e.getStatus()==409&&e.getMessage().startsWith("当前授权未提供工具");part.put("status",missing?"NOT_SUPPORTED":"FAILED");part.put("message",e.getMessage());if(!missing)failed=true;if(raw.path(tool).has("result")){part.set("result",raw.path(tool).path("result"));part.put("status","STALE");}}
            if(part.path("status").asText().equals("AVAILABLE")){part.put("capturedAt",Instant.now().toString());snapshots.snapshot(UUID.randomUUID().toString(),user,row.getDeviceConfigId(),tool,json.valueToTree(Map.of("labelId",row.getExternalActivityId(),"sportType",row.getExternalSportType())).toString(),part.path("result").toString());}else if(raw.path(tool).has("capturedAt"))part.set("capturedAt",raw.path(tool).path("capturedAt"));
            raw.set(tool,part);
        }
        JsonNode detail=decode(raw.path("getActivityDetail").path("result"));boolean progress=detail.toString().contains("in progress");
        for(String tool:List.of("getActivityDetail","queryActivityLapData")){if(List.of("FAILED","STALE").contains(raw.path(tool).path("status").asText()))failed=true;}if(!raw.path("getActivityDetail").has("result"))failed=true;
        String status=fitOnly&&prior!=null?prior.status():raw.path("getActivityDetail").path("status").asText().equals("NOT_SUPPORTED")?"NOT_SUPPORTED":failed?"PARTIAL":progress?"IN_PROGRESS":"COMPLETE";repository.detail(user,row.getDeviceConfigId(),activity,raw,status,fitOnly&&prior==null?Instant.now():Instant.now().plusSeconds(900),fitOnly);
        if(!fitOnly&&raw.path("getActivityDetail").path("status").asText().equals("AVAILABLE"))enrich(user,row,raw);return get(user,activity);
    }
    private JsonNode decode(JsonNode raw){if(raw.hasNonNull("structuredContent"))return raw.path("structuredContent");if(raw.path("content").isArray()){List<JsonNode> values=new ArrayList<>();for(JsonNode item:raw.path("content")){if("resource_link".equals(item.path("type").asText())){values.add(item);continue;}JsonNode content=item;if("resource".equals(item.path("type").asText())&&item.path("resource").has("text"))content=item.path("resource");else if(!"text".equals(item.path("type").asText()))continue;String text=content.path("text").asText();JsonNode value=json.getNodeFactory().textNode(text);for(int depth=0;depth<4;depth++){try{value=json.readTree(text);if(value.isTextual()){text=value.asText();continue;}break;}catch(Exception ignored){value=json.getNodeFactory().textNode(text);break;}}values.add(value);}if(values.size()==1)return values.get(0);return json.valueToTree(values);}return raw;}
    private View view(String status,Instant at,ObjectNode raw){List<Field> fields=new ArrayList<>();for(String tool:List.of("getActivityDetail","queryActivityLapData")){JsonNode node=decode(raw.path(tool).path("result"));flatten(node,tool,fields);if(raw.path(tool).has("message"))fields.add(new Field(tool+".state","读取状态",raw.path(tool).path("message").asText(),"来源"));}
        JsonNode lapData=decode(raw.path("queryActivityLapData").path("result"));List<JsonNode> lapNodes=new ArrayList<>();findLaps(lapData,lapNodes);List<Map<String,String>> laps=new ArrayList<>();Set<String> keys=new LinkedHashSet<>();List<Series> series=new ArrayList<>();int index=0;
        for(JsonNode node:lapNodes){if(laps.size()>=500)break;Map<String,String> row=new LinkedHashMap<>();node.properties().forEach(entry->{row.put(entry.getKey(),entry.getValue().isValueNode()?entry.getValue().asText():entry.getValue().toString());keys.add(entry.getKey());});laps.add(row);String lap=node.path("lapIndex").asText(String.valueOf(++index));series.add(new Series("第"+lap+"圈",number(node.path("avgHr"),1,300),number(node.path("avgPace"),0.001,1000000)));}
        // Without field-specific verified scale metadata, do not turn numeric lap pace into seconds/km.
        String paceUnit="原始值";
        List<String> urls=new ArrayList<>();var matcher=Pattern.compile("https://[^\\s<>\"\\\\]+").matcher(decode(raw.path("queryActivityFitFileDownloadUrls").path("result")).toString().replace("\\n","\n"));while(matcher.find()){String url=matcher.group();if(!urls.contains(url))urls.add(url);}
        return new View(status,at,List.copyOf(fields),keys.stream().limit(64).map(key->new Column(key,label(key))).toList(),List.copyOf(laps),List.copyOf(series),paceUnit,List.copyOf(urls),raw,summary(raw),false);
    }
    private void findLaps(JsonNode node,List<JsonNode> result){if(node.isObject()){node.properties().forEach(entry->{if(entry.getKey().equals("laps")&&entry.getValue().isArray())entry.getValue().forEach(result::add);else findLaps(entry.getValue(),result);});}else if(node.isArray())node.forEach(child->findLaps(child,result));}
    private void flatten(JsonNode node,String path,List<Field> fields){if(fields.size()>=500||node.isMissingNode()||node.isNull())return;if(node.isObject()){node.properties().forEach(entry->flatten(entry.getValue(),path+"."+entry.getKey(),fields));}else if(node.isArray()){int index=0;for(JsonNode child:node)flatten(child,path+"["+(index++)+"]",fields);}else if(node.isTextual()&&node.asText().contains("\n")){int index=0;for(String line:node.asText().split("\\R|\\s*\\|\\s*")){if(line.isBlank())continue;int colon=line.indexOf(':');String key=colon>0?line.substring(0,colon).trim():"说明";fields.add(new Field(path+"."+(index++),label(key),colon>0?line.substring(colon+1).trim():line.trim(),category(key)));if(fields.size()>=500)break;}}else{String key=path.substring(path.lastIndexOf('.')+1);fields.add(new Field(path,label(key),node.asText(),category(key)));}}
    private Double number(JsonNode value,double min,double max){try{double number=Double.parseDouble(value.asText());return Double.isFinite(number)&&number>=min&&number<=max?number:null;}catch(Exception e){return null;}}
    private String label(String key){return Map.ofEntries(Map.entry("avgHr","平均心率 bpm"),Map.entry("maxHr","最大心率 bpm"),Map.entry("lapIndex","圈号"),Map.entry("distance","距离（原始值）"),Map.entry("time","时长（原始值）"),Map.entry("avgPace","平均配速（原始值）"),Map.entry("avgCadence","平均步频"),Map.entry("maxCadence","最大步频"),Map.entry("avgPower","平均功率"),Map.entry("elevGain","累计上升（原始值）"),Map.entry("totalDescent","累计下降（原始值）"),Map.entry("groundTime","触地时间（原始值）"),Map.entry("groundBalance","左右平衡（原始值）"),Map.entry("avgStrideLength","平均步幅（原始值）"),Map.entry("strideHeight","垂直振幅（原始值）"),Map.entry("Workout Time","运动时长"),Map.entry("Distance","距离"),Map.entry("Average Pace","平均配速"),Map.entry("Average Heart Rate","平均心率"),Map.entry("Calories","热量"),Map.entry("Total Time","总时长"),Map.entry("Moving Average Pace","移动平均配速"),Map.entry("Adjusted Pace","调整配速"),Map.entry("Best Kilometer","最快公里配速"),Map.entry("Average Cadence","平均步频"),Map.entry("Average Stride Length","平均步幅"),Map.entry("Average Power","平均功率"),Map.entry("Elevation Gain / Loss","累计爬升 / 下降"),Map.entry("Training Load","训练负荷"),Map.entry("Aerobic TE","有氧训练效果"),Map.entry("Anaerobic TE","无氧训练效果"),Map.entry("Training Focus","训练重点"),Map.entry("Performance","运动表现"),Map.entry("Max Heart Rate","最大心率"),Map.entry("VO2 Max","最大摄氧量"),Map.entry("VO2max","最大摄氧量")).getOrDefault(key,key);}
    private String category(String key){String text=key.toLowerCase(Locale.ROOT);if(text.contains("heart")||text.contains("hr"))return "心率";if(text.contains("pace")||text.contains("speed"))return "配速速度";if(text.contains("power"))return "功率";if(text.contains("cadence")||text.contains("stride")||text.contains("ground"))return "跑姿";if(text.contains("elev")||text.contains("ascent")||text.contains("descent"))return "海拔";return "基础及其他";}
    private Map<String,java.math.BigDecimal> summary(ObjectNode raw){var values=new LinkedHashMap<>(summaryMapper.summary(decode(raw.path("getActivityDetail").path("result"))));summaryMapper.lapSummary(decode(raw.path("queryActivityLapData").path("result"))).forEach(values::putIfAbsent);return Map.copyOf(values);}
    private void enrich(Long user,RunningActivity row,ObjectNode raw){
        JsonNode detail=decode(raw.path("getActivityDetail").path("result"));Map<String,java.math.BigDecimal> summary=summary(raw);
        UpdateWrapper<RunningActivity> update=new UpdateWrapper<RunningActivity>().eq("id",row.getId()).eq("user_id",user).eq("deleted",false).eq("version",row.getVersion());boolean changed=false;
        Map<String,String> columns=Map.ofEntries(Map.entry("distanceM","distance_m"),Map.entry("durationS","duration_s"),Map.entry("movingDurationS","moving_duration_s"),Map.entry("averageHeartRate","average_heart_rate"),Map.entry("maxHeartRate","max_heart_rate"),Map.entry("averageCadence","average_cadence"),Map.entry("totalAscent","total_ascent"),Map.entry("calories","calories"),Map.entry("vo2max","vo2max"),Map.entry("trainingLoadValue","training_load_value"));
        for(var entry:summary.entrySet()){
            String field=entry.getKey();if(!columns.containsKey(field))continue;
            Object previous=switch(field){case "distanceM"->row.getDistanceM();case "durationS"->row.getDurationS();case "movingDurationS"->row.getMovingDurationS();case "averageHeartRate"->row.getAverageHeartRate();case "maxHeartRate"->row.getMaxHeartRate();case "averageCadence"->row.getAverageCadence();case "totalAscent"->row.getTotalAscent();case "calories"->row.getCalories();case "vo2max"->row.getVo2max();default->row.getTrainingLoadValue();};
            if(field.equals("movingDurationS")){var total=summary.getOrDefault("durationS",row.getDurationS()==null?null:java.math.BigDecimal.valueOf(row.getDurationS()));if(total!=null&&entry.getValue().compareTo(total)>0)continue;}
            if(previous!=null&&new java.math.BigDecimal(previous.toString()).compareTo(entry.getValue())==0)continue;
            update.set(columns.get(field),entry.getValue());changed=true;
        }
        var training=trainingMapper.training(detail);if(training!=null&&(!Objects.equals(training.code(),row.getTrainingCode())||!Objects.equals(training.kind(),row.getTrainingKind())||!Objects.equals(training.label(),row.getTrainingLabel())||!Objects.equals(training.english(),row.getTrainingLabelEn()))){update.set("training_code",training.code()).set("training_kind",training.kind()).set("training_label",training.label()).set("training_label_en",training.english());changed=true;}
        if(changed){update.set("updated_at",com.running.studio.device.service.DeviceService.now()).setSql("version=version+1");mapper.update(null,update);}
    }
    public void normalizeSaved(Long user,Long device){
        long after=0;
        while(true){var ids=repository.savedDetailIds(user,device,after);if(ids.isEmpty())return;
            for(Long id:ids){after=id;var saved=repository.detail(user,id);if(saved!=null&&saved.raw().path("getActivityDetail").path("status").asText().equals("AVAILABLE"))enrich(user,activities.owned(user,id),saved.raw());}
        }
    }
}
