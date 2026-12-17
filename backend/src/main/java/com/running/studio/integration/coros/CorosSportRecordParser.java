package com.running.studio.integration.coros;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** The text layout was verified against the user's actual querySportRecords snapshot.
 * No Open API field/type assumptions are used. Unknown layouts are rejected explicitly. */
@Component
public class CorosSportRecordParser {
    public record Issue(int row,String message) {}
    public record Parsed(int total,List<CorosActivityWriter.Draft> records,List<Issue> issues) {}
    private static final Pattern HEADER=Pattern.compile("Sport Records[^\\n]*\\((\\d+) records?\\)");
    private static final Pattern ROW=Pattern.compile("(?m)^\\d+\\. ([^\\n]+?) [—–] (\\d{4}-\\d{2}-\\d{2})\\s*$");
    private static final Pattern ID=Pattern.compile("LabelId:\\s*([^\\s|]+)\\s*\\|\\s*SportType:\\s*([0-9]+)");
    private static final Pattern TIME=Pattern.compile("startTimestamp=([0-9]+)\\s*\\|\\s*endTimestamp=([0-9]+)");
    private static final Pattern METRICS=Pattern.compile("Duration:\\s*(\\d+(?::[0-5]\\d){1,2})\\s*\\|\\s*Distance:\\s*([0-9]+(?:\\.[0-9]+)?) km");
    private final ObjectMapper json;
    public CorosSportRecordParser(ObjectMapper json){this.json=json;}
    public Parsed parse(String response){
        try{
            JsonNode result=json.readTree(response);
            if(result.path("isError").asBoolean(false))return unsupported("MCP返回错误，不能导入");
            List<String> blocks=new ArrayList<>();
            if(!result.path("content").isArray())return unsupported("原始结果不是已核实的MCP content格式");
            for(JsonNode content:result.path("content"))if("text".equals(content.path("type").asText()))blocks.add(decode(content.path("text").asText()));
            String text=String.join("\n",blocks).replace("\r\n","\n");
            String empty=text.strip().replaceAll("[.!。]+$","").toLowerCase(java.util.Locale.ROOT);
            if(java.util.Set.of("no sport records found","no sport records","no records found","no matching sport records","无运动记录","没有找到运动记录").contains(empty))return new Parsed(0,List.of(),List.of());
            var noRecords=Pattern.compile("^no sport records found from (\\d{4}-\\d{2}-\\d{2}) to (\\d{4}-\\d{2}-\\d{2})$").matcher(empty);
            if(noRecords.matches()){var from=java.time.LocalDate.parse(noRecords.group(1));var to=java.time.LocalDate.parse(noRecords.group(2));if(!from.isAfter(to))return new Parsed(0,List.of(),List.of());}
            var header=HEADER.matcher(text);if(!header.find())return unsupported("未识别运动列表标题，需要核实新的返回格式");
            int total=Integer.parseInt(header.group(1));if(total>1000)return unsupported("单份快照记录过多，请缩小读取范围");
            var matcher=ROW.matcher(text);List<Integer> starts=new ArrayList<>(),ends=new ArrayList<>();List<String> names=new ArrayList<>(),dates=new ArrayList<>();
            while(matcher.find()){starts.add(matcher.start());ends.add(matcher.end());names.add(matcher.group(1));dates.add(matcher.group(2));}
            if(starts.size()!=total)return unsupported("标题数量与记录块不一致，不能将不完整文本导入");
            List<CorosActivityWriter.Draft> records=new ArrayList<>();List<Issue> issues=new ArrayList<>();
            for(int row=0;row<starts.size();row++){
                String body=text.substring(ends.get(row),row+1<starts.size()?starts.get(row+1):text.length());
                try{var id=ID.matcher(body);var time=TIME.matcher(body);var metrics=METRICS.matcher(body);
                    if(!id.find()||!time.find())throw new IllegalArgumentException("缺少真实LabelId或开始时间，原始数据已保留");
                    int nativeType=Integer.parseInt(id.group(2));if(nativeType<=0)throw new IllegalArgumentException("运动类型代码无效");
                    String type=switch(names.get(row)){case "Outdoor Run","Track Run"->"OUTDOOR_RUN";case "Indoor Run"->"INDOOR_RUN";case "Trail Run"->"TRAIL_RUN";case "Outdoor Bike","Indoor Bike","Cycling"->"CYCLING";case "Pool Swim","Open Water Swim","Swimming"->"SWIMMING";case "Walking","Hiking"->"WALKING";case "Strength"->"STRENGTH";default->nativeType==100?"OUTDOOR_RUN":"OTHER";};
                    long start=Long.parseLong(time.group(1)),end=Long.parseLong(time.group(2));
                    if(start<=0||end<start)throw new IllegalArgumentException("运动时间窗口无效");
                    Integer duration=null;BigDecimal distance=null;
                    if(metrics.find()){duration=duration(metrics.group(1));distance=new BigDecimal(metrics.group(2)).multiply(BigDecimal.valueOf(1000));}
                    else{var clock=Pattern.compile("Duration:\\s*(\\d+(?::[0-5]\\d){1,2})").matcher(body);if(clock.find())duration=duration(clock.group(1));var length=Pattern.compile("Distance:\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(km|m)\\b").matcher(body);if(length.find())distance=new BigDecimal(length.group(1)).multiply(BigDecimal.valueOf(length.group(2).equals("km")?1000:1));}
                    if(duration!=null&&duration>end-start+2)throw new IllegalArgumentException("记录时长与时间窗口差异较大，需后台校验");
                    Integer heartRate=integer(body,"Avg HR:\\s*([0-9]+) bpm");BigDecimal calories=decimal(body,"Calories:\\s*([0-9]+(?:\\.[0-9]+)?) kcal");
                    if(heartRate!=null&&(heartRate<1||heartRate>300))throw new IllegalArgumentException("平均心率值无效");
                    String name=switch(type){case "OUTDOOR_RUN"->"户外跑";case "INDOOR_RUN"->"室内跑";case "TRAIL_RUN"->"越野跑";case "CYCLING"->"骑行";case "SWIMMING"->"游泳";case "WALKING"->"步行";case "STRENGTH"->"力量训练";default->names.get(row);};
                    records.add(new CorosActivityWriter.Draft(id.group(1),type,name+" · "+dates.get(row),Instant.ofEpochSecond(start),distance,duration,heartRate,null,null,null,calories,nativeType));
                }catch(Exception exception){issues.add(new Issue(row+1,exception instanceof IllegalArgumentException?exception.getMessage():"记录字段无法解析"));}
            }
            return new Parsed(total,List.copyOf(records),List.copyOf(issues));
        }catch(Exception exception){return unsupported("原始快照无法解析，请保留内容后核实格式");}
    }
    private String decode(String text)throws Exception{for(int count=0;count<3&&text.stripLeading().startsWith("\"");count++){JsonNode decoded=json.readTree(text);if(!decoded.isTextual())break;text=decoded.asText();}return text;}
    private Parsed unsupported(String message){return new Parsed(0,List.of(),List.of(new Issue(0,message)));}
    private int duration(String text){long value=0;for(String part:text.split(":"))value=Math.addExact(Math.multiplyExact(value,60),Long.parseLong(part));return Math.toIntExact(value);}
    private Integer integer(String text,String regex){var matcher=Pattern.compile(regex).matcher(text);return matcher.find()?Integer.valueOf(matcher.group(1)):null;}
    private BigDecimal decimal(String text,String regex){var matcher=Pattern.compile(regex).matcher(text);return matcher.find()?new BigDecimal(matcher.group(1)):null;}
}
