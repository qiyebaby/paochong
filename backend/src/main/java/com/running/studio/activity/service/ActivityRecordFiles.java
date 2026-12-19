package com.running.studio.activity.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.config.StudioProperties;
import java.nio.file.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class ActivityRecordFiles {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(ActivityRecordFiles.class);
    private final Path root;private final JdbcTemplate jdbc;private final ObjectMapper json;
    public ActivityRecordFiles(StudioProperties properties,JdbcTemplate jdbc,ObjectMapper json){root=properties.dataDirectory().toAbsolutePath().normalize().resolve("activity-routes");this.jdbc=jdbc;this.json=json;}
    private Path file(Long user,Long id,String suffix){Path path=root.resolve(user.toString()).resolve(id+suffix).normalize();if(!path.startsWith(root))throw new IllegalArgumentException("Invalid activity cache path");return path;}
    public boolean hasSamples(Long user,Long id){return Files.isRegularFile(file(user,id,".samples.json"));}
    @TransactionalEventListener
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void deleted(ActivityService.Deleted event){
        // The record and FK-linked caches are already committed; a stale version never reaches this listener.
        for(String suffix:List.of(".fit",".tcx",".gpx",".samples.json",".json",".garmin.json"))try{Files.deleteIfExists(file(event.user(),event.id(),suffix));}catch(java.io.IOException error){LOG.warn("Deleted activity {} file cleanup deferred: {}",event.id(),error.getClass().getSimpleName());}
        if(event.device()==null)return;
        var snapshots=jdbc.query("SELECT id,arguments_json FROM coros_data_snapshot WHERE user_id=? AND device_config_id=? AND tool_name IN ('getActivityDetail','queryActivitySummary','queryActivityDetail','queryActivityLapData','queryActivityFitFileDownloadUrls')",(row,index)->new String[]{row.getString(1),row.getString(2)},event.user(),event.device());
        for(var snapshot:snapshots)try{if(json.readTree(snapshot[1]).path("labelId").asText().equals(event.externalId()))jdbc.update("DELETE FROM coros_data_snapshot WHERE id=? AND user_id=? AND device_config_id=?",snapshot[0],event.user(),event.device());}catch(com.fasterxml.jackson.core.JsonProcessingException ignored){/* Keep unrelated or unreadable raw audit data. */}
    }
}
