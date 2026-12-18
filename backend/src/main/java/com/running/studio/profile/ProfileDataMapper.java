package com.running.studio.profile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import java.math.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.*;

/** Accept explicit profile fields and units from official data, without guessing scales. */
@Component
public class ProfileDataMapper {
    public record Data(String nickname,String avatar,Integer age,LocalDate birthday,BigDecimal weightKg,String signature,Integer maxHeartRate,Integer restingHeartRate) {public Data(String n,String a,Integer age,LocalDate b,BigDecimal w,String sig){this(n,a,age,b,w,sig,null,null);}}
    private final ObjectMapper json;
    public ProfileDataMapper(ObjectMapper json){this.json=json;}
    public String gender(JsonNode node){Map<String,String> fields=new LinkedHashMap<>();read(node,fields,0);String value=text(fields,32,"gender","sex","性别");if(value==null)return null;return switch(value.trim().toLowerCase(Locale.ROOT)){case "female","f","女","女性"->"FEMALE";case "male","m","男","男性"->"MALE";default->null;};}
    private String key(String value){return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\p{IsHan}]","");}
    private void read(JsonNode node,Map<String,String> fields,int depth){if(node==null||node.isNull()||depth>10)return;if(node.isTextual()){String text=node.asText();try{var value=json.readTree(text);if(value!=null&&!value.equals(node)){read(value,fields,depth+1);return;}}catch(Exception ignored){}for(String line:text.split("\\R|\\s*\\|\\s*")){var match=Pattern.compile("^\\s*([^:：]{1,80})[:：]\\s*(.+?)\\s*$").matcher(line);if(match.matches())fields.putIfAbsent(key(match.group(1)),match.group(2));}}
        else if(node.isArray())node.forEach(item->read(item,fields,depth+1));else if(node.isObject()){node.properties().forEach(entry->{var value=entry.getValue();String name=key(entry.getKey());if(name.equals("text")&&node.path("type").asText().equals("text"))read(value,fields,depth+1);else if(Set.of("data","result","profile","user","userinfo","basicinfo","structuredcontent","content").contains(name))read(value,fields,depth+1);else if(value.isValueNode())fields.putIfAbsent(name,value.asText());else if(value.isObject()&&value.has("value"))fields.putIfAbsent(name,value.path("value").asText()+" "+value.path("unit").asText(""));});if(node.has("label")&&node.has("value"))fields.putIfAbsent(key(node.path("label").asText()),node.path("value").asText()+" "+node.path("unit").asText(""));}}
    private String text(Map<String,String> fields,int limit,String... names){for(String name:names){String value=fields.get(name);if(value!=null){value=value.trim();if(!value.isBlank()&&value.length()<=limit&&!value.matches("(?i)unknown|null|none|n/a|未知")&&!value.chars().anyMatch(Character::isISOControl))return value;}}return null;}
    private Integer hr(Map<String,String> fields,int min,int max,String... names){String value=text(fields,16,names);if(value==null)return null;var match=Pattern.compile("^(\\d{2,3})(?:\\s*(?:bpm)?)?$",Pattern.CASE_INSENSITIVE).matcher(value.trim());if(!match.matches())return null;int n=Integer.parseInt(match.group(1));return n>=min&&n<=max?n:null;}
    public Data map(JsonNode node){Map<String,String> fields=new LinkedHashMap<>();read(node,fields,0);String nickname=text(fields,100,"nickname","displayname","昵称"),avatar=text(fields,2000,"avatarurl","avatar","profilepicture","头像"),signature=text(fields,200,"signature","bio","个性签名");if(avatar!=null&&!UserProfileService.validRemoteAvatar(avatar))avatar=null;
        Integer age=null;String years=text(fields,12,"age","年龄");if(years!=null){var match=Pattern.compile("^(\\d{1,3})(?:\\s*(?:岁|years?))?$",Pattern.CASE_INSENSITIVE).matcher(years);if(match.matches()){int number=Integer.parseInt(match.group(1));if(number>=1&&number<=120)age=number;}}
        LocalDate birthday=null;String date=text(fields,32,"birthday","birthdate","dateofbirth","生日","出生日期");if(date!=null)try{birthday=LocalDate.parse(date,date.matches("\\d{8}")?DateTimeFormatter.BASIC_ISO_DATE:DateTimeFormatter.ISO_LOCAL_DATE);LocalDate today=LocalDate.now(ZoneId.of("Asia/Shanghai"));if(birthday.isAfter(today)||birthday.isBefore(today.minusYears(121)))birthday=null;}catch(Exception ignored){}
        BigDecimal weight=null;for(String name:List.of("weightkg","bodyweightkg","体重kg","weight","bodyweight","体重")){String value=fields.get(name);if(value==null)continue;var match=Pattern.compile("^(\\d+(?:\\.\\d+)?)\\s*(kg|公斤|千克|lb|lbs|磅)?$",Pattern.CASE_INSENSITIVE).matcher(value.trim());if(!match.matches()||match.group(2)==null&&!name.endsWith("kg"))continue;BigDecimal number=new BigDecimal(match.group(1));if(match.group(2)!=null&&Set.of("lb","lbs","磅").contains(match.group(2).toLowerCase(Locale.ROOT)))number=number.multiply(new BigDecimal("0.45359237"));if(number.compareTo(BigDecimal.valueOf(20))>=0&&number.compareTo(BigDecimal.valueOf(500))<=0){weight=number.setScale(2,RoundingMode.HALF_UP);break;}}
        return new Data(nickname,avatar,age,birthday,weight,signature,hr(fields,120,230,"maxheartrate","maximumheartrate","hrmax","最大心率"),hr(fields,30,120,"restingheartrate","restheartrate","静息心率"));
    }
}
