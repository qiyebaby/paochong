package com.running.studio.device.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.running.studio.common.ApiException;
import com.running.studio.device.dto.DeviceDtos.*;
import com.running.studio.device.entity.ProviderSyncLog;
import com.running.studio.device.mapper.ProviderSyncLogMapper;
import com.running.studio.integration.ProviderContext;
import com.running.studio.integration.ProviderRegistry;
import java.util.List;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceSyncService {
    private final DeviceService devices;
    private final ProviderSyncLogMapper logs;
    private final ProviderRegistry providers;
    public DeviceSyncService(DeviceService devices,ProviderSyncLogMapper logs,ProviderRegistry providers){this.devices=devices;this.logs=logs;this.providers=providers;}
    @Transactional public CheckResult check(Long user,Long id,String operation,String key){var device=devices.owned(user,id,false);String requestKey=key==null?UUID.randomUUID().toString():key;if(!requestKey.matches("[A-Za-z0-9_-]{8,100}"))throw new ApiException(400,"请求幂等标识不合法");var existing=logs.selectOne(new QueryWrapper<ProviderSyncLog>().eq("user_id",user).eq("idempotency_key",requestKey));if(existing!=null){if(!existing.getDeviceConfigId().equals(id)||!existing.getOperationKind().equals(operation))throw new ApiException(409,"幂等标识已用于其他请求");boolean passed=existing.getOperationKind().equals("READINESS_CHECK")&&existing.getStatus().equals("SUCCEEDED");return new CheckResult(passed,passed?"READY":existing.getErrorCode(),passed?List.of():List.of(existing.getErrorMessage().split("；")),existing.getId().toString(),operation,DeviceService.instant(existing.getEndedAt()));}var reasons=providers.get(device.getProviderCode()).validateSyncPrerequisites(new ProviderContext(user,id,device.getEnabled()));if(device.getProviderCode().equals("COROS")){reasons=!device.getEnabled()?List.of("本地配置已停用"):devices.authorization(user,id).status().equals("AUTHORIZED")?List.of():List.of("高驰尚未完成授权或授权已失效");}boolean allowed=operation.equals("READINESS_CHECK")&&reasons.isEmpty();var log=new ProviderSyncLog();log.setDeviceConfigId(id);log.setUserId(user);log.setProviderCode(device.getProviderCode());log.setDeviceNameSnapshot(device.getDisplayName());log.setOperationKind(operation);log.setRequestId(MDC.get("traceId")==null?UUID.randomUUID().toString():MDC.get("traceId"));log.setIdempotencyKey(requestKey);log.setTriggerType("USER");log.setStatus(allowed?"SUCCEEDED":"BLOCKED");log.setStartedAt(DeviceService.now());log.setEndedAt(DeviceService.now());log.setErrorCode(allowed?null:"NOT_IMPLEMENTED");log.setErrorMessage(allowed?"已通过本地配置与授权条件检查，实际同步结果请查看队列":String.join("；",reasons));logs.insert(log);return new CheckResult(allowed,allowed?"READY":"NOT_IMPLEMENTED",reasons,log.getId().toString(),operation,DeviceService.instant(log.getEndedAt()));}
    private QueryWrapper<ProviderSyncLog> filter(Long user,Long id,String provider,String status,String operation){var query=new QueryWrapper<ProviderSyncLog>().eq("user_id",user);if(id!=null){devices.owned(user,id,true);query.eq("device_config_id",id);}if(provider!=null&&!provider.isBlank()){providers.get(provider);query.eq("provider_code",provider);}if(status!=null&&!status.isBlank()){if(!List.of("NOT_STARTED","PENDING","RUNNING","SUCCEEDED","FAILED","BLOCKED","CANCELLED").contains(status))throw new ApiException(400,"同步状态不合法");query.eq("status",status);}if(operation!=null&&!operation.isBlank()){if(!List.of("READINESS_CHECK","ACTIVITY_SYNC").contains(operation))throw new ApiException(400,"操作类型不合法");query.eq("operation_kind",operation);}return query;}
    public LogPage list(Long user,Long id,int page,int size,String provider,String status,String operation){long total=logs.selectCount(filter(user,id,provider,status,operation));var values=logs.selectList(filter(user,id,provider,status,operation).orderByDesc("started_at","id").last("LIMIT "+size+" OFFSET "+((long)(page-1)*size)));return new LogPage(values.stream().map(value->{var device=devices.owned(user,value.getDeviceConfigId(),true);return new LogView(value.getId().toString(),value.getDeviceConfigId().toString(),value.getDeviceNameSnapshot(),value.getProviderCode(),value.getOperationKind(),value.getStatus(),DeviceService.instant(value.getStartedAt()),DeviceService.instant(value.getEndedAt()),value.getTotalCount(),value.getSuccessCount(),value.getFailureCount(),value.getErrorCode(),value.getErrorMessage(),device.getDeleted());}).toList(),total,page,size);}
}
