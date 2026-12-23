package com.running.studio.admin.settings;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import com.running.studio.security.CredentialCipher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Settings are stored in the existing settings table; credentials are encrypted at rest. */
@Service
public class MapSettingsService {
    public record Saved(boolean enabled,String keyCiphertext,String securityCiphertext,long revision,Instant updatedAt) {}
    public record View(boolean enabled,boolean configured,String keyMasked,boolean securityConfigured,long revision,Instant updatedAt) {}
    public record Runtime(String provider,boolean enabled,String apiKey,String serviceHost,long revision,String message,String displayMode,String detailDisplayMode,boolean autoDownloadEnabled,int dailyDownloadLimit) {}
    public record Display(String mode,long revision,Instant updatedAt) {}
    public record Downloads(boolean autoEnabled,int dailyLimit,long revision,Instant updatedAt) {}
    public record Credentials(String key,String security) {}
    private static final String SETTING="maps.amap",MIGRATION="settings.permissions.initialized";
    private static final String DISPLAY="maps.activity-display";
    private static final String DETAIL_DISPLAY="maps.activity-detail-display";
    private static final String DOWNLOADS="maps.activity-download";
    private static final Set<String> DISPLAY_MODES=Set.of("SIMPLE","STANDARD","AUTO","DARK","ROUTE_ONLY");
    private final JdbcTemplate jdbc;private final ObjectMapper json;private final CredentialCipher cipher;
    public MapSettingsService(JdbcTemplate jdbc,ObjectMapper json,CredentialCipher cipher){this.jdbc=jdbc;this.json=json;this.cipher=cipher;}
    private String stored(){return stored(SETTING);}
    private String stored(String key){var values=jdbc.query("SELECT setting_value FROM sys_setting WHERE setting_key=?",(row,index)->row.getString(1),key);return values.isEmpty()?null:values.get(0);}
    private Saved read(String value){if(value==null)return new Saved(false,"","",0,null);try{return json.readValue(value,Saved.class);}catch(Exception error){throw new ApiException(503,"地图配置读取失败，请联系管理员");}}
    private String encode(Saved value){try{return json.writeValueAsString(value);}catch(Exception error){throw new ApiException(500,"无法保存地图配置");}}
    private String decrypt(String value){return value==null||value.isBlank()?"":cipher.decrypt(value,1L,1L,"AMAP_SYSTEM");}
    private String encrypt(String value){return cipher.encrypt(value,1L,1L,"AMAP_SYSTEM");}
    private void validate(String value,String label){if(value==null||!value.matches("[a-fA-F0-9]{32}"))throw new ApiException(400,label+"须为32位字母数字凭证，请核对高德控制台");}
    public View view(){Saved saved=read(stored());String key=decrypt(saved.keyCiphertext());return new View(saved.enabled(),!key.isBlank()&&saved.securityCiphertext()!=null&&!saved.securityCiphertext().isBlank(),key.isBlank()?"":key.substring(0,4)+"••••••••"+key.substring(key.length()-4),saved.securityCiphertext()!=null&&!saved.securityCiphertext().isBlank(),saved.revision(),saved.updatedAt());}
    public Runtime runtime(){Saved saved=read(stored());boolean configured=saved.keyCiphertext()!=null&&!saved.keyCiphertext().isBlank()&&saved.securityCiphertext()!=null&&!saved.securityCiphertext().isBlank();boolean enabled=saved.enabled()&&configured;Downloads policy=downloads();return new Runtime("AMAP",enabled,enabled?decrypt(saved.keyCiphertext()):"","/_AMapService",saved.revision(),!configured?"管理员尚未配置高德地图":!saved.enabled()?"高德地图已停用":"",display().mode(),detailDisplay().mode(),policy.autoEnabled(),policy.dailyLimit());}
    private Display readDisplay(String value){if(value==null)return new Display("SIMPLE",0,null);try{Display saved=json.readValue(value,Display.class);if(!DISPLAY_MODES.contains(saved.mode()))throw new IllegalArgumentException();return saved;}catch(Exception error){throw new ApiException(503,"运动记录地图显示配置读取失败");}}
    public Display display(){return readDisplay(stored(DISPLAY));}
    public Display detailDisplay(){String value=stored(DETAIL_DISPLAY);return value==null?new Display("STANDARD",0,null):readDisplay(value);}
    private Downloads readDownloads(String value){if(value==null)return new Downloads(true,20,0,null);try{Downloads saved=json.readValue(value,Downloads.class);if(saved.dailyLimit()<1||saved.dailyLimit()>50)throw new IllegalArgumentException();return saved;}catch(Exception error){throw new ApiException(503,"轨迹自动获取配置读取失败");}}
    public Downloads downloads(){return readDownloads(stored(DOWNLOADS));}
    @Transactional public Downloads updateDownloads(Long actor,boolean enabled,int limit,long revision){if(limit<1||limit>50)throw new ApiException(400,"每日自动获取上限须为1–50次");String before=stored(DOWNLOADS);Downloads prior=readDownloads(before);if(prior.revision()!=revision)throw new ApiException(409,"轨迹自动获取配置已更新，请重新加载后保存");Downloads saved=new Downloads(enabled,limit,revision+1,Instant.now());String value;try{value=json.writeValueAsString(saved);}catch(Exception error){throw new ApiException(500,"无法保存轨迹自动获取配置");}if(before==null)jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) VALUES(?,?,?)",IdWorker.getId(),DOWNLOADS,value);else if(jdbc.update("UPDATE sys_setting SET setting_value=?,updated_at=CURRENT_TIMESTAMP WHERE setting_key=? AND setting_value=?",value,DOWNLOADS,before)!=1)throw new ApiException(409,"轨迹自动获取配置已更新，请重新加载后保存");jdbc.update("INSERT INTO sys_admin_audit(actor_id,operation,target) VALUES(?,?,?)",actor,"SETTINGS_UPDATE",DOWNLOADS);return saved;}
    @Transactional public Display updateDisplay(Long actor,String mode,long revision){return updateDisplay(actor,mode,revision,DISPLAY);}
    @Transactional public Display updateDetailDisplay(Long actor,String mode,long revision){return updateDisplay(actor,mode,revision,DETAIL_DISPLAY);}
    private Display updateDisplay(Long actor,String mode,long revision,String key){if(!DISPLAY_MODES.contains(mode))throw new ApiException(400,"地图显示类型不支持");String before=stored(key);Display prior=key.equals(DETAIL_DISPLAY)&&before==null?new Display("STANDARD",0,null):readDisplay(before);if(prior.revision()!=revision)throw new ApiException(409,"地图显示配置已更新，请重新加载后保存");Display saved=new Display(mode,revision+1,Instant.now());String value;try{value=json.writeValueAsString(saved);}catch(Exception error){throw new ApiException(500,"无法保存地图显示配置");}if(before==null)jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) VALUES(?,?,?)",IdWorker.getId(),key,value);else if(jdbc.update("UPDATE sys_setting SET setting_value=?,updated_at=CURRENT_TIMESTAMP WHERE setting_key=? AND setting_value=?",value,key,before)!=1)throw new ApiException(409,"地图显示配置已更新，请重新加载后保存");jdbc.update("INSERT INTO sys_admin_audit(actor_id,operation,target) VALUES(?,?,?)",actor,"SETTINGS_UPDATE",key);return saved;}
    public Credentials credentials(){Saved saved=read(stored());if(!saved.enabled())throw new ApiException(409,"高德地图已停用");String key=decrypt(saved.keyCiphertext()),security=decrypt(saved.securityCiphertext());if(key.isBlank()||security.isBlank())throw new ApiException(409,"请先配置高德 Web Key 和安全密钥");return new Credentials(key,security);}
    @Transactional public View update(Long actor,boolean enabled,String key,String security,long revision){String before=stored();Saved prior=read(before);if(prior.revision()!=revision)throw new ApiException(409,"配置已被更新，请重新加载后保存");key=key==null?"":key.trim();security=security==null?"":security.trim();if(!key.isEmpty())validate(key,"Web Key");if(!security.isEmpty())validate(security,"安全密钥");String keyCipher=key.isEmpty()?prior.keyCiphertext():encrypt(key),secretCipher=security.isEmpty()?prior.securityCiphertext():encrypt(security);if(enabled&&(keyCipher==null||keyCipher.isBlank()||secretCipher==null||secretCipher.isBlank()))throw new ApiException(400,"启用高德地图前请填写两项凭证");Saved saved=new Saved(enabled,keyCipher,secretCipher,revision+1,Instant.now());String value=encode(saved);if(before==null)jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) VALUES(?,?,?)",IdWorker.getId(),SETTING,value);else if(jdbc.update("UPDATE sys_setting SET setting_value=?,updated_at=CURRENT_TIMESTAMP WHERE setting_key=? AND setting_value=?",value,SETTING,before)!=1)throw new ApiException(409,"配置已被更新，请重新加载后保存");jdbc.update("INSERT INTO sys_admin_audit(actor_id,operation,target) VALUES(?,?,?)",actor,"SETTINGS_UPDATE",SETTING);return view();}
    @Transactional public void initializePermissions(){if(jdbc.queryForObject("SELECT COUNT(*) FROM sys_setting WHERE setting_key=?",Integer.class,MIGRATION)>0)return;for(String permission:List.of("settings:read","settings:write"))jdbc.update("INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'ADMIN',? WHERE NOT EXISTS(SELECT 1 FROM (SELECT * FROM sys_role_permission) _seed WHERE role_code='ADMIN' AND permission_code=?)",permission,permission);jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) VALUES(?,?,?)",IdWorker.getId(),MIGRATION,"1");}
    @Transactional public void bootstrap(Saved saved){if(stored()!=null)return;validate(decrypt(saved.keyCiphertext()),"Web Key");validate(decrypt(saved.securityCiphertext()),"安全密钥");Saved initial=new Saved(saved.enabled(),saved.keyCiphertext(),saved.securityCiphertext(),1,Instant.now());jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) VALUES(?,?,?)",IdWorker.getId(),SETTING,encode(initial));}
}
