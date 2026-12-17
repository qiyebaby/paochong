package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.config.DatabasePathInitializer;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.system.entity.StudioUser;
import com.running.studio.system.mapper.StudioUserMapper;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;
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
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
@ContextConfiguration(initializers=DatabasePathInitializer.class)
class ActivityApiIntegrationTest {
    static final Path DIRECTORY=TestDatabase.directory();static final String DB_PASSWORD=UUID.randomUUID().toString();static final String PASSWORD=UUID.randomUUID().toString();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values){values.add("studio.data-directory",()->DIRECTORY.toString().replace('\\','/'));values.add("spring.datasource.password",()->DB_PASSWORD);}
    @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired JdbcTemplate jdbc;@Autowired RunningActivityMapper records;@Autowired StudioUserMapper users;@Autowired PasswordEncoder encoder;
    @BeforeEach void fixtures(){jdbc.update("DELETE FROM running_activity");jdbc.update("DELETE FROM sys_user WHERE id<>1");jdbc.update("UPDATE sys_user SET password_hash=NULL WHERE id=1");}
    record Token(MockHttpSession session,String header,String value){}
    Token csrf(MockHttpSession session)throws Exception{var request=get("/api/auth/csrf");if(session!=null)request.session(session);var result=mvc.perform(request).andExpect(status().isOk()).andReturn();var data=json.readTree(result.getResponse().getContentAsString()).get("data");return new Token((MockHttpSession)result.getRequest().getSession(false),data.get("headerName").asText(),data.get("token").asText());}
    MvcResult write(MockHttpServletRequestBuilder request,MockHttpSession session,Object body,int expected)throws Exception{var token=csrf(session);request.session(token.session()).header(token.header(),token.value());if(body!=null)request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));return mvc.perform(request).andExpect(status().is(expected)).andReturn();}
    MockHttpSession setup()throws Exception{return (MockHttpSession)write(post("/api/auth/setup"),null,Map.of("password",PASSWORD),200).getRequest().getSession(false);}
    JsonNode data(MvcResult result)throws Exception{return json.readTree(result.getResponse().getContentAsString()).get("data");}
    Map<String,Object> input(String name,String start,int meters,int seconds){var body=new LinkedHashMap<String,Object>();body.put("activityName",name);body.put("sportType","OUTDOOR_RUN");body.put("startTime",start);body.put("distanceM",meters);body.put("durationS",seconds);return body;}
    JsonNode create(MockHttpSession session,Map<String,Object> body)throws Exception{return data(write(post("/api/activities"),session,body,201));}
    @Test void authenticationAndCsrfRemainRequired()throws Exception{mvc.perform(get("/api/activities")).andExpect(status().isUnauthorized());var session=setup();mvc.perform(post("/api/activities").session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(input("fixture","2020-01-01T00:00:00Z",5000,1500)))).andExpect(status().isForbidden());}
    @Test void emptySummaryIsRealZeroAndManualRecordHasCalculatedPace()throws Exception{var session=setup();mvc.perform(get("/api/activities").session(session)).andExpect(jsonPath("$.data.summary.runCount").value(0)).andExpect(jsonPath("$.data.summary.distanceM").value(0)).andExpect(jsonPath("$.data.summary.durationS").value(0));var result=create(session,input(" fixture ","2020-01-01T00:00:00Z",5000,1500));assertEquals("MANUAL",result.get("providerCode").asText());assertEquals("fixture",result.get("activityName").asText());assertEquals(300,result.get("averagePaceSeconds").asDouble());assertTrue(result.get("averageHeartRate").isNull());assertTrue(result.get("vo2max").isNull());assertFalse(result.get("gpsAvailable").asBoolean());assertTrue(result.get("id").isTextual());}
    @Test void dateDistanceTypeAndMissingValueSortWork()throws Exception{var session=setup();create(session,input("A","2020-12-31T16:00:00Z",5000,1500));var b=input("B","2021-01-01T16:00:00Z",10000,1800);b.put("sportType","TRAIL_RUN");b.put("averageHeartRate",180);create(session,b);var c=input("C","2021-01-01T10:00:00Z",3000,1000);c.put("averageHeartRate",140);create(session,c);
        mvc.perform(get("/api/activities?start=2020-12-31T16:00:00Z&end=2021-01-01T16:00:00Z").session(session)).andExpect(jsonPath("$.data.total").value(2));
        mvc.perform(get("/api/activities?minDistanceM=4000&maxDistanceM=6000").session(session)).andExpect(jsonPath("$.data.total").value(1));mvc.perform(get("/api/activities?sportType=TRAIL_RUN").session(session)).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/api/activities?sort=PACE&direction=ASC").session(session)).andExpect(jsonPath("$.data.records[0].activityName").value("B"));mvc.perform(get("/api/activities?sort=HEART_RATE&direction=ASC").session(session)).andExpect(jsonPath("$.data.records[0].activityName").value("C")).andExpect(jsonPath("$.data.records[2].activityName").value("A"));mvc.perform(get("/api/activities?keyword=' OR 1=1").session(session)).andExpect(jsonPath("$.data.total").value(0));}
    @Test void unknownOriginInvalidDistanceAndBadFiltersAreRejected()throws Exception{var session=setup();var body=input("fake","2020-01-01T00:00:00Z",5000,1500);body.put("providerCode","GARMIN");write(post("/api/activities"),session,body,400);body.remove("providerCode");body.put("distanceM",0);write(post("/api/activities"),session,body,400);mvc.perform(get("/api/activities?sort=DROP_TABLE").session(session)).andExpect(status().isBadRequest());mvc.perform(get("/api/activities?minDistanceM=6000&maxDistanceM=4000").session(session)).andExpect(status().isBadRequest());mvc.perform(get("/api/activities?start=2021-01-02T00:00:00Z&end=2021-01-01T00:00:00Z").session(session)).andExpect(status().isBadRequest());}
    @Test void updateCanClearOptionalFieldsAndRejectsStaleVersion()throws Exception{var session=setup();var body=input("before","2020-01-01T00:00:00Z",5000,1500);body.put("averageHeartRate",150);body.put("movingDurationS",1200);String id=create(session,body).get("id").asText();var update=input("after","2020-01-01T00:00:00Z",3000,900);update.put("version",0);update.put("averageHeartRate",null);update.put("movingDurationS",null);var result=data(write(put("/api/activities/"+id),session,update,200));assertTrue(result.get("averageHeartRate").isNull());assertTrue(result.get("movingDurationS").isNull());assertEquals(300,result.get("averagePaceSeconds").asDouble());write(put("/api/activities/"+id),session,update,409);write(delete("/api/activities/"+id+"?version=0"),session,null,409);write(delete("/api/activities/"+id+"?version=1"),session,null,200);mvc.perform(get("/api/activities/"+id).session(session)).andExpect(status().isNotFound());assertTrue(records.selectById(Long.valueOf(id)).getDeleted());}
    @Test void missingImportedValuesStayUnknownAndAreNotEditable()throws Exception{var session=setup();var row=new RunningActivity();row.setUserId(1L);row.setProviderCode("GARMIN");row.setExternalActivityId("isolated-future-origin");row.setActivityName("isolated missing fields");row.setSportType("INDOOR_RUN");row.setStartTime(LocalDateTime.of(2020,1,1,0,0));row.setCreatedAt(row.getStartTime());row.setUpdatedAt(row.getStartTime());row.setVersion(0);row.setDeleted(false);records.insert(row);mvc.perform(get("/api/activities").session(session)).andExpect(jsonPath("$.data.summary.runCount").value(1)).andExpect(jsonPath("$.data.summary.distanceM").isEmpty()).andExpect(jsonPath("$.data.summary.durationS").isEmpty()).andExpect(jsonPath("$.data.records[0].averagePaceSeconds").isEmpty());var update=input("forged","2020-01-01T00:00:00Z",5000,1500);update.put("version",0);write(put("/api/activities/"+row.getId()),session,update,409);}
    @Test void otherUsersCannotReadEditOrDelete()throws Exception{var session=setup();String id=create(session,input("owned","2020-01-01T00:00:00Z",5000,1500)).get("id").asText();var other=new StudioUser();other.setId(2L);other.setUsername("other");other.setNickname("isolated other");other.setPasswordHash(encoder.encode(PASSWORD));users.insert(other);var otherSession=(MockHttpSession)write(post("/api/auth/login"),null,Map.of("username","other","password",PASSWORD),200).getRequest().getSession(false);mvc.perform(get("/api/activities").session(otherSession)).andExpect(jsonPath("$.data.total").value(0));mvc.perform(get("/api/activities/"+id).session(otherSession)).andExpect(status().isNotFound());write(delete("/api/activities/"+id+"?version=0"),otherSession,null,404);}
}
