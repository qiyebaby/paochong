package com.running.studio.profile;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.net.URI;
import java.time.*;
import java.util.*;
import javax.imageio.ImageIO;

@Service
public class UserProfileService {
    public record Write(@Size(max=100) String nickname,@Size(max=400000) String avatar,@Min(1) @Max(120) Integer age,
                        @DecimalMin("20") @DecimalMax("500") BigDecimal weightKg,@Size(max=200) String signature,@Min(120) @Max(230) Integer maxHeartRate,@Min(30) @Max(120) Integer restingHeartRate,@NotNull @Min(0) Integer version,
                        @Size(max=7) List<@Pattern(regexp="nickname|avatar|age|weightKg|signature|maxHeartRate|restingHeartRate") String> fields) {public Write(String n,String a,Integer age,BigDecimal w,String sig,Integer v,List<String> f){this(n,a,age,w,sig,null,null,v,f);}}
    public record View(String userId,String nickname,String avatar,Integer age,BigDecimal weightKg,String signature,Integer maxHeartRate,Integer restingHeartRate,int version,
                       List<String> missingFields,Map<String,String> sources,boolean syncing,String gender) {}
    private record Row(String avatar,Integer age,LocalDate birthday,BigDecimal weight,String signature,Integer maxHeartRate,Integer restingHeartRate,Set<String> manual,Map<String,String> sources,int version) {}
    private final JdbcTemplate jdbc;private final ObjectMapper json;private final Clock clock;
    private static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    @Autowired public UserProfileService(JdbcTemplate jdbc,ObjectMapper json){this(jdbc,json,Clock.systemUTC());}
    public UserProfileService(JdbcTemplate jdbc,ObjectMapper json,Clock clock){this.jdbc=jdbc;this.json=json;this.clock=clock;}
    private Map<String,Object> owner(Long user){var rows=jdbc.queryForList("SELECT username,nickname,role,enabled FROM sys_user WHERE id=?",user);if(rows.isEmpty()||!Boolean.TRUE.equals(rows.get(0).get("enabled")))throw new ApiException(403,"账号当前不可用");return rows.get(0);}
    private void ensure(Long user){owner(user);try{jdbc.update("INSERT INTO user_profile(user_id) SELECT ? WHERE NOT EXISTS(SELECT 1 FROM user_profile WHERE user_id=?)",user,user);}catch(org.springframework.dao.DuplicateKeyException ignored){}}
    private <T>T decode(String value,TypeReference<T> type){try{return json.readValue(value,type);}catch(Exception e){throw new ApiException(503,"个人资料暂时无法读取");}}
    private Row row(Long user){ensure(user);return jdbc.queryForObject("SELECT * FROM user_profile WHERE user_id=?",(r,i)->new Row(r.getString("avatar"),(Integer)r.getObject("age"),r.getDate("birth_date")==null?null:r.getDate("birth_date").toLocalDate(),r.getBigDecimal("weight_kg"),r.getString("signature"),(Integer)r.getObject("max_heart_rate"),(Integer)r.getObject("resting_heart_rate"),decode(r.getString("manual_fields"),new TypeReference<Set<String>>(){}),decode(r.getString("sources_json"),new TypeReference<Map<String,String>>(){}),r.getInt("version")),user);}
    private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new ApiException(500,"无法保存个人资料");}}
    private boolean defaultNickname(Map<String,Object> account){String value=Objects.toString(account.get("nickname"),"").trim();return value.isBlank()||Set.of("跑虫","本地跑者").contains(value)||value.equals(account.get("username"));}
    public View get(Long user){var account=owner(user);var row=row(user);String nickname=defaultNickname(account)?"跑虫":account.get("nickname").toString();Integer age=row.age();if(age==null&&row.birthday()!=null){int years=Period.between(row.birthday(),LocalDate.now(clock.withZone(ZONE))).getYears();if(years>=1&&years<=120)age=years;}
        List<String> missing=new ArrayList<>();if(defaultNickname(account)&&!row.manual().contains("nickname")&&!row.sources().containsKey("nickname"))missing.add("nickname");if(age==null)missing.add("age");if(row.weight()==null)missing.add("weightKg");if(row.maxHeartRate()==null)missing.add("maxHeartRate");if(row.restingHeartRate()==null)missing.add("restingHeartRate");
        boolean syncing=jdbc.queryForObject("SELECT COUNT(*) FROM user_profile_sync WHERE user_id=? AND status='IN_PROGRESS' AND next_attempt_at>CURRENT_TIMESTAMP",Integer.class,user)>0;
        return new View(user.toString(),nickname,row.avatar(),age,row.weight(),row.signature(),row.maxHeartRate(),row.restingHeartRate(),row.version(),List.copyOf(missing),Map.copyOf(row.sources()),syncing,gender(user));
    }
    private String gender(Long user){var values=jdbc.query("SELECT response_json FROM coros_data_snapshot WHERE user_id=? AND tool_name='queryUserInfo' ORDER BY captured_at DESC LIMIT 10",(row,index)->row.getString(1),user);var mapper=new ProfileDataMapper(json);for(String value:values)try{String gender=mapper.gender(json.readTree(value));if(gender!=null)return gender;}catch(Exception ignored){}return null;}
    public static boolean validRemoteAvatar(String value){try{var uri=URI.create(value);return value.length()<=2000&&"https".equalsIgnoreCase(uri.getScheme())&&uri.getHost()!=null&&uri.getUserInfo()==null;}catch(Exception e){return false;}}
    private String avatar(String value){if(value==null||value.isBlank())return null;if(validRemoteAvatar(value))return value;var matcher=java.util.regex.Pattern.compile("^data:image/(png|jpeg);base64,([A-Za-z0-9+/=]+)$").matcher(value);if(!matcher.matches())throw new ApiException(400,"头像请使用PNG或JPEG图片");
        try{byte[] bytes=Base64.getDecoder().decode(matcher.group(2));if(bytes.length>300000)throw new IllegalArgumentException();try(var input=ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(bytes))){var readers=ImageIO.getImageReaders(input);if(!readers.hasNext())throw new IllegalArgumentException();var reader=readers.next();try{reader.setInput(input);if(reader.getWidth(0)>1024||reader.getHeight(0)>1024||reader.read(0)==null)throw new IllegalArgumentException();}finally{reader.dispose();}}return value;}catch(Exception e){throw new ApiException(400,"头像图片无效或过大，请重新选择");}
    }
    private String clean(String value,int limit){if(value==null||value.isBlank())return null;String text=value.trim();if(text.length()>limit||text.chars().anyMatch(Character::isISOControl))throw new ApiException(400,"个人信息格式不正确");return text;}
    @Transactional public View save(Long user,Write input){var current=row(user);if(input.version()==null||input.version()!=current.version())throw new ApiException(409,"个人资料已更新，请刷新后重试");Set<String> selected=input.fields()==null?Set.of("nickname","avatar","age","weightKg","signature","maxHeartRate","restingHeartRate"):new HashSet<>(input.fields());if(!Set.of("nickname","avatar","age","weightKg","signature","maxHeartRate","restingHeartRate").containsAll(selected))throw new ApiException(400,"个人信息字段不正确");String nickname=selected.contains("nickname")?clean(input.nickname(),100):Objects.toString(owner(user).get("nickname"),"跑虫");if(nickname==null)nickname="跑虫";String image=selected.contains("avatar")?avatar(input.avatar()):current.avatar(),signature=selected.contains("signature")?clean(input.signature(),200):current.signature();Integer age=selected.contains("age")?input.age():current.age();BigDecimal weight=selected.contains("weightKg")?input.weightKg():current.weight();LocalDate birthday=selected.contains("age")?null:current.birthday();Integer maxHr=selected.contains("maxHeartRate")?input.maxHeartRate():current.maxHeartRate();Integer restHr=selected.contains("restingHeartRate")?input.restingHeartRate():current.restingHeartRate();if(age!=null&&(age<1||age>120)||weight!=null&&(weight.compareTo(BigDecimal.valueOf(20))<0||weight.compareTo(BigDecimal.valueOf(500))>0))throw new ApiException(400,"请检查年龄和体重范围");
        Set<String> manual=new HashSet<>(current.manual());manual.addAll(selected);Map<String,String> sources=new HashMap<>(current.sources());selected.forEach(field->sources.put(field,"USER"));
        int changed=jdbc.update("UPDATE user_profile SET avatar=?,age=?,birth_date=?,weight_kg=?,signature=?,max_heart_rate=?,resting_heart_rate=?,manual_fields=?,sources_json=?,version=version+1,updated_at=CURRENT_TIMESTAMP WHERE user_id=? AND version=?",image,age,birthday,weight,signature,maxHr,restHr,encode(manual),encode(sources),user,input.version());if(changed!=1)throw new ApiException(409,"个人资料已更新，请刷新后重试");if(selected.contains("nickname"))jdbc.update("UPDATE sys_user SET nickname=? WHERE id=?",nickname,user);return get(user);
    }
    /** Fill empty fields only; even manually cleared fields remain the user's choice. */
    @Transactional public void applyDevice(Long user,ProfileDataMapper.Data data){var account=owner(user);var current=row(user);String image=current.avatar(),signature=current.signature();Integer age=current.age();LocalDate birthday=current.birthday();BigDecimal weight=current.weight();String nickname=Objects.toString(account.get("nickname"),"跑虫");Map<String,String> sources=new HashMap<>(current.sources());boolean changed=false;
        if(!current.manual().contains("nickname")&&defaultNickname(account)&&data.nickname()!=null&&!data.nickname().equals(nickname)){nickname=clean(data.nickname(),100);sources.put("nickname","COROS");changed=true;}
        if(!current.manual().contains("avatar")&&image==null&&data.avatar()!=null&&validRemoteAvatar(data.avatar())){image=data.avatar();sources.put("avatar","COROS");changed=true;}
        if(!current.manual().contains("age")&&age==null&&birthday==null&&(data.age()!=null||data.birthday()!=null)){age=data.age();birthday=data.birthday();sources.put("age","COROS");changed=true;}
        if(!current.manual().contains("weightKg")&&weight==null&&data.weightKg()!=null){weight=data.weightKg();sources.put("weightKg","COROS");changed=true;}
        if(!current.manual().contains("signature")&&signature==null&&data.signature()!=null){signature=clean(data.signature(),200);sources.put("signature","COROS");changed=true;}
        Integer maxHr=current.maxHeartRate(),restHr=current.restingHeartRate();
        if(!current.manual().contains("maxHeartRate")&&maxHr==null&&data.maxHeartRate()!=null){maxHr=data.maxHeartRate();sources.put("maxHeartRate","COROS");changed=true;}
        if(!current.manual().contains("restingHeartRate")&&restHr==null&&data.restingHeartRate()!=null){restHr=data.restingHeartRate();sources.put("restingHeartRate","COROS");changed=true;}
        if(changed&&jdbc.update("UPDATE user_profile SET avatar=?,age=?,birth_date=?,weight_kg=?,signature=?,max_heart_rate=?,resting_heart_rate=?,sources_json=?,version=version+1,updated_at=CURRENT_TIMESTAMP WHERE user_id=? AND version=?",image,age,birthday,weight,signature,maxHr,restHr,encode(sources),user,current.version())==1&&!nickname.equals(account.get("nickname")))jdbc.update("UPDATE sys_user SET nickname=? WHERE id=?",nickname,user);
    }
    public boolean claimReminder(Long user){if(!owner(user).get("role").equals("USER")||get(user).missingFields().stream().noneMatch(field->Set.of("weightKg","maxHeartRate","restingHeartRate").contains(field)))return false;LocalDate today=LocalDate.now(clock.withZone(ZONE));return jdbc.update("UPDATE user_profile SET last_prompt_date=? WHERE user_id=? AND (last_prompt_date IS NULL OR last_prompt_date<=?)",today,user,today.minusDays(7))==1;}
}
