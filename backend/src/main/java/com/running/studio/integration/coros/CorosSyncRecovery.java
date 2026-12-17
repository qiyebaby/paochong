package com.running.studio.integration.coros;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Reprocess already-received data after parser upgrades; never invent success or re-download it. */
@Service
public class CorosSyncRecovery {
    public record Result(int recoveredDates,int addedRecords,int remainingDates,long totalRecords) {}
    private static final Logger LOG=LoggerFactory.getLogger(CorosSyncRecovery.class);
    private final CorosSyncRepository repository;private final CorosSportRecordParser parser;private final CorosImportService imports;private final ObjectMapper json;
    public CorosSyncRecovery(CorosSyncRepository repository,CorosSportRecordParser parser,CorosImportService imports,ObjectMapper json){this.repository=repository;this.parser=parser;this.imports=imports;this.json=json;}
    public Result recover(Long user,Long device){var state=repository.get(user,device);List<String> unresolved=new ArrayList<>();state.data().path("failedDates").forEach(value->unresolved.add(value.asText()));if(unresolved.isEmpty())return new Result(0,0,0,repository.syncedRecords(user,device));
        int resolved=0,added=0,existing=0;List<String> remaining=new ArrayList<>();int errors=0;
        for(String day:unresolved){try{String end=state.data().path("failedEndDates").path(day).asText(day);if(!end.equals(day)){remaining.add(day);errors++;continue;}var saved=repository.cachedDay(user,device,day);if(saved==null){remaining.add(day);errors++;continue;}var parsed=parser.parse(saved.response());if(!parsed.issues().isEmpty()||parsed.total()>=saved.limit()){remaining.add(day);errors+=Math.max(1,parsed.issues().size());continue;}if(!parsed.records().isEmpty()){var result=imports.importSnapshot(user,device,saved.id());added+=result.created();existing+=result.existing();}resolved++;}catch(Exception e){remaining.add(day);errors++;LOG.warn("COROS saved data retry date={} device={} error={}",day,device,e.getClass().getSimpleName());}}
        if(resolved>0){var data=state.data().deepCopy();data.set("failedDates",json.valueToTree(remaining));data.put("created",data.path("created").asInt()+added);data.put("existing",data.path("existing").asInt()+existing);data.put("rejected",errors);data.put("recoveredDates",data.path("recoveredDates").asInt()+resolved);
            boolean complete=remaining.isEmpty()&&data.path("pendingDates").size()==0;if(remaining.isEmpty())data.putNull("error");if(complete){data.put("historyComplete",data.path("historyAttempted").asBoolean(false));data.put("lastSuccessAt",Instant.now().toString());data.put("lastFinishedAt",Instant.now().toString());if(!data.path("mode").asText().equals("MANUAL")&&data.hasNonNull("endDate"))data.put("lastCoveredDate",data.path("endDate").asText());}
            repository.save(state,data,complete?"SUCCEEDED":data.path("pendingDates").size()>0?"QUEUED":"PARTIAL",complete?Instant.now().plusSeconds(state.intervalMinutes()*60L):state.nextRunAt());
        }
        return new Result(resolved,added,remaining.size(),repository.syncedRecords(user,device));
    }
}
