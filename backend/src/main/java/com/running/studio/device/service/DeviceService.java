package com.running.studio.device.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.running.studio.common.ApiException;
import com.running.studio.device.dto.DeviceDtos.*;
import com.running.studio.device.entity.*;
import com.running.studio.device.mapper.*;
import com.running.studio.integration.ProviderRegistry;
import com.running.studio.system.entity.SystemSetting;
import com.running.studio.system.mapper.SystemSettingMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceService {
    private final com.running.studio.admin.PlatformPolicyService policy;
    private final DeviceConfigMapper devices;
    private final DeviceAuthorizationMapper authorizations;
    private final ProviderSyncLogMapper logs;
    private final ProviderRegistry providers;
    private final SystemSettingMapper settings;
    public DeviceService(DeviceConfigMapper devices,DeviceAuthorizationMapper authorizations,ProviderSyncLogMapper logs,ProviderRegistry providers,com.running.studio.admin.PlatformPolicyService policy,SystemSettingMapper settings){this.policy=policy;this.devices=devices;this.authorizations=authorizations;this.logs=logs;this.providers=providers;this.settings=settings;}
    public static LocalDateTime now(){return LocalDateTime.now(Clock.systemUTC()).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);}
    public static Instant instant(LocalDateTime value){return value==null?null:value.toInstant(ZoneOffset.UTC);}
    private QueryWrapper<DeviceConfig> filter(Long user,String provider,Boolean enabled,String keyword){var query=new QueryWrapper<DeviceConfig>().eq("user_id",user).eq("deleted",false);if(provider!=null&&!provider.isBlank()){providers.get(provider);query.eq("provider_code",provider);}if(enabled!=null)query.eq("enabled",enabled);if(keyword!=null&&!keyword.isBlank())query.like("display_name",keyword.trim());return query;}
    public DeviceConfig owned(Long user,Long id,boolean includeDeleted){var query=new QueryWrapper<DeviceConfig>().eq("id",id).eq("user_id",user);if(!includeDeleted)query.eq("deleted",false);var value=devices.selectOne(query);if(value==null)throw new ApiException(404,"数据来源不存在");return value;}
    private String name(String value){String name=value.trim();if(name.isEmpty()||name.length()>100||name.chars().anyMatch(Character::isISOControl))throw new ApiException(400,"名称不合法，请换一个名称");return name;}
    private String optional(String value){return value==null||value.isBlank()?null:value.trim();}
    public DeviceView view(DeviceConfig value){var provider=providers.get(value.getProviderCode());var authStatus=authorizationStatus(value);var last=logs.selectList(new QueryWrapper<ProviderSyncLog>().eq("user_id",value.getUserId()).eq("device_config_id",value.getId()).eq("operation_kind","READINESS_CHECK").orderByDesc("started_at").last("LIMIT 1"));var success=logs.selectList(new QueryWrapper<ProviderSyncLog>().eq("user_id",value.getUserId()).eq("device_config_id",value.getId()).eq("operation_kind","ACTIVITY_SYNC").and(w->w.eq("status","SUCCEEDED").or().like("error_message","同步完成")).orderByDesc("ended_at").last("LIMIT 1"));return new DeviceView(value.getId().toString(),value.getProviderCode(),provider.name(),provider.category(),value.getDisplayName(),value.getDeviceModel(),value.getNotes(),value.getEnabled(),value.getVersion(),connection(value,authStatus),authStatus,success.isEmpty()?null:instant(success.get(0).getEndedAt()),last.isEmpty()?null:instant(last.get(0).getStartedAt()),instant(value.getCreatedAt()),instant(value.getUpdatedAt()));}
    public DevicePage list(Long user,int page,int size,String provider,Boolean enabled,String keyword){long total=devices.selectCount(filter(user,provider,enabled,keyword));var values=devices.selectList(filter(user,provider,enabled,keyword).orderByDesc("enabled","updated_at","id").last("LIMIT "+size+" OFFSET "+((long)(page-1)*size)));long configured=devices.selectCount(filter(user,null,null,null));long enabledCount=devices.selectCount(filter(user,null,true,null));return new DevicePage(values.stream().map(this::view).toList(),total,page,size,new Summary(configured,enabledCount,authorizations.authorizedCount(user)));}
    // 华为训练营凭证存 sys_setting（不走云同步授权表），外层卡片状态须一并认它，
    // 否则训练营授权成功后卡片仍显示未连接/未授权。
    private boolean trainingCampConnected(DeviceConfig value){return "HUAWEI".equals(value.getProviderCode())
        &&settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key","huawei.trainingcamp."+value.getUserId()+"."+value.getId()))!=null
        &&settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key","huawei.trainingcamp."+value.getUserId()+"."+value.getId()+".expired"))==null;}
    private boolean trainingCampExpired(DeviceConfig value){return "HUAWEI".equals(value.getProviderCode())
        &&settings.selectOne(new QueryWrapper<SystemSetting>().eq("setting_key","huawei.trainingcamp."+value.getUserId()+"."+value.getId()+".expired"))!=null;}
    private String authorizationStatus(DeviceConfig value){if(!providers.get(value.getProviderCode()).category().equals("PLATFORM"))return "NOT_REQUIRED";if(trainingCampConnected(value))return "AUTHORIZED";var auth=authorizations.selectOne(new QueryWrapper<DeviceAuthorization>().eq("user_id",value.getUserId()).eq("device_config_id",value.getId()));if(auth==null)return trainingCampExpired(value)?"EXPIRED":"NOT_AUTHORIZED";if(auth.getAuthorizationStatus().equals("AUTHORIZED")&&auth.getExpiresAt()!=null&&auth.getExpiresAt().isBefore(now()))return "EXPIRED";return auth.getAuthorizationStatus();}
    private String connection(DeviceConfig value,String authStatus){if(!providers.get(value.getProviderCode()).category().equals("PLATFORM"))return "NOT_APPLICABLE";if(!value.getProviderCode().equals("COROS")&&!value.getProviderCode().equals("XIAOMI")&&!value.getProviderCode().equals("GARMIN")&&!value.getProviderCode().equals("HUAWEI"))return "NOT_INTEGRATED";return authStatus.equals("AUTHORIZED")?"CONNECTED":"NOT_CONNECTED";}
    public DeviceView get(Long user,Long id){return view(owned(user,id,false));}
    // 数据来源互斥：同一用户同时只允许启用一个来源，启用新来源时自动停用其他来源
    private void disableOthers(Long user,Long keepId){devices.update(null,new UpdateWrapper<DeviceConfig>().eq("user_id",user).eq("deleted",false).eq("enabled",true).ne(keepId!=null,"id",keepId).set("enabled",false).setSql("version=version+1").set("updated_at",now()));}
    private void requireUniqueName(Long user,String name,Long excludeId){long count=devices.selectCount(new QueryWrapper<DeviceConfig>().eq("user_id",user).eq("deleted",false).eq("display_name",name).ne(excludeId!=null,"id",excludeId));if(count>0)throw new ApiException(409,"已存在同名数据来源“"+name+"”，请换一个名称");}
    @Transactional public DeviceView create(Long user,Create input){if(input.providerCode().equals("LOCAL_IMPORT"))throw new ApiException(400,"该来源即将开放，暂时还不能添加");if(input.providerCode().equals("FIT_FILE"))throw new ApiException(400,"手动导入已改为独立菜单，不再作为数据来源添加");policy.requireEnabled(input.providerCode());requireUniqueName(user,name(input.displayName()),null);var provider=providers.get(input.providerCode());var value=new DeviceConfig();value.setUserId(user);value.setProviderCode(input.providerCode());value.setDisplayName(name(input.displayName()));value.setDeviceModel(optional(input.deviceModel()));value.setNotes(optional(input.notes()));value.setEnabled(input.enabled()!=null?input.enabled():devices.selectCount(filter(user,null,true,null))==0);value.setVersion(0);value.setDeleted(false);value.setCreatedAt(now());value.setUpdatedAt(value.getCreatedAt());devices.insert(value);if(value.getEnabled())disableOthers(user,value.getId());if(provider.category().equals("PLATFORM")){var auth=new DeviceAuthorization();auth.setDeviceConfigId(value.getId());auth.setUserId(user);auth.setProviderCode(input.providerCode());auth.setAuthorizationStatus("NOT_AUTHORIZED");auth.setCreatedAt(now());auth.setUpdatedAt(auth.getCreatedAt());authorizations.insert(auth);}return view(value);}
    @Transactional public DeviceView update(Long user,Long id,Update input){var configuration=owned(user,id,false);requireUniqueName(user,name(input.displayName()),id);if(input.enabled())policy.requireEnabled(configuration.getProviderCode());int changed=devices.update(null,new UpdateWrapper<DeviceConfig>().eq("id",id).eq("user_id",user).eq("deleted",false).eq("version",input.version()).set("display_name",name(input.displayName())).set("device_model",optional(input.deviceModel())).set("notes",optional(input.notes())).set("enabled",input.enabled()).set("version",input.version()+1).set("updated_at",now()));if(changed!=1)throw new ApiException(409,"已被修改，请刷新后重试");if(input.enabled())disableOthers(user,id);return get(user,id);}
    @Transactional public void delete(Long user,Long id,int version){owned(user,id,false);int changed=devices.update(null,new UpdateWrapper<DeviceConfig>().eq("id",id).eq("user_id",user).eq("deleted",false).eq("version",version).set("deleted",true).set("deleted_at",now()).set("updated_at",now()).set("version",version+1));if(changed!=1)throw new ApiException(409,"已被修改，请刷新后重试");authorizations.delete(new QueryWrapper<DeviceAuthorization>().eq("device_config_id",id).eq("user_id",user));}
    public AuthorizationView authorization(Long user,Long id){var value=owned(user,id,false);var provider=providers.get(value.getProviderCode());if(!provider.category().equals("PLATFORM"))return new AuthorizationView("NOT_REQUIRED",null,false,null);var auth=authorizations.selectOne(new QueryWrapper<DeviceAuthorization>().eq("user_id",user).eq("device_config_id",id));return new AuthorizationView(authorizationStatus(value),auth==null?null:auth.getAccountLabel(),trainingCampConnected(value)||(auth!=null&&(auth.getAccessTokenCiphertext()!=null||auth.getRefreshTokenCiphertext()!=null)),auth==null?null:instant(auth.getExpiresAt()));}
}
