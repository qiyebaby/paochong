package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.config.DatabasePathInitializer;
import com.running.studio.integration.huawei.HuaweiTrainingCampClient;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 华为训练营粘贴连接全流程：连接→已连接→同步最新5条→断开清除→未连接。 */
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
@ContextConfiguration(initializers=DatabasePathInitializer.class)
class HuaweiTrainingCampFlowIntegrationTest {
    private static final Path DIRECTORY=TestDatabase.directory();
    private static final String DB_PASSWORD="test-db-"+UUID.randomUUID();
    private static final String PASSWORD="Test-"+UUID.randomUUID();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry v){
        v.add("studio.data-directory",()->DIRECTORY.toString().replace('\\','/'));
        v.add("spring.datasource.password",()->DB_PASSWORD);
        v.add("STUDIO_CREDENTIAL_KEY",()->Base64.getEncoder().encodeToString(new byte[32]));
    }
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
    @MockBean HuaweiTrainingCampClient client;
    @BeforeEach void reset(){
        jdbc.update("DELETE FROM provider_sync_log"); jdbc.update("DELETE FROM running_activity");
        jdbc.update("DELETE FROM sys_setting WHERE setting_key LIKE 'huawei.trainingcamp.%'");
        jdbc.update("DELETE FROM user_device_config"); jdbc.update("DELETE FROM sys_user WHERE id<>1");
        jdbc.update("UPDATE sys_user SET password_hash=NULL WHERE id=1");
    }
    record Token(MockHttpSession session,String header,String value){}
    private Token csrf(MockHttpSession s)throws Exception{
        var r=get("/api/auth/csrf"); if(s!=null)r.session(s);
        var result=mvc.perform(r).andExpect(status().isOk()).andReturn();
        var d=json.readTree(result.getResponse().getContentAsString()).get("data");
        return new Token((MockHttpSession)result.getRequest().getSession(false),d.get("headerName").asText(),d.get("token").asText());
    }
    private MvcResult write(MockHttpServletRequestBuilder r,MockHttpSession s,Object body,int status)throws Exception{
        var t=csrf(s); r.session(t.session()).header(t.header(),t.value());
        if(body!=null)r.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(r).andExpect(status().is(status)).andReturn();
    }
    private JsonNode data(MvcResult r)throws Exception{return json.readTree(r.getResponse().getContentAsString()).get("data");}
    private JsonNode getData(MockHttpSession s,String url)throws Exception{
        return json.readTree(mvc.perform(get(url).session(s)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("data");
    }

    @Test void pasteConnectStatusSyncDisconnectFlow()throws Exception{
        long now=System.currentTimeMillis();
        var record=new HuaweiTrainingCampClient.TcRecord("a1",56,now-3600_000,now-1800_000,1800L,
            5000.0,300.0,20.0,18.0,5200L,150,170,360.0,48.0,80.0);
        when(client.queryRecords(any(),anyLong(),anyLong(),anyInt())).thenReturn(List.of(record));
        when(client.queryDetail(any(),any())).thenReturn(Map.of());

        var session=(MockHttpSession)write(post("/api/auth/setup"),null,Map.of("password",PASSWORD),200)
            .getRequest().getSession(false);
        String deviceId=data(write(post("/api/devices"),session,
            Map.of("providerCode","HUAWEI","displayName","huawei fixture","enabled",true),201)).get("id").asText();
        String base="/api/devices/"+deviceId+"/huawei/trainingcamp";
        assertFalse(getData(session,base+"/status").get("hasCredentials").asBoolean());

        // 粘贴整段请求头（含超长 Cookie，旧版密文超 VARCHAR(2000) 保存失败）
        String headers="Authorization: Bearer "+("x".repeat(600))+"\nx-client-id: client-1\nx-version: HealthKit 1.0\nCookie: "
            +("session="+("y".repeat(3000)));
        var connected=data(write(post(base+"/connect"),session,Map.of("headers",headers),200));
        assertTrue(connected.get("hasCredentials").asBoolean());
        var status=getData(session,base+"/status");
        assertTrue(status.get("hasCredentials").asBoolean());
        assertEquals("CONNECTED",status.get("state").asText());

        var synced=data(write(post(base+"/sync"),session,Map.of("limit",5),200));
        assertEquals(1,synced.get("received").asInt());
        assertEquals(1,synced.get("created").asInt());
        // 重复同步去重
        assertEquals(1,data(write(post(base+"/sync"),session,Map.of("limit",5),200)).get("existing").asInt());

        write(post(base+"/disconnect"),session,Map.of(),200);
        var cleared=getData(session,base+"/status");
        assertFalse(cleared.get("hasCredentials").asBoolean());
        assertEquals("NONE",cleared.get("state").asText());
    }
}
