package com.running.studio.integration.coros;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import java.util.*;

/** Normalize only explicitly supplied whole-activity training fields; never infer from pace/distance/name. */
@Component
public class CorosTrainingMapper {
    public record Training(String code,String kind,String label,String english) {}
    private final ObjectMapper json;
    private static final Set<String> CONTAINERS=Set.of("data","result","summary","metrics","activity","activitydetail","details","activityinfo","sportrecord","structuredcontent","content");
    public CorosTrainingMapper(ObjectMapper json){this.json=json;}
    public Training training(JsonNode node){Map<String,String> fields=new LinkedHashMap<>();read(node,fields,0);String type=fields.get("TYPE"),focus=fields.get("FOCUS");return type!=null?map(type,"type"):focus!=null?map(focus,"focus"):null;}
    private String key(String value){return value.toLowerCase(Locale.ROOT).replace('₂','2').replaceAll("[^a-z0-9\\p{IsHan}]","");}
    private void field(String name,String value,Map<String,String> fields){String key=key(name),kind=Set.of("trainingtype","workouttype","runtype","训练类型","跑步类型").contains(key)?"TYPE":Set.of("trainingfocus","训练重点","训练目标").contains(key)?"FOCUS":null;if(kind==null)return;String text=value.trim();if(text.isBlank()||text.length()>80||text.matches("[0-9]+")||text.matches("(?i)unknown|none|null|n/a|running|run|outdoor.?run|indoor.?run|未知|未标注"))return;fields.put(kind,text);}
    private void read(JsonNode node,Map<String,String> fields,int depth){if(node==null||node.isNull()||node.isMissingNode()||depth>8)return;
        if(node.isTextual()){String text=node.asText();try{JsonNode decoded=json.readTree(text);if(decoded!=null&&!decoded.equals(node)){read(decoded,fields,depth+1);return;}}catch(Exception ignored){}
            for(String line:text.split("\\R|\\s*\\|\\s*")){var match=java.util.regex.Pattern.compile("^\\s*([^:：]{1,80})[:：]\\s*(.+?)\\s*$").matcher(line);if(match.matches())field(match.group(1),match.group(2),fields);}
        }else if(node.isObject()){node.properties().forEach(entry->{var value=entry.getValue();if(value.isValueNode()){field(entry.getKey(),value.asText(),fields);if(entry.getKey().equals("text")&&node.path("type").asText().equals("text"))read(value,fields,depth+1);}else if(CONTAINERS.contains(key(entry.getKey())))read(value,fields,depth+1);else if(value.isObject()&&(value.has("value")||value.has("name")||value.has("label")))field(entry.getKey(),value.path(value.has("name")?"name":value.has("value")?"value":"label").asText(),fields);});if(node.has("label")&&node.has("value"))field(node.path("label").asText(),node.path("value").asText(),fields);
        }else if(node.isArray())for(JsonNode item:node)read(item,fields,depth+1);
    }
    private Training map(String value,String kind){String normalized=key(value);return switch(normalized){
        case "base","aerobicbase","基础","基础跑"->new Training("BASE",kind,"基础","Base");
        case "recovery","recoveryrun","恢复","恢复跑"->new Training("RECOVERY",kind,"恢复","Recovery");
        case "easy","easyrun","放松","放松跑","轻松跑"->new Training("EASY",kind,"放松跑","Easy");
        case "tempo","temporun","节奏","节奏跑"->new Training("TEMPO",kind,"节奏跑","Tempo");
        case "threshold","thresholdrun","乳酸阈值","阈值跑"->new Training("THRESHOLD",kind,"乳酸阈值","Threshold");
        case "longrun","longslowdistance","lsd","lds","长距离跑","长距离慢跑"->new Training("LONG",kind,"长距离跑","LSD");
        case "interval","intervals","intervalrun","间歇跑"->new Training("INTERVAL",kind,"间歇跑","Intervals");
        case "vo2max","最大摄氧量训练"->new Training("VO2MAX",kind,"最大摄氧量训练","VO₂max");
        case "aerobicendurance","有氧耐力"->new Training("AEROBIC_ENDURANCE",kind,"有氧耐力","Aerobic Endurance");
        case "aerobicpower","有氧能力"->new Training("AEROBIC_POWER",kind,"有氧能力","Aerobic Power");
        case "anaerobicendurance","无氧耐力"->new Training("ANAEROBIC_ENDURANCE",kind,"无氧耐力","Anaerobic Endurance");
        case "anaerobicpower","无氧能力"->new Training("ANAEROBIC_POWER",kind,"无氧能力","Anaerobic Power");
        case "speed","速度"->new Training("SPEED",kind,"速度","Speed");
        case "race","比赛跑"->new Training("RACE",kind,"比赛跑","Race");
        case "progression","progressionrun","渐进跑"->new Training("PROGRESSION",kind,"渐进跑","Progression");
        case "fartlek","法特莱克"->new Training("FARTLEK",kind,"法特莱克","Fartlek");
        default->new Training("UNKNOWN",kind,value,null);
    };}
}
