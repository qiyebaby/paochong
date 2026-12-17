package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import com.running.studio.config.DatabasePathInitializer;
import com.running.studio.device.dto.DeviceDtos;
import com.running.studio.device.service.DeviceService;
import com.running.studio.integration.coros.*;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @ContextConfiguration(initializers=DatabasePathInitializer.class)
class CorosImportIntegrationTest {
    static final Path DIRECTORY=TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values){values.add("studio.data-directory",()->DIRECTORY.toString().replace('\\','/'));values.add("spring.datasource.password",()->"isolated-coros-import");}
    @Autowired CorosImportService imports;@Autowired CorosRepository repository;@Autowired DeviceService devices;@Autowired JdbcTemplate jdbc;@Autowired MockMvc mvc;@Autowired ObjectMapper json;
    long device;String snapshot;
    @BeforeEach void fixture()throws Exception{jdbc.update("DELETE FROM running_activity");jdbc.update("DELETE FROM coros_data_snapshot");jdbc.update("DELETE FROM coros_login_session");jdbc.update("DELETE FROM provider_sync_log");jdbc.update("DELETE FROM device_authorization");jdbc.update("DELETE FROM user_device_config");jdbc.update("UPDATE sys_user SET password_hash=NULL WHERE id=1");device=Long.parseLong(devices.create(1L,new DeviceDtos.Create("COROS","isolated fixture",null,null,true)).id());snapshot=UUID.randomUUID().toString();repository.snapshot(snapshot,1L,device,"querySportRecords","{}",CorosSportRecordParserTest.valid());}
    @Test void previewDoesNotWriteAndRepeatedImportDeduplicates(){assertEquals(1,imports.preview(1L,device,snapshot).ready());assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity",Integer.class));assertEquals(1,imports.importSnapshot(1L,device,snapshot).created());var repeat=imports.importSnapshot(1L,device,snapshot);assertEquals(0,repeat.created());assertEquals(1,repeat.existing());assertEquals("IMPORTED",repository.snapshot(1L,device,snapshot).mappingStatus());assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity WHERE provider_code='COROS'",Integer.class));}
    @Test void anotherUserCannotPreviewOrImport(){assertEquals(404,assertThrows(ApiException.class,()->imports.preview(2L,device,snapshot)).getStatus());assertEquals(404,assertThrows(ApiException.class,()->imports.importSnapshot(2L,device,snapshot)).getStatus());assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity",Integer.class));}
    @Test void failedDatabaseWriteRollsBackSnapshotAndAudit()throws Exception{jdbc.update("UPDATE coros_data_snapshot SET response_json=? WHERE id=?",CorosSportRecordParserTest.response("Sport Records (2 records)\n"+CorosSportRecordParserTest.row(1,"1")+CorosSportRecordParserTest.row(2,"2").replace("8.50 km","10000000000000 km")),snapshot);assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->imports.importSnapshot(1L,device,snapshot));assertEquals("RAW_CAPTURED",repository.snapshot(1L,device,snapshot).mappingStatus());assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity",Integer.class));assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM provider_sync_log",Integer.class));}
    @Test void unknownFormatAndNonSportSnapshotsAreRejectedWithoutSuccess()throws Exception{jdbc.update("UPDATE coros_data_snapshot SET response_json=? WHERE id=?","{\"content\":[]}",snapshot);assertEquals("UNSUPPORTED",imports.preview(1L,device,snapshot).status());assertEquals(409,assertThrows(ApiException.class,()->imports.importSnapshot(1L,device,snapshot)).getStatus());jdbc.update("UPDATE coros_data_snapshot SET tool_name='queryUserInfo' WHERE id=?",snapshot);assertEquals(400,assertThrows(ApiException.class,()->imports.preview(1L,device,snapshot)).getStatus());}
    @Test void httpUsesCurrentUserAndCsrfForImport()throws Exception{String base="/api/devices/"+device+"/coros/snapshots/"+snapshot;mvc.perform(get(base+"/preview")).andExpect(status().isUnauthorized());mvc.perform(post(base+"/import")).andExpect(status().isForbidden());var csrf=mvc.perform(get("/api/auth/csrf")).andReturn();var before=json.readTree(csrf.getResponse().getContentAsString()).path("data");var setup=mvc.perform(post("/api/auth/setup").session((MockHttpSession)csrf.getRequest().getSession()).header(before.path("headerName").asText(),before.path("token").asText()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("password","isolated-import-password")))).andExpect(status().isOk()).andReturn();var session=(MockHttpSession)setup.getRequest().getSession();mvc.perform(get(base+"/preview").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.data.ready").value(1));var next=mvc.perform(get("/api/auth/csrf").session(session)).andReturn();var token=json.readTree(next.getResponse().getContentAsString()).path("data");mvc.perform(post(base+"/import").session(session).header(token.path("headerName").asText(),token.path("token").asText())).andExpect(status().isOk()).andExpect(jsonPath("$.data.created").value(1));}
}
