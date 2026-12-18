package com.running.studio.integration.coros;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.common.ApiException;
import com.running.studio.device.entity.ProviderSyncLog;
import com.running.studio.device.mapper.ProviderSyncLogMapper;
import com.running.studio.device.service.DeviceService;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CorosImportService {
    public record Preview(String snapshotId,String status,int received,int ready,int existing,
        List<CorosActivityWriter.Draft> records,List<CorosSportRecordParser.Issue> issues) {}
    public record Imported(String snapshotId,String status,int received,int created,int existing,int rejected,List<String> createdIds) {}
    private final DeviceService devices;private final CorosRepository repository;private final CorosSportRecordParser parser;
    private final CorosActivityWriter writer;private final RunningActivityMapper activities;private final ProviderSyncLogMapper logs;
    public CorosImportService(DeviceService devices,CorosRepository repository,CorosSportRecordParser parser,CorosActivityWriter writer,RunningActivityMapper activities,ProviderSyncLogMapper logs){this.devices=devices;this.repository=repository;this.parser=parser;this.writer=writer;this.activities=activities;this.logs=logs;}
    public Preview preview(Long user,Long device,String snapshot){
        var configuration=devices.owned(user,device,false);if(!"COROS".equals(configuration.getProviderCode()))throw new ApiException(400,"仅支持高驰运动快照");
        var saved=repository.snapshot(user,device,snapshot);if(!"querySportRecords".equals(saved.tool()))throw new ApiException(400,"此快照不是运动记录列表");
        var parsed=parser.parse(saved.response());int existing=0;
        for(var record:parsed.records())if(activities.selectCount(new QueryWrapper<RunningActivity>().eq("user_id",user).eq("provider_code","COROS").eq("external_activity_id",record.externalActivityId()))>0)existing++;
        String status=parsed.records().isEmpty()?parsed.issues().isEmpty()?"EMPTY":"UNSUPPORTED":parsed.issues().isEmpty()?"READY":"PARTIAL";
        return new Preview(snapshot,status,parsed.total(),parsed.records().size(),existing,parsed.records(),parsed.issues());
    }
    @Transactional public Imported importSnapshot(Long user,Long device,String snapshot){return importSnapshot(user,device,snapshot,0);}
    /** limit>0 时只入库最新 limit 条（按开始时间倒序），用于「最新 N 条」同步范围。 */
    @Transactional public Imported importSnapshot(Long user,Long device,String snapshot,int limit){
        var preview=preview(user,device,snapshot);if(preview.ready()==0)throw new ApiException(409,"快照中没有已核实且可入库的跑步记录，请检查预览");
        var records=preview.records();
        if(limit>0&&records.size()>limit)records=records.stream().sorted(java.util.Comparator.comparing(CorosActivityWriter.Draft::startTime).reversed()).limit(limit).toList();
        var result=writer.write(user,device,records);String status=preview.issues().isEmpty()?"IMPORTED":"PARTIALLY_IMPORTED";
        repository.mapping(user,device,snapshot,status);
        // This audit reports actual local import, not a fabricated live cloud fetch.
        var log=new ProviderSyncLog();log.setUserId(user);log.setDeviceConfigId(device);log.setProviderCode("COROS");
        log.setDeviceNameSnapshot(devices.owned(user,device,false).getDisplayName());log.setOperationKind("ACTIVITY_SYNC");
        log.setRequestId(UUID.randomUUID().toString());log.setIdempotencyKey(UUID.randomUUID().toString());log.setTriggerType("USER");
        log.setStatus(preview.issues().isEmpty()?"SUCCEEDED":"FAILED");log.setStartedAt(DeviceService.now());log.setEndedAt(log.getStartedAt());
        log.setTotalCount(preview.received());log.setSuccessCount(result.created()+result.existing());log.setFailureCount(preview.issues().size());
        log.setErrorCode(preview.issues().isEmpty()?null:"PARTIAL_MAPPING");log.setErrorMessage("真实MCP快照入库：新增"+result.created()+"，已存在"+result.existing()+"，未映射"+preview.issues().size()+"；非实时云端重新读取");logs.insert(log);
        return new Imported(snapshot,status,preview.received(),result.created(),result.existing(),preview.issues().size(),result.createdIds());
    }
}
