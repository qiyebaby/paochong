import com.running.studio.RunningStudioApplication;
import com.running.studio.config.DatabasePathInitializer;
import com.running.studio.device.dto.DeviceDtos;
import com.running.studio.device.service.DeviceService;
import com.running.studio.integration.coros.CorosRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.UUID;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
public class SeedCorosImportClient {
  public static void main(String[] args)throws Exception{
    ObjectMapper json=new ObjectMapper();var raw=json.readTree(Files.readString(Path.of(".runtime/coros-real-snapshots.json"))).path("snapshots").get(0).path("response");
    try(var context=new SpringApplicationBuilder(RunningStudioApplication.class).web(WebApplicationType.NONE).profiles("test").initializers(new DatabasePathInitializer()).run("--studio.backup-enabled=false")){
      var devices=context.getBean(DeviceService.class);long id=Long.parseLong(devices.create(1L,new DeviceDtos.Create("COROS","隔离浏览器测试-COROS",null,"仅测试夹具，不是真实绑定设备",true)).id());
      devices.create(1L,new DeviceDtos.Create("FIT_FILE","隔离浏览器测试-FIT",null,null,true));String snapshot=UUID.randomUUID().toString();context.getBean(CorosRepository.class).snapshot(snapshot,1L,id,"querySportRecords","{}",json.writeValueAsString(raw));
      var output=json.createObjectNode();output.put("deviceId",String.valueOf(id));output.put("snapshotId",snapshot);Files.writeString(Path.of(".runtime/coros-import-client-seed.json"),json.writeValueAsString(output));
    }
  }
}
