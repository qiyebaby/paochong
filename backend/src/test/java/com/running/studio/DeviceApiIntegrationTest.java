package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.config.DatabasePathInitializer;
import com.running.studio.device.dto.DeviceDtos;
import com.running.studio.device.service.DeviceService;
import com.running.studio.device.mapper.DeviceAuthorizationMapper;
import com.running.studio.device.entity.DeviceAuthorization;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.running.studio.system.entity.StudioUser;
import com.running.studio.system.mapper.StudioUserMapper;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
@ContextConfiguration(initializers=DatabasePathInitializer.class)
class DeviceApiIntegrationTest {
    private static final Path DIRECTORY=TestDatabase.directory();
    private static final String DB_PASSWORD=UUID.randomUUID().toString();
    private static final String PASSWORD=UUID.randomUUID().toString();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values){values.add("studio.data-directory",()->DIRECTORY.toString().replace('\\','/'));values.add("spring.datasource.password",()->DB_PASSWORD);}
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
    @Autowired StudioUserMapper users; @Autowired PasswordEncoder encoder; @Autowired DeviceService devices; @Autowired DeviceAuthorizationMapper authorization;
    @BeforeEach void resetIsolatedFixtures(){jdbc.update("DELETE FROM provider_sync_log");jdbc.update("DELETE FROM device_authorization");jdbc.update("DELETE FROM user_device_config");jdbc.update("DELETE FROM sys_user WHERE id<>1");jdbc.update("UPDATE sys_user SET password_hash=NULL WHERE id=1");}
    record Token(MockHttpSession session,String header,String value){}
    private Token csrf(MockHttpSession session)throws Exception{var request=get("/api/auth/csrf");if(session!=null)request.session(session);var result=mvc.perform(request).andExpect(status().isOk()).andReturn();var data=json.readTree(result.getResponse().getContentAsString()).get("data");return new Token((MockHttpSession)result.getRequest().getSession(false),data.get("headerName").asText(),data.get("token").asText());}
    private MvcResult write(MockHttpServletRequestBuilder request,MockHttpSession session,Object body,int status)throws Exception{var token=csrf(session);request.session(token.session()).header(token.header(),token.value());if(body!=null)request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));return mvc.perform(request).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().is(status)).andReturn();}
    private JsonNode data(MvcResult result)throws Exception{return json.readTree(result.getResponse().getContentAsString()).get("data");}
    private MockHttpSession setup()throws Exception{return (MockHttpSession)write(post("/api/auth/setup"),null,Map.of("password",PASSWORD),200).getRequest().getSession(false);}
    private MockHttpSession login(String username)throws Exception{return (MockHttpSession)write(post("/api/auth/login"),null,Map.of("username",username,"password",PASSWORD),200).getRequest().getSession(false);}
    private JsonNode create(MockHttpSession session,String provider)throws Exception{return data(write(post("/api/devices"),session,Map.of("providerCode",provider,"displayName",provider+" isolated fixture","enabled",true),201));}
    @Test void anonymousAndCsrfRequestsAreProtected()throws Exception{
        mvc.perform(get("/api/devices")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/setup").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("password",PASSWORD)))).andExpect(status().isForbidden());
        var session=setup();mvc.perform(post("/api/devices").session(session).contentType(MediaType.APPLICATION_JSON).content("{\"providerCode\":\"COROS\",\"displayName\":\"blocked\",\"enabled\":true}")).andExpect(status().isForbidden());
    }
    @Test void localSetupStoresHashRotatesSessionAndLogoutClearsAccess()throws Exception{
        mvc.perform(get("/api/auth/status")).andExpect(jsonPath("$.data.setupRequired").value(true));
        var before=csrf(null);String oldId=before.session().getId();
        var result=mvc.perform(post("/api/auth/setup").session(before.session()).header(before.header(),before.value()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("password",PASSWORD)))).andExpect(status().isOk()).andExpect(jsonPath("$.data.authenticated").value(true)).andReturn();
        var session=(MockHttpSession)result.getRequest().getSession(false);assertNotEquals(oldId,session.getId());assertTrue(encoder.matches(PASSWORD,users.selectById(1L).getPasswordHash()));assertFalse(result.getResponse().getContentAsString().contains("passwordHash"));
        mvc.perform(post("/api/devices").session(session).header(before.header(),before.value()).contentType(MediaType.APPLICATION_JSON).content("{\"providerCode\":\"COROS\",\"displayName\":\"old token\",\"enabled\":true}")).andExpect(status().isForbidden());
        write(post("/api/auth/logout"),session,null,200);mvc.perform(get("/api/devices")).andExpect(status().isUnauthorized());mvc.perform(get("/api/auth/status")).andExpect(jsonPath("$.data.setupRequired").value(false));
    }
    @Test void invalidPasswordAndRepeatedSetupDoNotOverwriteAccount()throws Exception{
        write(post("/api/auth/setup"),null,Map.of("password","short"),400);assertNull(users.selectById(1L).getPasswordHash());setup();String hash=users.selectById(1L).getPasswordHash();write(post("/api/auth/setup"),null,Map.of("password","another-password"),409);assertEquals(hash,users.selectById(1L).getPasswordHash());write(post("/api/auth/login"),null,Map.of("username","local","password","incorrect-password"),401);
    }
    @Test void fourSourcesHaveHonestStateAndCanBeFiltered()throws Exception{
        var session=setup();for(String code:new String[]{"COROS","GARMIN","FIT_FILE","LOCAL_IMPORT"}){var value=create(session,code);assertTrue(value.get("id").isTextual());assertTrue(value.get("lastSuccessfulSyncAt").isNull());assertEquals(code.equals("COROS")||code.equals("GARMIN")?"NOT_AUTHORIZED":"NOT_REQUIRED",value.get("authorizationStatus").asText());}
        mvc.perform(get("/api/devices").session(session)).andExpect(jsonPath("$.data.total").value(4)).andExpect(jsonPath("$.data.summary.authorized").value(0));
        mvc.perform(get("/api/devices?provider=COROS").session(session)).andExpect(jsonPath("$.data.total").value(1));mvc.perform(get("/api/devices?pageSize=0").session(session)).andExpect(status().isBadRequest());mvc.perform(get("/api/devices?provider=PRIVATE_API").session(session)).andExpect(status().isBadRequest());
    }
    @Test void updateConflictsAndForgedFieldsAreRejected()throws Exception{
        var session=setup();write(post("/api/devices"),session,Map.of("providerCode","COROS","displayName","forged","enabled",true,"authorizationStatus","AUTHORIZED"),400);
        var value=create(session,"COROS");String id=value.get("id").asText();var update=Map.of("displayName","updated","enabled",false,"version",0);
        write(put("/api/devices/"+id),session,update,200);write(put("/api/devices/"+id),session,update,409);
        write(put("/api/devices/"+id),session,Map.of("displayName","wrong source","enabled",true,"version",1,"providerCode","GARMIN"),400);
        mvc.perform(get("/api/devices/"+id).session(session)).andExpect(jsonPath("$.data.displayName").value("updated")).andExpect(jsonPath("$.data.connectionStatus").value("NOT_CONNECTED"));
    }
    @Test void blockedChecksAreIdempotentAndDeletionKeepsAudit()throws Exception{
        var session=setup();String id=create(session,"COROS").get("id").asText();String key=UUID.randomUUID().toString();
        var first=data(write(post("/api/devices/"+id+"/sync-check").header("Idempotency-Key",key),session,null,200));var second=data(write(post("/api/devices/"+id+"/sync-check").header("Idempotency-Key",key),session,null,200));assertFalse(first.get("allowed").asBoolean());assertEquals(first.get("logId"),second.get("logId"));
        write(post("/api/devices/"+id+"/sync").header("Idempotency-Key",UUID.randomUUID().toString()),session,null,409);
        mvc.perform(get("/api/device-sync-logs").session(session)).andExpect(jsonPath("$.data.total").value(2)).andExpect(jsonPath("$.data.records[0].status").value("BLOCKED")).andExpect(jsonPath("$.data.records[0].totalCount").isEmpty());
        write(delete("/api/devices/"+id+"?version=0"),session,null,200);mvc.perform(get("/api/devices/"+id).session(session)).andExpect(status().isNotFound());mvc.perform(get("/api/devices/"+id+"/sync-logs").session(session)).andExpect(jsonPath("$.data.total").value(2)).andExpect(jsonPath("$.data.records[0].deviceDeleted").value(true));
    }
    @Test void otherUsersCannotReadWriteOrRequestSync()throws Exception{
        var session=setup();String id=create(session,"COROS").get("id").asText();var other=new StudioUser();other.setId(2L);other.setUsername("other");other.setNickname("isolated other");other.setPasswordHash(encoder.encode(PASSWORD));users.insert(other);devices.create(2L,new DeviceDtos.Create("GARMIN","other fixture",null,null,true));var otherSession=login("other");
        mvc.perform(get("/api/devices").session(otherSession)).andExpect(jsonPath("$.data.total").value(1));mvc.perform(get("/api/devices/"+id).session(otherSession)).andExpect(status().isNotFound());write(delete("/api/devices/"+id+"?version=0"),otherSession,null,404);write(post("/api/devices/"+id+"/sync-check"),otherSession,null,404);mvc.perform(get("/api/device-sync-logs").session(otherSession)).andExpect(jsonPath("$.data.total").value(0));
    }
    @Test void autoSyncTriggerSkipsWithoutCurrentAuthorizedSource()throws Exception{
        var session=setup();
        var none=data(write(post("/api/devices/auto-sync"),session,null,200));
        assertFalse(none.get("triggered").asBoolean());assertEquals("SKIPPED",none.get("state").asText());
        create(session,"COROS");
        var unauthorized=data(write(post("/api/devices/auto-sync"),session,null,200));
        assertFalse(unauthorized.get("triggered").asBoolean());assertEquals("SKIPPED",unauthorized.get("state").asText());
        assertEquals("COROS",unauthorized.get("providerCode").asText());
        mvc.perform(get("/api/devices/auto-sync").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.state").value("SKIPPED"));
    }
    @Test void authorizationMetadataNeverLeaksCiphertext()throws Exception{
        var session=setup();String id=create(session,"COROS").get("id").asText();var stored=authorization.selectOne(new QueryWrapper<DeviceAuthorization>().eq("device_config_id",Long.valueOf(id)));stored.setAccessTokenCiphertext("isolated-test-envelope");authorization.updateById(stored);
        var result=mvc.perform(get("/api/devices/"+id+"/authorization").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("NOT_AUTHORIZED")).andExpect(jsonPath("$.data.hasCredentials").value(true)).andReturn();assertFalse(result.getResponse().getContentAsString().contains("isolated-test-envelope"));assertFalse(result.getResponse().getContentAsString().contains("accessTokenCiphertext"));
    }
    @Test void createDefaultsEnabledOnlyWhenNoEnabledSourceExists()throws Exception{
        var session=setup();
        var first=data(write(post("/api/devices"),session,Map.of("providerCode","COROS","displayName","first source"),201));
        assertTrue(first.get("enabled").asBoolean());
        var second=data(write(post("/api/devices"),session,Map.of("providerCode","GARMIN","displayName","second source"),201));
        assertFalse(second.get("enabled").asBoolean());
        mvc.perform(get("/api/devices").session(session)).andExpect(jsonPath("$.data.summary.enabled").value(1));
    }
}
