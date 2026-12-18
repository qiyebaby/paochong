package com.running.studio.integration.coros;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Normalize only activity-level fields with known meaning and explicit distance/time units. */
@Component
public class CorosSummaryMapper {
    private final ObjectMapper json;
    public CorosSummaryMapper(ObjectMapper json) { this.json = json; }
    private static String key(String key) { return key.toLowerCase(Locale.ROOT).replace('₂','2').replaceAll("[^a-z0-9\\p{IsHan}]", ""); }
    private static final Pattern VALUE = Pattern.compile("^([0-9]+(?:\\.[0-9]+)?)\\s*(.*?)$");
    private static final Set<String> CONTAINERS = Set.of("data","result","summary","metrics","activity","activitydetail","details","activityinfo","sportrecord");
    public Map<String,BigDecimal> summary(JsonNode node) {
        Map<String,BigDecimal> result = new LinkedHashMap<>();
        read(node,result,0);
        if(result.containsKey("movingDurationS")&&result.containsKey("durationS")&&result.get("movingDurationS").compareTo(result.get("durationS"))>0)result.remove("movingDurationS");
        return Map.copyOf(result);
    }
    /** Only the official whole-activity group supplies this fallback; ordinary or custom laps are excluded. */
    public Map<String,BigDecimal> lapSummary(JsonNode node){
        Map<String,BigDecimal> result=new LinkedHashMap<>();
        if(node==null||!node.path("source").asText().equals("activityDetail"))return Map.of();
        for(JsonNode group:node.path("lapGroups")){
            if(!group.path("type").isIntegralNumber()||group.path("type").asInt()!=-1||!group.path("laps").isArray()||group.path("laps").size()!=1)continue;
            JsonNode lap=group.path("laps").get(0);
            for(String field:List.of("maxHr","avgHr","avgCadence"))if(lap.path(field).isNumber())field(field,lap.path(field).asText(),"",result);
        }
        return Map.copyOf(result);
    }
    private void read(JsonNode node,Map<String,BigDecimal> result,int depth) {
        if(node==null||node.isNull()||node.isMissingNode()||depth>8)return;
        if(node.isTextual()) {
            String text=node.asText();
            try { JsonNode decoded=json.readTree(text);if(decoded!=null&&!decoded.equals(node)){read(decoded,result,depth+1);return;} } catch(Exception ignored) { /* Plain MCP text is also supported. */ }
            for(String line:text.split("\\R|\\s*\\|\\s*")){var match=Pattern.compile("^\\s*([^:：]{1,80})[:：]\\s*(.+?)\\s*$").matcher(line);if(match.matches())field(match.group(1),match.group(2),"",result);}
        } else if(node.isObject()) {
            node.properties().forEach(entry->{
                String name=entry.getKey();JsonNode value=entry.getValue();
                if(value.isValueNode())field(name,value.asText(),"",result);
                else if(value.isObject()&&value.has("value"))field(name,value.path("value").asText(),value.path("unit").asText(""),result);
                else if(CONTAINERS.contains(key(name)))read(value,result,depth+1);
            });
            if(node.has("label")&&node.has("value"))field(node.path("label").asText(),node.path("value").asText(),node.path("unit").asText(""),result);
        } else if(node.isArray()) {
            // Text blocks are allowed; arrays of laps/samples are never whole-activity summaries.
            for(JsonNode item:node)if(item.isTextual())read(item,result,depth+1);
        }
    }
    private void field(String name,String text,String providedUnit,Map<String,BigDecimal> result) {
        String k=key(name),target=null;
        if(k.equals("elevationgainloss")){
            var pair=Pattern.compile("^\\s*([0-9]+(?:\\.[0-9]+)?)\\s*m\\s*/\\s*([0-9]+(?:\\.[0-9]+)?)\\s*m\\s*$").matcher(text);
            if(pair.matches()){put(result,"totalAscent",new BigDecimal(pair.group(1)),0,100000);put(result,"totalDescentM",new BigDecimal(pair.group(2)),0,100000);}return;
        }
        if(Set.of("averagepace","movingaveragepace","adjustedpace","bestkilometer").contains(k)){
            var pace=Pattern.compile("^\\s*([0-9]{1,3}):([0-5][0-9])\\s*/km\\s*$").matcher(text);
            if(pace.matches()){String field=switch(k){case "averagepace"->"deviceAveragePaceSeconds";case "movingaveragepace"->"movingAveragePaceSeconds";case "adjustedpace"->"adjustedPaceSeconds";default->"bestKilometerPaceSeconds";};put(result,field,BigDecimal.valueOf(Long.parseLong(pace.group(1))*60+Long.parseLong(pace.group(2))),1,60000);}return;
        }
        if(Set.of("averageheartrate","avghr","avghrvalue","avgheartrate","平均心率").contains(k))target="averageHeartRate";
        else if(Set.of("maxheartrate","maximumheartrate","maxhr","最大心率").contains(k))target="maxHeartRate";
        else if(Set.of("averagecadence","avgcadence","平均步频").contains(k))target="averageCadence";
        else if(Set.of("distance","distancem","distancekm","距离","运动距离").contains(k))target="distanceM";
        else if(Set.of("duration","durations","durationms","workouttime","elapsedtime","运动时长","计时时长").contains(k))target="durationS";
        else if(Set.of("movingtime","movingduration","movingdurations","movingdurationms","移动时长").contains(k))target="movingDurationS";
        else if(Set.of("elevationgain","totalascent","totalascentm","ascent","累计爬升","累计上升").contains(k))target="totalAscent";
        else if(Set.of("calories","calorieskcal","热量","卡路里").contains(k))target="calories";
        else if(Set.of("vo2max","vo2maxvalue","最大摄氧量").contains(k))target="vo2max";
        else if(Set.of("trainingload","trainingloadvalue","训练负荷").contains(k))target="trainingLoadValue";
        else if(Set.of("averagestridelength","averagestridelengthm").contains(k))target="averageStrideLengthM";
        else if(Set.of("averagepower","averagepowerw").contains(k))target="averagePowerW";
        else if(k.equals("aerobicte"))target="aerobicTrainingEffect";
        else if(k.equals("anaerobicte"))target="anaerobicTrainingEffect";
        if(target==null)return;
        try {
            if(target.endsWith("DurationS")||target.equals("durationS")){
                if(text.trim().matches("\\d{1,3}:[0-5]\\d(?::[0-5]\\d)?")){long seconds=0;for(String part:text.trim().split(":"))seconds=seconds*60+Long.parseLong(part);put(result,target,BigDecimal.valueOf(seconds),1,604800);return;}
            }
            var match=VALUE.matcher(text.trim());if(!match.matches())return;
            BigDecimal number=new BigDecimal(match.group(1));String unit=(providedUnit.isBlank()?match.group(2):providedUnit).trim().toLowerCase(Locale.ROOT);
            switch(target){
                case "distanceM" -> {if(k.equals("distancekm")||unit.equals("km"))number=number.multiply(BigDecimal.valueOf(1000));else if(!k.equals("distancem")&&!unit.equals("m"))return;put(result,target,number,0,10000000);}
                case "durationS","movingDurationS" -> {if(k.endsWith("ms")||unit.equals("ms"))number=number.divide(BigDecimal.valueOf(1000));else if(unit.equals("min")||unit.equals("minutes"))number=number.multiply(BigDecimal.valueOf(60));else if(!k.endsWith("s")&&!Set.of("s","sec","seconds").contains(unit))return;put(result,target,number.setScale(0,RoundingMode.HALF_UP),1,604800);}
                case "totalAscent" -> {if(unit.equals("km"))number=number.multiply(BigDecimal.valueOf(1000));else if(!k.equals("totalascentm")&&!unit.equals("m"))return;put(result,target,number,0,100000);}
                case "calories" -> {if(!k.equals("calorieskcal")&&!unit.equals("kcal"))return;put(result,target,number,0,100000);}
                case "averageHeartRate","maxHeartRate" -> {if(!unit.isBlank()&&!unit.equals("bpm"))return;put(result,target,number.setScale(0,RoundingMode.HALF_UP),1,300);}
                case "averageCadence" -> {if(!unit.isBlank()&&!Set.of("spm","steps/min","rpm").contains(unit))return;put(result,target,number.setScale(0,RoundingMode.HALF_UP),1,300);}
                case "vo2max" -> {if(!unit.isBlank()&&!Set.of("ml/kg/min","ml/kg·min","ml/kg/minute").contains(unit))return;put(result,target,number,1,100);}
                case "trainingLoadValue" -> {if(!unit.isBlank())return;put(result,target,number,0,100000);}
                case "averageStrideLengthM" -> {if(!k.endsWith("m")&&!unit.equals("m"))return;put(result,target,number,0,10);}
                case "averagePowerW" -> {if(!k.endsWith("w")&&!unit.equals("w"))return;put(result,target,number,0,10000);}
                case "aerobicTrainingEffect","anaerobicTrainingEffect" -> {if(!unit.isBlank())return;put(result,target,number,0,5);}
                default -> { }
            }
        }catch(NumberFormatException|ArithmeticException ignored){ /* Preserve the raw field; never fabricate a replacement. */ }
    }
    private void put(Map<String,BigDecimal> result,String key,BigDecimal value,long min,long max){if(value.compareTo(BigDecimal.valueOf(min))>=0&&value.compareTo(BigDecimal.valueOf(max))<=0)result.put(key,value);}
}
