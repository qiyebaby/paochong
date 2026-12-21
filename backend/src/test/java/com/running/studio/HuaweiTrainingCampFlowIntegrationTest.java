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
        var oldRecord=new HuaweiTrainingCampClient.TcRecord("a0",56,now-10L*86_400_000,now-10L*86_400_000+1800_000,1800L,
            5000.0,300.0,20.0,18.0,5200L,150,170,360.0,48.0,80.0);
        // 模拟真实接口：limit>100 返回空（此前按天传 500 拉 0 条），且按时间窗过滤
        when(client.queryRecords(any(),anyLong(),anyLong(),anyInt())).thenAnswer(inv->{
            long start=inv.getArgument(1), end=inv.getArgument(2); int limit=inv.getArgument(3);
            if(limit>100) return List.of();
            return List.of(record,oldRecord).stream()
                .filter(r->r.startMs()>=start&&r.startMs()<=end).limit(limit).toList();
        });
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

        // 外层设备卡状态须认训练营凭证：已连接/已授权
        var devices=getData(session,"/api/devices?page=1&pageSize=20");
        var card=devices.get("records").get(0);
        assertEquals("CONNECTED",card.get("connectionStatus").asText());
        assertEquals("AUTHORIZED",card.get("authorizationStatus").asText());
        // 按天拉取：最近 7 天只应拉到 1 天前的记录，10 天前的不在范围内
        var byDays=data(write(post(base+"/sync"),session,Map.of("days",7),200));
        assertEquals(1,byDays.get("received").asInt());
        var synced=data(write(post(base+"/sync"),session,Map.of("limit",5),200));
        assertEquals(2,synced.get("received").asInt());
        assertEquals(1,synced.get("created").asInt());
        assertEquals(1,synced.get("existing").asInt());
        // 重复同步去重
        assertEquals(2,data(write(post(base+"/sync"),session,Map.of("limit",5),200)).get("existing").asInt());

        assertEquals("乳酸阈值",jdbc.queryForObject(
            "SELECT training_label FROM running_activity WHERE external_activity_id='hwtc-a1'",String.class));
        // 存量记录库里无标签（推导上线前同步）时，列表读时推导补齐，不必重新同步
        jdbc.update("UPDATE running_activity SET training_code=NULL,training_kind=NULL,"
            +"training_label=NULL,training_label_en=NULL WHERE external_activity_id='hwtc-a1'");
        var list=getData(session,"/api/activities?provider=HUAWEI");
        boolean labeled=false;
        for(var item:list.get("records"))
            if("乳酸阈值".equals(item.path("trainingLabel").asText())) labeled=true;
        assertTrue(labeled,"列表应读时推导华为训练标签");
        write(post(base+"/disconnect"),session,Map.of(),200);
        var cleared=getData(session,base+"/status");
        assertFalse(cleared.get("hasCredentials").asBoolean());
        assertEquals("NONE",cleared.get("state").asText());
    }
}
