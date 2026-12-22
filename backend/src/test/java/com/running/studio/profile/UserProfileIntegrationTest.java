package com.running.studio.profile;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.TestDatabase;
import com.running.studio.common.ApiException;
import com.running.studio.config.DatabasePathInitializer;
import com.running.studio.device.dto.DeviceDtos;
import com.running.studio.device.service.DeviceService;
import com.running.studio.integration.coros.*;
import com.running.studio.security.LocalAccountService;
import com.running.studio.system.service.*;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @ContextConfiguration(initializers=DatabasePathInitializer.class)
class UserProfileIntegrationTest {
    static final Path DIRECTORY=TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values){values.add("studio.data-directory",()->DIRECTORY.toString().replace('\\','/'));values.add("spring.datasource.password",()->"isolated-profile-tests");}
    @Autowired JdbcTemplate jdbc;@Autowired ObjectMapper json;@Autowired UserProfileService profiles;@Autowired ProfileDataMapper mapper;@Autowired MockMvc mvc;@Autowired PasswordEncoder passwords;@Autowired DeviceService devices;@Autowired CorosRepository snapshots;@Autowired DatabaseBackupService backups;@Autowired DatabaseRecoveryService recovery;
    @BeforeEach void clean(){for(String table:List.of("user_profile_sync","user_profile","coros_data_snapshot","coros_login_session","provider_sync_log","device_authorization","user_device_config"))jdbc.update("DELETE FROM "+table);jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 2,'profile-other','Other' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=2)");jdbc.update("UPDATE sys_user SET nickname='跑虫',password_hash=?,enabled=TRUE WHERE id=1",passwords.encode("profile-password"));jdbc.update("UPDATE sys_user SET nickname='Other',password_hash=?,enabled=TRUE WHERE id=2",passwords.encode("profile-password"));}
    UserProfileService.Write write(String nickname,Integer age,BigDecimal weight,String avatar,int version,List<String> fields){return new UserProfileService.Write(nickname,avatar,age,weight,null,version,fields);}
    @Test void absentProfileUsesDefaultNameAndOptionalAvatar(){var value=profiles.get(1L);assertEquals("跑虫",value.nickname());assertNull(value.avatar());assertEquals(List.of("nickname","birthYear","weightKg","maxHeartRate","restingHeartRate"),value.missingFields());assertFalse(value.syncing());assertEquals("Other",profiles.get(2L).nickname());}
    @Test void manualFieldsAndManualClearingSurviveDeviceRefresh(){profiles.applyDevice(1L,new ProfileDataMapper.Data("设备昵称",null,30,null,new BigDecimal("70"),"设备签名"));var initial=profiles.get(1L);profiles.save(1L,write("我的昵称",32,new BigDecimal("72"),null,initial.version(),List.of("nickname","birthYear","weightKg")));profiles.applyDevice(1L,new ProfileDataMapper.Data("新设备昵称",null,33,null,new BigDecimal("80"),"新签名"));var saved=profiles.get(1L);assertEquals("我的昵称",saved.nickname());assertEquals(32,saved.age());assertEquals(0,new BigDecimal("72").compareTo(saved.weightKg()));assertEquals("设备签名",saved.signature());assertEquals(List.of("maxHeartRate","restingHeartRate"),saved.missingFields());profiles.save(1L,write(null,null,null,null,saved.version(),List.of("age")));profiles.applyDevice(1L,new ProfileDataMapper.Data(null,null,40,LocalDate.of(1990,1,1),null,null));assertNull(profiles.get(1L).age());assertNull(profiles.get(2L).weightKg());}
    @Test void editingOnlyNicknameKeepsDeviceBirthdayAndUneditedFields(){profiles.applyDevice(1L,new ProfileDataMapper.Data(null,null,null,LocalDate.of(1990,6,1),new BigDecimal("66.5"),null));var initial=profiles.get(1L);profiles.save(1L,write("跑虫",null,null,null,initial.version(),List.of("nickname")));var value=profiles.get(1L);assertNotNull(value.age());assertEquals("COROS",value.sources().get("birthYear"));assertEquals(1990,value.birthYear());assertEquals(6,value.birthMonth());assertFalse(value.birthApprox());assertEquals(List.of("maxHeartRate","restingHeartRate"),value.missingFields());}
    @Test void weeklyReminderIsAtomicAcrossSessionsAndResetsAfterSevenDays(){var today=new UserProfileService(jdbc,json,Clock.fixed(Instant.parse("2026-12-17T01:00:00Z"),ZoneOffset.UTC));var sameDay=new UserProfileService(jdbc,json,Clock.fixed(Instant.parse("2026-12-17T15:59:00Z"),ZoneOffset.UTC));var nextDay=new UserProfileService(jdbc,json,Clock.fixed(Instant.parse("2026-12-17T16:00:00Z"),ZoneOffset.UTC));var sixDaysLater=new UserProfileService(jdbc,json,Clock.fixed(Instant.parse("2026-12-23T01:00:00Z"),ZoneOffset.UTC));var sevenDaysLater=new UserProfileService(jdbc,json,Clock.fixed(Instant.parse("2026-12-24T01:00:00Z"),ZoneOffset.UTC));assertTrue(today.claimReminder(1L));assertFalse(sameDay.claimReminder(1L));assertFalse(nextDay.claimReminder(1L));assertFalse(sixDaysLater.claimReminder(1L));assertTrue(sevenDaysLater.claimReminder(1L));assertTrue(today.claimReminder(2L));var initial=profiles.get(1L);profiles.save(1L,new UserProfileService.Write("跑虫",null,36,new BigDecimal("70"),null,185,55,null,initial.version(),List.of("nickname","birthYear","weightKg","maxHeartRate","restingHeartRate")));assertTrue(profiles.get(1L).missingFields().isEmpty());assertFalse(new UserProfileService(jdbc,json,Clock.fixed(Instant.parse("2027-01-20T01:00:00Z"),ZoneOffset.UTC)).claimReminder(1L));}
    @Test void avatarsAreValidatedAndStaleEditsRejected()throws Exception{var bytes=new java.io.ByteArrayOutputStream();ImageIO.write(new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",bytes);String avatar="data:image/png;base64,"+Base64.getEncoder().encodeToString(bytes.toByteArray());var initial=profiles.get(1L);var saved=profiles.save(1L,write(null,null,null,avatar,initial.version(),List.of("avatar")));assertEquals(avatar,saved.avatar());assertEquals(409,assertThrows(ApiException.class,()->profiles.save(1L,write("stale",null,null,null,initial.version(),List.of("nickname")))).getStatus());assertEquals(400,assertThrows(ApiException.class,()->profiles.save(1L,write(null,null,null,"data:image/svg+xml;base64,PHN2Zz4=",saved.version(),List.of("avatar")))).getStatus());}
    MockHttpSession login(String name)throws Exception{var response=mvc.perform(get("/api/auth/csrf")).andReturn();var token=json.readTree(response.getResponse().getContentAsString()).path("data");var session=(MockHttpSession)response.getRequest().getSession();var logged=mvc.perform(post("/api/auth/login").session(session).header(token.path("headerName").asText(),token.path("token").asText()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("username",name,"password","profile-password")))).andExpect(status().isOk()).andReturn();return (MockHttpSession)logged.getRequest().getSession();}
    @Test void profileHttpRequiresAuthenticationCsrfAndCurrentOwner()throws Exception{mvc.perform(get("/api/profile")).andExpect(status().isUnauthorized());var local=login("local");mvc.perform(get("/api/profile").session(local)).andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value("1"));mvc.perform(put("/api/profile").session(local).contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"Mine\",\"version\":0}")).andExpect(status().isForbidden());var response=mvc.perform(get("/api/auth/csrf").session(local)).andReturn();var token=json.readTree(response.getResponse().getContentAsString()).path("data");mvc.perform(put("/api/profile").session(local).header(token.path("headerName").asText(),token.path("token").asText()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(write("Mine",35,new BigDecimal("70"),null,0,List.of("nickname","birthYear","weightKg"))))).andExpect(status().isOk()).andExpect(jsonPath("$.data.nickname").value("Mine"));var other=login("profile-other");mvc.perform(get("/api/profile").session(other)).andExpect(jsonPath("$.data.nickname").value("Other")).andExpect(jsonPath("$.data.age").isEmpty());}
    @Test void schema8ProfileBackupRestoresWithOriginalOwners()throws Exception{profiles.save(1L,write("持久资料",36,new BigDecimal("70"),null,0,List.of("nickname","birthYear","weightKg")));assertEquals("16",jdbc.queryForObject("SELECT setting_value FROM sys_setting WHERE setting_key='schema.version'",String.class));assertTrue(java.nio.file.Files.exists(recovery.verify(backups.createSnapshot()).resolve("ai_running_studio.mv.db")));assertEquals("持久资料",profiles.get(1L).nickname());}
    @Test void officialFieldsRequireExplicitUnitsAndNeverGuessAgeFromOtherNumbers()throws Exception{var data=mapper.map(json.readTree("{\"content\":[{\"type\":\"text\",\"text\":\"Nickname: Device Runner\\nWeight: 154 lbs\\nBirthday: 1990-06-01\"}]}"));assertEquals("Device Runner",data.nickname());assertEquals(new BigDecimal("69.85"),data.weightKg());assertEquals(LocalDate.of(1990,6,1),data.birthday());assertNull(mapper.map(json.readTree("{\"weight\":70000,\"height\":175,\"fitnessAge\":25}")).weightKg());assertNull(mapper.map(json.readTree("{\"height\":175,\"fitnessAge\":25}")).age());}
    @Test void loginBackgroundSyncUsesAuthorizedSourceAndDailyLease()throws Exception{long device=Long.parseLong(devices.create(1L,new DeviceDtos.Create("COROS","profile fixture",null,null,true)).id());var bindings=mock(CorosSyncRepository.class);when(bindings.authorized()).thenReturn(List.of(new long[]{1,device}));var accounts=mock(LocalAccountService.class);when(accounts.canSync(1L)).thenReturn(true);var coros=mock(CorosService.class);when(coros.invoke(eq(1L),eq(device),eq("queryUserInfo"),anyMap())).thenReturn(json.readTree("{\"structuredContent\":{\"nickname\":\"Device\",\"weightKg\":70,\"birthday\":\"1990-06-01\"}}"));var worker=new ProfileSyncWorker(profiles,mapper,coros,snapshots,bindings,accounts,jdbc,json);try{worker.synchronize(1L);worker.synchronize(1L);assertEquals("Device",profiles.get(1L).nickname());assertNotNull(profiles.get(1L).weightKg());assertNull(profiles.get(2L).weightKg());verify(coros,times(1)).invoke(eq(1L),eq(device),eq("queryUserInfo"),anyMap());}finally{worker.stop();}}
    @Test void birthYearMonthComputesAgeDynamicallyAndValidates(){
        var fixed=new UserProfileService(jdbc,json,Clock.fixed(Instant.parse("2026-12-22T01:00:00Z"),ZoneOffset.UTC));
        var initial=fixed.get(1L);
        var saved=fixed.save(1L,new UserProfileService.Write(null,null,null,null,null,null,null,null,initial.version(),List.of("birthYear"),1990,6));
        assertEquals(36,saved.age());assertEquals(1990,saved.birthYear());assertEquals(6,saved.birthMonth());assertFalse(saved.birthApprox());
        // 同一出生年月，次年自动长一岁，不用手改
        var nextYear=new UserProfileService(jdbc,json,Clock.fixed(Instant.parse("2027-12-22T01:00:00Z"),ZoneOffset.UTC));
        assertEquals(37,nextYear.get(1L).age());
        // 生日月未到时少一岁；只填年按年份差近似
        assertEquals(35,BirthAge.ageOn(1990,6,LocalDate.of(2026,5,31)));
        assertEquals(36,BirthAge.ageOn(1990,null,LocalDate.of(2026,1,1)));
        assertNull(BirthAge.ageOn(2026,12,LocalDate.of(2026,12,22)));
        assertFalse(BirthAge.valid(1800,null,LocalDate.of(2026,12,22)));
        assertFalse(BirthAge.valid(2030,null,LocalDate.of(2026,12,22)));
        assertFalse(BirthAge.valid(null,6,LocalDate.of(2026,12,22)));
        // 旧客户端只传 age：换算近似出生年并标注
        var legacy=fixed.save(1L,write(null,30,null,null,saved.version(),List.of("age")));
        assertEquals(1996,legacy.birthYear());assertNull(legacy.birthMonth());assertTrue(legacy.birthApprox());assertEquals(30,legacy.age());
        // 不合理出生年拒绝
        assertEquals(400,assertThrows(ApiException.class,()->fixed.save(1L,new UserProfileService.Write(null,null,null,null,null,null,null,null,legacy.version(),List.of("birthYear"),1800,null))).getStatus());
    }
    @Test void disabledAccountDoesNotReadProvider(){var accounts=mock(LocalAccountService.class);var coros=mock(CorosService.class);var bindings=mock(CorosSyncRepository.class);var worker=new ProfileSyncWorker(profiles,mapper,coros,snapshots,bindings,accounts,jdbc,json);try{worker.synchronize(1L);verifyNoInteractions(coros,bindings);}finally{worker.stop();}}
}
