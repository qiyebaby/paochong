package com.running.studio.club;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.TestDatabase;
import com.running.studio.config.DatabasePathInitializer;
import com.running.studio.security.LocalAccountService;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Batch 002：跑友编码唯一/稳定、搜索、共享默认与开关、club:access 权限门。 */
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @ContextConfiguration(initializers=DatabasePathInitializer.class)
class ClubIntegrationTest {
    static final Path DIRECTORY=TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values){values.add("studio.data-directory",()->DIRECTORY.toString().replace('\\','/'));values.add("spring.datasource.password",()->"isolated-club-tests");}
    @Autowired JdbcTemplate jdbc;@Autowired ObjectMapper json;@Autowired ClubService club;@Autowired ClubManagementService clubs;@Autowired LocalAccountService accounts;@Autowired MockMvc mvc;@Autowired PasswordEncoder passwords;

    @BeforeEach void clean(){
        for(String table:List.of("running_club_operation_log","running_club_invitation","running_club_application","running_club_member","running_club","running_data_sharing","running_activity","user_profile"))
            jdbc.update("DELETE FROM "+table);
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 2,'club-other','晨跑者' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=2)");
        jdbc.update("UPDATE sys_user SET nickname='跑虫',password_hash=?,enabled=TRUE,role='USER',permissions_custom=FALSE WHERE id=1",passwords.encode("club-password"));
        jdbc.update("UPDATE sys_user SET nickname='晨跑者',password_hash=?,enabled=TRUE,role='USER',permissions_custom=FALSE WHERE id=2",passwords.encode("club-password"));
        jdbc.update("DELETE FROM sys_user_permission WHERE user_id IN (1,2)");
        jdbc.update("DELETE FROM sys_setting WHERE setting_key LIKE 'club.create.%'");
    }

    @Test void runnerCodeIsGeneratedOnceUniqueAndStable(){
        String first=club.ensureRunnerCode(1L);
        assertTrue(first.matches("PC-[0-9A-F]{8}"),first);
        assertEquals(first,club.ensureRunnerCode(1L));
        assertEquals(first,club.me(1L).runnerCode());
        String other=club.ensureRunnerCode(2L);
        assertNotEquals(first,other);
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(DISTINCT runner_code) FROM user_profile WHERE runner_code IS NOT NULL",Long.class).longValue());
    }

    @Test void registerCreatesRunnerCodeImmediately(){
        var user=accounts.register("club-newcomer","新人跑者","club-password","club-password");
        String code=jdbc.queryForObject("SELECT runner_code FROM user_profile WHERE user_id=?",String.class,user.getId());
        assertNotNull(code);
        assertTrue(code.matches("PC-[0-9A-F]{8}"));
    }

    @Test void searchByCodeAndNicknameReturnsPublicFieldsOnly(){
        String mine=club.ensureRunnerCode(1L);
        String other=club.ensureRunnerCode(2L);
        var byCode=club.search(1L,other.toLowerCase());
        assertEquals(1,byCode.size());
        assertEquals("晨跑者",byCode.get(0).nickname());
        assertFalse(byCode.get(0).self());
        var byNickname=club.search(1L,"晨跑");
        assertEquals(1,byNickname.size());
        assertEquals(other,byNickname.get(0).runnerCode());
        assertTrue(club.search(1L,mine).get(0).self());
        assertTrue(club.search(1L,"不存在的人").isEmpty());
    }

    @Test void meStatsCountOnlyRunningActivities(){
        Instant now=Instant.now();
        insertActivity(101,1,"OUTDOOR_RUN",now.minusSeconds(86400),10000);
        insertActivity(102,1,"OUTDOOR_RUN",now.minusSeconds(40L*86400),20000);
        insertActivity(103,1,"CYCLING",now.minusSeconds(86400),50000);
        var me=club.me(1L);
        assertEquals(0,new BigDecimal("10000").compareTo(me.last30DistanceM()));
        assertEquals(0,new BigDecimal("30000").compareTo(me.totalDistanceM()));
        assertEquals(0,me.joinedClubCount());
        assertEquals(0,me.createdClubCount());
    }

    void insertActivity(long id,long user,String sport,Instant start,double distanceM){
        jdbc.update("INSERT INTO running_activity(id,user_id,provider_code,external_activity_id,sport_type,activity_name,start_time,distance_m,created_at,updated_at) VALUES(?,?,'LOCAL_IMPORT',?,?,?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                id,user,"club-test-"+id,sport,"测试运动",java.sql.Timestamp.from(start),distanceM);
    }

    @Test void sharingDefaultsHideGpsAndUpdatePersists(){
        var defaults=club.sharing(1L);
        assertTrue(defaults.shareActivity());
        assertTrue(defaults.shareHistory());
        assertFalse(defaults.shareGps());
        assertFalse(defaults.shareHeartRate());
        var updated=club.updateSharing(1L,new ClubService.Sharing(true,true,true,false,true,true));
        assertTrue(updated.shareGps());
        assertTrue(club.sharing(1L).shareDetail());
        assertFalse(club.sharing(2L).shareGps());
    }

    ClubManagementService.ClubInput input(String name){
        return new ClubManagementService.ClubInput(name,null,"一起晨跑","上海 · 浦东","GENERAL","APPROVAL","周二集合");
    }

    @Test void eligibilityUsesConfigurableThresholdAndMaxOwned(){
        Instant now=Instant.now();
        insertActivity(201,1,"OUTDOOR_RUN",now.minusSeconds(86400),60000);
        var blocked=clubs.eligibility(1L);
        assertFalse(blocked.eligible());
        assertTrue(blocked.reason().contains("100"),blocked.reason());
        assertThrows(com.running.studio.common.ApiException.class,()->clubs.create(1L,input("清晨跑团")));
        // 后台把门槛改到 50km 后立即生效（不写死）。
        jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.min-distance-km','50' FROM sys_setting");
        assertTrue(clubs.eligibility(1L).eligible());
        var created=clubs.create(1L,input("清晨跑团"));
        assertTrue(created.clubCode().matches("CLUB-[0-9A-F]{8}"),created.clubCode());
        assertEquals("OWNER",created.myRole());
        assertEquals(1,created.memberCount());
        // 每人最多建 1 个：第二个被拦，原因明确。
        var second=clubs.eligibility(1L);
        assertFalse(second.eligible());
        assertTrue(second.reason().contains("最多创建 1 个"),second.reason());
        assertThrows(com.running.studio.common.ApiException.class,()->clubs.create(1L,input("第二个跑团")));
    }

    @Test void browseMineDetailAndOwnerOnlyUpdate(){
        Instant now=Instant.now();
        insertActivity(301,1,"OUTDOOR_RUN",now.minusSeconds(3600),120000);
        insertActivity(302,2,"OUTDOOR_RUN",now.minusSeconds(3600),8000);
        var created=clubs.create(1L,input("清晨跑团"));
        long clubId=Long.parseLong(created.id());
        // 广场：搜索、地区筛选、规模筛选、分页与统计。
        var page=clubs.browse(2L,"清晨","ALL",null,null,1,12);
        assertEquals(1,page.total());
        assertEquals("跑虫",page.records().get(0).ownerNickname());
        assertEquals(0,new BigDecimal("120000").compareTo(page.records().get(0).monthDistanceM()));
        assertEquals(1,clubs.browse(2L,null,"HOT","上海 · 浦东","SMALL",1,12).total());
        assertEquals(0,clubs.browse(2L,null,"ALL","北京",null,1,12).total());
        assertEquals(List.of("上海 · 浦东"),clubs.regions(2L));
        // 我的跑团与详情。
        assertEquals(1,clubs.mine(1L).created().size());
        assertTrue(clubs.mine(1L).joined().isEmpty());
        assertTrue(clubs.mine(2L).created().isEmpty());
        var detail=clubs.detail(2L,clubId);
        assertEquals("NONE",detail.joinStatus());
        assertEquals(1,detail.monthActiveMembers());
        // 非团长不能改资料；团长可以。
        assertThrows(com.running.studio.common.ApiException.class,()->clubs.update(2L,clubId,input("被改名")));
        var updated=clubs.update(1L,clubId,new ClubManagementService.ClubInput("清晨跑团·升级",null,"新简介","上海 · 徐汇","CITY","PUBLIC","新公告"));
        assertEquals("清晨跑团·升级",updated.name());
        assertEquals("PUBLIC",clubs.detail(2L,clubId).joinType());
        assertThrows(com.running.studio.common.ApiException.class,()->clubs.detail(2L,999999L));
    }

    MockHttpSession login(String name)throws Exception{
        var response=mvc.perform(get("/api/auth/csrf")).andReturn();
        var token=json.readTree(response.getResponse().getContentAsString()).path("data");
        var session=(MockHttpSession)response.getRequest().getSession();
        var logged=mvc.perform(post("/api/auth/login").session(session).header(token.path("headerName").asText(),token.path("token").asText())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("username",name,"password","club-password"))))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession)logged.getRequest().getSession();
    }

    @Test void clubHttpRequiresClubAccessPermission()throws Exception{
        mvc.perform(get("/api/club/me")).andExpect(status().isUnauthorized());
        var local=login("local");
        mvc.perform(get("/api/club/me").session(local)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.runnerCode").value(org.hamcrest.Matchers.matchesPattern("PC-[0-9A-F]{8}")))
                .andExpect(jsonPath("$.data.sharing.shareGps").value(false));
        // 自定义权限用户未分配 club:access 时后端拒绝（后台可再分配）。
        jdbc.update("UPDATE sys_user SET permissions_custom=TRUE,auth_version=auth_version+1 WHERE id=2");
        jdbc.update("INSERT INTO sys_user_permission(user_id,permission_code) VALUES(2,'running:access')");
        var other=login("club-other");
        mvc.perform(get("/api/club/me").session(other)).andExpect(status().isForbidden());
        jdbc.update("INSERT INTO sys_user_permission(user_id,permission_code) VALUES(2,'club:access')");
        jdbc.update("UPDATE sys_user SET auth_version=auth_version+1 WHERE id=2");
        var granted=login("club-other");
        mvc.perform(get("/api/club/me").session(granted)).andExpect(status().isOk());
    }
}
