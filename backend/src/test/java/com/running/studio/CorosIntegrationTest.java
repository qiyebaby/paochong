package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import com.running.studio.device.dto.DeviceDtos;
import com.running.studio.device.service.DeviceService;
import com.running.studio.integration.coros.*;
import com.running.studio.security.CredentialCipher;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import com.running.studio.config.DatabasePathInitializer;

@SpringBootTest(classes={RunningStudioApplication.class,CorosIntegrationTest.Fakes.class})
@ActiveProfiles("test") @ContextConfiguration(initializers=DatabasePathInitializer.class)
class CorosIntegrationTest {
    static final Path DIRECTORY=TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values){
        values.add("studio.data-directory",()->DIRECTORY.toString().replace('\\','/'));
        values.add("spring.datasource.password",()->"isolated-coros-test");
        values.add("STUDIO_CREDENTIAL_KEY",()->Base64.getEncoder().encodeToString(new byte[32]));
    }
    @TestConfiguration static class Fakes {
        @Bean @Primary FakeTransport fakeTransport(ObjectMapper json){return new FakeTransport(json);}
    }
    static class FakeTransport implements CorosTransport {
        final ObjectMapper json; boolean pending,failTools,badState,missingTool,failRefresh; int calls,refreshes;
        Map<String,String> lastForm; Map<?,?> lastArguments;
        FakeTransport(ObjectMapper json){this.json=json;}
        Reply reply(int status,Object body){return new Reply(status,Map.of(),json.valueToTree(body));}
        public Reply exchange(String method,URI uri,Map<String,String> headers,Object body,Map<String,String> form){
            String path=uri.getPath();
            if(path.equals("/connect/register")){assertEquals("none",((Map<?,?>)body).get("token_endpoint_auth_method"));return reply(201,Map.of("client_id","test-client"));}
            if(path.equals("/api/v1/cli/login-sessions"))return reply(201,Map.of("sessionId","official-session","pollToken","test-poll-secret","loginUrl","https://mcpcn.coros.com/login/test","expiresAt",Instant.now().plusSeconds(300).toString()));
            if(path.endsWith("/claim")){assertEquals("test-poll-secret",headers.get("X-Poll-Token"));return reply(200,pending?Map.of("status","pending"):Map.of("status","authorized","loginTicket","test-ticket"));}
            if(path.equals("/oauth2/authorize")){
                Map<String,String> query=new HashMap<>();for(String part:uri.getRawQuery().split("&")){var pair=part.split("=",2);query.put(pair[0],URLDecoder.decode(pair[1],StandardCharsets.UTF_8));}
                assertEquals("S256",query.get("code_challenge_method"));assertEquals("test-ticket",query.get("login_ticket"));
                return new Reply(302,Map.of("Location",CorosProtocol.REDIRECT+"?code=test-code&state="+(badState?"wrong":query.get("state"))),json.createObjectNode());
            }
            if(path.equals("/oauth2/token")){lastForm=form;if(form.get("grant_type").equals("refresh_token")){refreshes++;if(failRefresh)return reply(400,Map.of("error","invalid_grant"));}else assertTrue(form.get("code_verifier").length()>=43);return reply(200,Map.of("access_token","test-access-secret","refresh_token","test-refresh-secret","expires_in",3600));}
            if(path.equals("/mcp")){
                assertEquals("Bearer test-access-secret",headers.get("Authorization"));var rpc=(Map<?,?>)body;
                if(failTools)return reply(503,Map.of());
                return switch(rpc.get("method").toString()){
                    case "initialize"->reply(200,Map.of("result",Map.of("protocolVersion","2025-06-18")));
                    case "tools/list"->reply(200,Map.of("result",Map.of("tools",missingTool?List.of():List.of(Map.of("name","querySportRecords"),Map.of("name","queryDevices"),Map.of("name","queryUserInfo")))));
                    case "tools/call"->{calls++;lastArguments=(Map<?,?>)((Map<?,?>)rpc.get("params")).get("arguments");yield reply(200,Map.of("result",Map.of("content",List.of(Map.of("type","text","text","isolated fixture: no records")))));}
                    default->throw new AssertionError("Unexpected MCP method");
                };
            }
            throw new AssertionError("Unexpected protocol path "+path);
        }
    }
    @Autowired CorosService service; @Autowired DeviceService devices; @Autowired JdbcTemplate jdbc;
    @Autowired FakeTransport http; @Autowired CredentialCipher cipher; @Autowired CorosRepository repository;
    long device;
    @BeforeEach void reset(){jdbc.update("DELETE FROM coros_data_snapshot");jdbc.update("DELETE FROM coros_login_session");jdbc.update("DELETE FROM provider_sync_log");jdbc.update("DELETE FROM device_authorization");jdbc.update("DELETE FROM user_device_config");http.pending=false;http.failTools=false;http.badState=false;http.missingTool=false;http.failRefresh=false;http.calls=0;http.refreshes=0;device=Long.parseLong(devices.create(1L,new DeviceDtos.Create("COROS","isolated fixture",null,null,true)).id());}
    String auth(){return jdbc.queryForObject("SELECT authorization_status FROM device_authorization WHERE device_config_id=?",String.class,device);}
    CorosService.LoginState authorize(){var login=service.start(1L,device,"CN");return service.finish(1L,device,login.sessionId());}
    @Test void pendingAndEncryptedSessionDoNotAuthorize(){http.pending=true;var login=service.start(1L,device,"CN");assertEquals("PENDING",service.finish(1L,device,login.sessionId()).status());assertEquals("NOT_AUTHORIZED",auth());String payload=repository.owned(1L,device,login.sessionId()).payload();assertFalse(payload.contains("test-poll-secret"));assertTrue(cipher.decrypt(payload,1L,device,"COROS").contains("test-poll-secret"));assertThrows(ApiException.class,()->service.tools(1L,device));}
    @Test void verifiedTokensAndSnapshotArePrivate(){var login=authorize();assertEquals("COMPLETED",login.status());assertNull(login.loginUrl());assertNull(repository.owned(1L,device,login.sessionId()).payload());assertEquals("AUTHORIZED",auth());String encrypted=jdbc.queryForObject("SELECT access_token_ciphertext FROM device_authorization WHERE device_config_id=?",String.class,device);assertFalse(encrypted.contains("test-access-secret"));assertEquals("test-access-secret",cipher.decrypt(encrypted,1L,device,"COROS"));var read=service.read(1L,device,"querySportRecords","20261201","20261214",20);assertEquals(0,read.importedCount());assertEquals("RAW_CAPTURED",read.mappingStatus());assertEquals(read.snapshotId(),service.snapshot(1L,device,read.snapshotId()).id());assertEquals("20261201",http.lastArguments.get("startDate"));assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity",Integer.class));assertThrows(ApiException.class,()->service.snapshot(2L,device,read.snapshotId()));assertThrows(ApiException.class,()->service.finish(2L,device,login.sessionId()));assertEquals("COMPLETED",service.finish(1L,device,login.sessionId()).status());}
    @Test void wrongStateFailsBeforeTokenExchange(){http.badState=true;var login=service.start(1L,device,"CN");assertThrows(ApiException.class,()->service.finish(1L,device,login.sessionId()));assertEquals("FAILED",service.status(1L,device,login.sessionId()).status());assertEquals("NOT_AUTHORIZED",auth());assertNull(http.lastForm);}
    @Test void toolsFailureCanRetryWithoutReusingTicket(){http.failTools=true;var login=service.start(1L,device,"CN");assertThrows(ApiException.class,()->service.finish(1L,device,login.sessionId()));assertEquals("VERIFYING",service.status(1L,device,login.sessionId()).status());assertEquals("NOT_AUTHORIZED",auth());http.failTools=false;assertEquals("COMPLETED",service.finish(1L,device,login.sessionId()).status());}
    @Test void missingRequiredToolDoesNotAuthorize(){http.missingTool=true;var login=service.start(1L,device,"CN");assertThrows(ApiException.class,()->service.finish(1L,device,login.sessionId()));assertEquals("NOT_AUTHORIZED",auth());}
    @Test void expiredPendingAndDisconnectClearCredentials(){var login=service.start(1L,device,"CN");jdbc.update("UPDATE coros_login_session SET expires_at=TIMESTAMP '2000-01-01 00:00:00' WHERE id=?",login.sessionId());assertEquals("EXPIRED",service.status(1L,device,login.sessionId()).status());assertNull(repository.owned(1L,device,login.sessionId()).payload());authorize();var next=service.start(1L,device,"CN");service.disconnect(1L,device);assertEquals("NOT_AUTHORIZED",auth());assertNull(jdbc.queryForObject("SELECT access_token_ciphertext FROM device_authorization WHERE device_config_id=?",String.class,device));assertEquals("FAILED",service.status(1L,device,next.sessionId()).status());}
    @Test void refreshRotatesTokensAndFailureExpiresAuthorization(){authorize();jdbc.update("UPDATE device_authorization SET expires_at=TIMESTAMP '2000-01-01 00:00:00' WHERE device_config_id=?",device);service.tools(1L,device);assertEquals(1,http.refreshes);assertEquals("AUTHORIZED",auth());http.failRefresh=true;jdbc.update("UPDATE device_authorization SET expires_at=TIMESTAMP '2000-01-01 00:00:00' WHERE device_config_id=?",device);assertThrows(ApiException.class,()->service.tools(1L,device));assertEquals("EXPIRED",auth());}
    @Test void writesInvalidDatesAndDisabledConfigsAreRejected(){authorize();assertThrows(ApiException.class,()->service.read(1L,device,"createTrainingPlan",null,null,20));assertThrows(ApiException.class,()->service.read(1L,device,"querySportRecords","20261340",null,20));assertThrows(ApiException.class,()->service.read(1L,device,"querySportRecords","20261214","20261201",20));assertThrows(ApiException.class,()->service.read(1L,device,"querySportRecords",null,null,101));assertEquals(0,http.calls);jdbc.update("UPDATE user_device_config SET enabled=FALSE WHERE id=?",device);assertThrows(ApiException.class,()->service.start(1L,device,"CN"));}
    @Test void snapshotSurvivesDatabaseCloseAndReopen(){var directory=TestDatabase.directory();String id=UUID.randomUUID().toString();try(var context=TestDatabase.open(directory,"snapshot-test")){var ds=context.getBean(DeviceService.class);long config=Long.parseLong(ds.create(1L,new DeviceDtos.Create("COROS","isolated persistence",null,null,true)).id());context.getBean(CorosRepository.class).snapshot(id,1L,config,"queryDevices","{}","{\"content\":[]}");}try(var context=TestDatabase.open(directory,"snapshot-test")){assertEquals(1,context.getBean(JdbcTemplate.class).queryForObject("SELECT COUNT(*) FROM coros_data_snapshot WHERE id=?",Integer.class,id));}}
}
