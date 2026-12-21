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
    @Autowired JdbcTemplate jdbc;@Autowired ObjectMapper json;@Autowired ClubService club;@Autowired ClubManagementService clubs;@Autowired ClubMemberService members;@Autowired ClubActivityService clubActivities;@Autowired ClubStatsService stats;@Autowired RunnerFriendService friends;@Autowired com.running.studio.admin.club.AdminClubService adminClubs;@Autowired LocalAccountService accounts;@Autowired MockMvc mvc;@Autowired PasswordEncoder passwords;

    @BeforeEach void clean(){
        for(String table:List.of("running_runner_friend","running_club_read_state","running_club_operation_log","running_club_invitation","running_club_application","running_club_member","running_club","running_activity_visibility","running_activity_route","running_data_sharing","running_activity","user_profile"))
            jdbc.update("DELETE FROM "+table);
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 2,'club-other','晨跑者' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=2)");
        jdbc.update("UPDATE sys_user SET nickname='跑虫',password_hash=?,enabled=TRUE,role='USER',permissions_custom=FALSE WHERE id=1",passwords.encode("club-password"));
        jdbc.update("UPDATE sys_user SET nickname='晨跑者',password_hash=?,enabled=TRUE,role='USER',permissions_custom=FALSE WHERE id=2",passwords.encode("club-password"));
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 3,'club-third','夜跑者' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=3)");
        jdbc.update("UPDATE sys_user SET nickname='夜跑者',password_hash=?,enabled=TRUE,role='USER',permissions_custom=FALSE WHERE id=3",passwords.encode("club-password"));
        jdbc.update("DELETE FROM sys_user_permission WHERE user_id IN (1,2,3)");
        jdbc.update("UPDATE sys_user SET is_ai=FALSE WHERE id IN (1,2,3)");
        // 旧用例默认有创建权限；权限细分用例会自行移除验证默认不授予。
        jdbc.update("INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','club:create' WHERE NOT EXISTS(SELECT 1 FROM sys_role_permission WHERE role_code='USER' AND permission_code='club:create')");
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
        insertActivity(id,user,"COROS",sport,start,distanceM);
    }

    void insertActivity(long id,long user,String provider,String sport,Instant start,double distanceM){
        jdbc.update("INSERT INTO running_activity(id,user_id,provider_code,external_activity_id,sport_type,activity_name,start_time,distance_m,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                id,user,provider,"club-test-"+id,sport,"测试运动",java.sql.Timestamp.from(start),distanceM);
    }

    @Test void runnerFriendRequestAcceptRejectRemoveAndHomepage(){
        club.ensureRunnerCode(1L);club.ensureRunnerCode(2L);club.ensureRunnerCode(3L);
        insertActivity(201,2,"OUTDOOR_RUN",Instant.now().minusSeconds(86400),12000);
        insertActivity(202,2,"OUTDOOR_RUN",Instant.now().minusSeconds(40L*86400),9000);
        // 申请 -> 对方收到 -> 重复申请拦截 -> 接受 -> 双方列表可见
        assertEquals("PENDING",friends.request(1L,2L).status());
        assertEquals(1,friends.incomingCount(2L));
        assertEquals("PENDING_IN",friends.incoming(2L).get(0).relation());
        assertEquals("PENDING_OUT",friends.search(1L,"晨跑").get(0).relation());
        assertThrows(Exception.class,()->friends.request(1L,2L));
        long requestId=Long.parseLong(friends.incoming(2L).get(0).requestId());
        assertEquals("ACCEPTED",friends.respond(2L,requestId,true).status());
        assertEquals(1,friends.list(1L,"",1,10).total());
        assertEquals(1,friends.list(2L,"跑虫",1,10).total());
        assertEquals(0,friends.list(1L,"不存在",1,10).total());
        assertEquals("FRIEND",friends.search(1L,"晨跑").get(0).relation());
        // 主页遵循共享：默认共享可见跑量与最近记录，关闭后不可见
        var home=friends.homepage(1L,2L);
        assertTrue(home.shared());assertEquals(30,home.historyDays());
        assertEquals(1,home.runCount());assertEquals(1,home.recent().size()); // 默认30天过滤40天前记录
        club.updateSharing(2L,new ClubService.Sharing(true,true,false,false,false,true,0));
        var allHome=friends.homepage(1L,2L,1,1);
        assertEquals(2,allHome.runCount());assertEquals(2,allHome.recentTotal());assertEquals(1,allHome.recent().size());
        assertEquals(1,friends.homepage(1L,2L,2,1).recent().size()); // 分页第二页
        club.updateSharing(2L,new ClubService.Sharing(true,true,false,false,false,true,7));
        assertEquals(1,friends.homepage(1L,2L).runCount());
        club.updateSharing(2L,new ClubService.Sharing(false,true,false,false,false,true));
        var hidden=friends.homepage(1L,2L);
        assertFalse(hidden.shared());assertNull(hidden.totalDistanceM());assertTrue(hidden.recent().isEmpty());
        club.updateSharing(2L,new ClubService.Sharing(true,true,false,false,false,true));
        // 删除后可重新申请；拒绝后也可重新申请；撤回生效
        assertEquals("NONE",friends.remove(1L,2L).status());
        assertEquals(0,friends.list(1L,"",1,10).total());
        friends.request(1L,2L);
        long again=Long.parseLong(friends.incoming(2L).get(0).requestId());
        assertEquals("REJECTED",friends.respond(2L,again,false).status());
        assertEquals("PENDING",friends.request(2L,1L).status());
        assertEquals("NONE",friends.cancel(2L,1L).status());
        // 互申请直接成为跑友；不能加自己
        friends.request(1L,3L);
        assertEquals("ACCEPTED",friends.request(3L,1L).status());
        assertThrows(Exception.class,()->friends.request(1L,1L));
    }

    @Test void sharingDefaultsHideGpsAndUpdatePersists(){
        var defaults=club.sharing(1L);
        assertTrue(defaults.shareActivity());
        assertTrue(defaults.shareHistory());
        assertEquals(30,defaults.shareHistoryDays()); // 历史共享默认最近30天
        assertFalse(defaults.shareGps());
        assertFalse(defaults.shareHeartRate());
        // 旧客户端只传布尔位不传天数：保持默认30天，不能翻成全部历史
        assertEquals(30,club.updateSharing(1L,new ClubService.Sharing(true,false,false,false,false,true)).shareHistoryDays());
        var updated=club.updateSharing(1L,new ClubService.Sharing(true,true,true,false,true,true,90));
        assertTrue(updated.shareGps());assertEquals(90,updated.shareHistoryDays());
        assertThrows(com.running.studio.common.ApiException.class,
            ()->club.updateSharing(1L,new ClubService.Sharing(true,true,true,false,true,true,5)));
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

    @Test void createPermissionManualExclusionAiAndAutoGrant(){
        Instant now=Instant.now();
        // 无 club:create 权限：即使手表同步跑量达标也不能创建（默认不授予）。
        jdbc.update("DELETE FROM sys_role_permission WHERE role_code='USER' AND permission_code='club:create'");
        insertActivity(211,1,"COROS","OUTDOOR_RUN",now.plusSeconds(60),120000);
        var noPermission=clubs.eligibility(1L);
        assertFalse(noPermission.hasCreatePermission());
        assertFalse(noPermission.eligible());
        assertTrue(noPermission.reason().contains("创建跑团权限"),noPermission.reason());
        assertThrows(com.running.studio.common.ApiException.class,()->clubs.create(1L,input("无权限跑团")));
        // 有权限但跑量全是手动导入：不计入资格；补手表同步后达标可建。
        jdbc.update("UPDATE sys_user SET permissions_custom=TRUE WHERE id=2");
        for(String permission:List.of("running:access","club:access","club:create"))
            jdbc.update("INSERT INTO sys_user_permission(user_id,permission_code) VALUES(2,?)",permission);
        insertActivity(212,2,"MANUAL","OUTDOOR_RUN",now.minusSeconds(3600),150000);
        insertActivity(213,2,"FIT_FILE","OUTDOOR_RUN",now.minusSeconds(7200),100000);
        var manualOnly=clubs.eligibility(2L);
        assertTrue(manualOnly.hasCreatePermission());
        assertEquals(0,BigDecimal.ZERO.compareTo(manualOnly.recentDistanceM()));
        assertFalse(manualOnly.eligible());
        assertTrue(manualOnly.reason().contains("手动导入不计入"),manualOnly.reason());
        insertActivity(214,2,"GARMIN","OUTDOOR_RUN",now.minusSeconds(1800),120000);
        assertTrue(clubs.eligibility(2L).eligible());
        assertEquals("OWNER",clubs.create(2L,input("手表达标跑团")).myRole());
        // AI 用户不受权限与跑量限制可自建。
        jdbc.update("UPDATE sys_user SET is_ai=TRUE WHERE id=3");
        var ai=clubs.eligibility(3L);
        assertTrue(ai.hasCreatePermission());
        assertTrue(ai.eligible());
        assertEquals("OWNER",clubs.create(3L,input("AI自建跑团")).myRole());
        // 月跑量自动授予配置位：开启且本月手表同步达标即动态获得，调高门槛后失效。
        jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.auto-grant.enabled','true' FROM sys_setting");
        jdbc.update("INSERT INTO sys_setting(id,setting_key,setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.auto-grant.min-monthly-km','100' FROM sys_setting");
        var auto=clubs.eligibility(1L);
        assertTrue(auto.autoGrantEnabled());
        assertTrue(auto.hasCreatePermission());
        assertTrue(auto.eligible());
        jdbc.update("UPDATE sys_setting SET setting_value='999' WHERE setting_key='club.create.auto-grant.min-monthly-km'");
        assertFalse(clubs.eligibility(1L).hasCreatePermission());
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

    long createClubForOwner(){
        insertActivity(401,1,"OUTDOOR_RUN",Instant.now().minusSeconds(3600),120000);
        return Long.parseLong(clubs.create(1L,input("清晨跑团")).id());
    }

    @Test void applicationReviewInviteLeaveRemoveAndRoles(){
        long clubId=createClubForOwner();
        String code2=club.ensureRunnerCode(2L); String code3=club.ensureRunnerCode(3L);
        // 审核加入：申请、重复申请拦截、普通用户不能审核、团长同意。
        assertEquals("PENDING",members.apply(2L,clubId,new ClubMemberService.ApplyInput("想一起晨跑")).status());
        assertThrows(com.running.studio.common.ApiException.class,()->members.apply(2L,clubId,null));
        assertEquals("PENDING",clubs.detail(2L,clubId).joinStatus());
        var apps=members.applications(1L,clubId); assertEquals(1,apps.size());
        assertEquals("想一起晨跑",apps.get(0).message()); assertEquals(code2,apps.get(0).runnerCode());
        assertThrows(com.running.studio.common.ApiException.class,()->members.applications(3L,clubId));
        assertThrows(com.running.studio.common.ApiException.class,()->members.review(2L,clubId,Long.parseLong(apps.get(0).id()),true));
        assertEquals("APPROVED",members.review(1L,clubId,Long.parseLong(apps.get(0).id()),true).status());
        assertEquals("MEMBER",clubs.detail(2L,clubId).myRole()); assertEquals(2,clubs.detail(1L,clubId).memberCount());
        assertThrows(com.running.studio.common.ApiException.class,()->members.apply(2L,clubId,null));
        // 普通成员不能邀请/移除/改角色/看日志；成员列表可见。
        assertEquals(2,members.members(2L,clubId,null).size());
        assertThrows(com.running.studio.common.ApiException.class,()->members.invite(2L,clubId,new ClubMemberService.InviteInput(code3)));
        assertThrows(com.running.studio.common.ApiException.class,()->members.remove(2L,clubId,1L));
        assertThrows(com.running.studio.common.ApiException.class,()->members.logs(2L,clubId));
        // 团长设副团长后，副团长可邀请；被邀请人通知中接受。
        assertThrows(com.running.studio.common.ApiException.class,()->members.changeRole(2L,clubId,2L,new ClubMemberService.RoleInput("ADMIN")));
        members.changeRole(1L,clubId,2L,new ClubMemberService.RoleInput("ADMIN"));
        assertEquals("ADMIN",clubs.detail(2L,clubId).myRole());
        // 副团长可改跑团资料。
        clubs.update(2L,clubId,input("清晨跑团"));
        members.invite(2L,clubId,new ClubMemberService.InviteInput(code3.toLowerCase()));
        assertThrows(com.running.studio.common.ApiException.class,()->members.invite(1L,clubId,new ClubMemberService.InviteInput(code3)));
        var center=members.notifications(3L); assertEquals(1,center.pendingCount()); assertEquals(1,center.invitations().size());
        assertThrows(com.running.studio.common.ApiException.class,()->members.apply(3L,clubId,null));
        members.respondInvitation(3L,Long.parseLong(center.invitations().get(0).id()),true);
        assertEquals(3,clubs.detail(1L,clubId).memberCount());
        // 副团长移除普通成员；不能移除团长；团长不能退出；成员可退出后重新申请。
        assertThrows(com.running.studio.common.ApiException.class,()->members.remove(2L,clubId,1L));
        members.remove(2L,clubId,3L); assertNull(clubs.detail(3L,clubId).myRole());
        assertThrows(com.running.studio.common.ApiException.class,()->members.leave(1L,clubId));
        members.leave(2L,clubId); assertEquals(1,clubs.detail(1L,clubId).memberCount());
        assertEquals("PENDING",members.apply(2L,clubId,null).status());
        // 操作日志完整。
        var logs=members.logs(1L,clubId);
        assertTrue(logs.stream().anyMatch(l->l.operationType().equals("APPLICATION_APPROVED")));
        assertTrue(logs.stream().anyMatch(l->l.operationType().equals("INVITATION_ACCEPTED")));
        assertTrue(logs.stream().anyMatch(l->l.operationType().equals("MEMBER_REMOVED")));
        assertTrue(logs.stream().anyMatch(l->l.operationType().equals("ROLE_CHANGED")));
    }

    @Test void dissolveOnlyOwnerWithNameConfirmAndCascade(){
        long clubId=createClubForOwner();
        String code2=club.ensureRunnerCode(2L); String code3=club.ensureRunnerCode(3L);
        clubs.update(1L,clubId,new ClubManagementService.ClubInput("清晨跑团",null,null,null,"GENERAL","PUBLIC",null));
        members.apply(2L,clubId,null);
        members.changeRole(1L,clubId,2L,new ClubMemberService.RoleInput("ADMIN"));
        members.invite(1L,clubId,new ClubMemberService.InviteInput(code3));
        clubs.markRead(1L,clubId);
        insertActivity(402,2,"OUTDOOR_RUN",Instant.now().minusSeconds(7200),10000);
        // 副团长、普通成员（此处为被邀请人）与名称输错都拒绝。
        assertThrows(com.running.studio.common.ApiException.class,()->members.dissolve(2L,clubId,new ClubMemberService.DissolveInput("清晨跑团")));
        assertThrows(com.running.studio.common.ApiException.class,()->members.dissolve(3L,clubId,new ClubMemberService.DissolveInput("清晨跑团")));
        assertThrows(com.running.studio.common.ApiException.class,()->members.dissolve(1L,clubId,new ClubMemberService.DissolveInput("清晨")));
        assertThrows(com.running.studio.common.ApiException.class,()->members.dissolve(1L,clubId,null));
        assertEquals("DISSOLVED",members.dissolve(1L,clubId,new ClubMemberService.DissolveInput(" 清晨跑团 ")).status());
        for(String table:List.of("running_club","running_club_member","running_club_application","running_club_invitation","running_club_operation_log","running_club_read_state"))
            assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE "+(table.equals("running_club")?"id":"club_id")+"=?",Long.class,clubId).longValue(),table);
        assertThrows(com.running.studio.common.ApiException.class,()->clubs.detail(1L,clubId));
        assertTrue(clubs.mine(1L).created().isEmpty());
        assertTrue(members.myInvitations(3L).isEmpty());
        // 成员运动记录不删。
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity WHERE id=402 AND user_id=2",Long.class).longValue());
        assertNotNull(code2);
    }

    @Test void publicJoinInviteOnlyAndRejectFlows(){
        long clubId=createClubForOwner();
        String code2=club.ensureRunnerCode(2L); String code3=club.ensureRunnerCode(3L);
        clubs.update(1L,clubId,new ClubManagementService.ClubInput("清晨跑团",null,null,null,"GENERAL","PUBLIC",null));
        assertEquals("JOINED",members.apply(2L,clubId,null).status());
        members.leave(2L,clubId);
        clubs.update(1L,clubId,new ClubManagementService.ClubInput("清晨跑团",null,null,null,"GENERAL","INVITE",null));
        assertThrows(com.running.studio.common.ApiException.class,()->members.apply(2L,clubId,null));
        members.invite(1L,clubId,new ClubMemberService.InviteInput(code2));
        var invitation=members.myInvitations(2L).get(0);
        assertEquals("REJECTED",members.respondInvitation(2L,Long.parseLong(invitation.id()),false).status());
        assertNull(clubs.detail(2L,clubId).myRole());
        // 审核拒绝后可重新申请；撤回申请。
        clubs.update(1L,clubId,input("清晨跑团"));
        members.apply(3L,clubId,null);
        long appId=Long.parseLong(members.applications(1L,clubId).get(0).id());
        members.review(1L,clubId,appId,false);
        assertEquals(1,members.notifications(3L).items().stream().filter(n->n.type().equals("APPLICATION_RESULT")).count());
        members.apply(3L,clubId,null); members.cancelApplication(3L,clubId);
        assertEquals("NONE",clubs.detail(3L,clubId).joinStatus());
        assertThrows(com.running.studio.common.ApiException.class,()->members.invite(1L,clubId,new ClubMemberService.InviteInput("PC-00000000")));
        assertNotNull(code3);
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

    @Test void feedAndDetailRespectSharingAndMembership(){
        long clubId=createClubForOwner();
        // user2 公开方式入团前先改公开
        jdbc.update("UPDATE running_club SET join_type='PUBLIC' WHERE id=?",clubId);
        assertEquals("JOINED",members.apply(2L,clubId,null).status());
        insertActivity(501,2,"OUTDOOR_RUN",Instant.now().minusSeconds(7200),10000);
        jdbc.update("UPDATE running_activity SET duration_s=3600,average_heart_rate=150,average_cadence=180 WHERE id=501");
        jdbc.update("INSERT INTO running_activity_route(activity_id,user_id,status,payload_json,point_count) VALUES(501,2,'AVAILABLE',?,2)",
            "{\"segments\":[[{\"latitude\":31.2,\"longitude\":121.4},{\"latitude\":31.21,\"longitude\":121.41}]]}");
        // 默认共享：动态可见，心率/步频脱敏，详情未开放，GPS 隐藏
        var feed=clubActivities.feed(1L,clubId,1,20);
        var item=feed.records().stream().filter(r->r.activityId().equals("501")).findFirst().orElseThrow();
        assertEquals(null,item.averageHeartRate());assertEquals(null,item.averageCadence());
        assertFalse(item.detailAvailable());assertFalse(item.gpsShared());
        assertThrows(com.running.studio.common.ApiException.class,()->clubActivities.detail(1L,clubId,501));
        // 非成员越权：动态与详情均拒绝
        assertThrows(com.running.studio.common.ApiException.class,()->clubActivities.feed(3L,clubId,1,20));
        assertThrows(com.running.studio.common.ApiException.class,()->clubActivities.detail(3L,clubId,501));
        // 开放心率/详情但不开放 GPS
        club.updateSharing(2L,new ClubService.Sharing(true,true,true,true,false,true));
        var detail=clubActivities.detail(1L,clubId,501);
        assertEquals(150,detail.averageHeartRate());assertEquals(180,detail.averageCadence());
        assertTrue(detail.routeSegments().isEmpty());
        // 开放 GPS 后返回轨迹
        club.updateSharing(2L,new ClubService.Sharing(true,true,true,true,true,true));
        assertEquals(2,clubActivities.detail(1L,clubId,501).routeSegments().get(0).size());
        // 单次隐藏：他人动态消失、详情拒绝；本人仍可见带标记；他人不能隐藏我的记录
        assertThrows(com.running.studio.common.ApiException.class,()->clubActivities.setHidden(1L,501,new ClubActivityService.HideInput(true)));
        clubActivities.setHidden(2L,501,new ClubActivityService.HideInput(true));
        assertTrue(clubActivities.feed(1L,clubId,1,20).records().stream().noneMatch(r->r.activityId().equals("501")));
        assertThrows(com.running.studio.common.ApiException.class,()->clubActivities.detail(1L,clubId,501));
        assertTrue(clubActivities.feed(2L,clubId,1,20).records().stream().anyMatch(r->r.activityId().equals("501")&&r.hidden()));
        clubActivities.setHidden(2L,501,new ClubActivityService.HideInput(false));
        // 关闭基础共享：动态与详情均不可见
        club.updateSharing(2L,new ClubService.Sharing(false,true,true,true,true,true));
        assertTrue(clubActivities.feed(1L,clubId,1,20).records().stream().noneMatch(r->r.activityId().equals("501")));
        assertThrows(com.running.studio.common.ApiException.class,()->clubActivities.detail(1L,clubId,501));
        club.updateSharing(2L,new ClubService.Sharing(true,true,true,true,true,true,3));
        // 历史共享最近3天：10天前记录他人不可见，近期记录可见
        insertActivity(502,2,"OUTDOOR_RUN",Instant.now().plusSeconds(60),5000);
        insertActivity(503,2,"OUTDOOR_RUN",Instant.now().minusSeconds(10L*86400),5000);
        var ids=clubActivities.feed(1L,clubId,1,20).records().stream().map(ClubActivityService.FeedItem::activityId).toList();
        assertTrue(ids.contains("501"));assertTrue(ids.contains("502"));assertFalse(ids.contains("503"));
        assertThrows(com.running.studio.common.ApiException.class,()->clubActivities.detail(1L,clubId,503));
        // 退出后权限回收
        members.leave(2L,clubId);
        assertThrows(com.running.studio.common.ApiException.class,()->clubActivities.feed(2L,clubId,1,20));
        assertThrows(com.running.studio.common.ApiException.class,()->clubActivities.detail(2L,clubId,401));
        // 退出者记录不再出现在动态
        assertTrue(clubActivities.feed(1L,clubId,1,20).records().stream().noneMatch(r->r.userId().equals("2")));
    }

    void richActivity(long id,long user,Instant start,double distanceM,int durationS,Integer hr,Integer cadence,Double vo2){
        insertActivity(id,user,"OUTDOOR_RUN",start,distanceM);
        jdbc.update("UPDATE running_activity SET duration_s=?,average_heart_rate=?,average_cadence=?,vo2max=? WHERE id=?",
                durationS,hr,cadence,vo2,id);
    }

    @Test void leaderboardPeriodsMetricsAndSharing(){
        long clubId=createClubForOwner(); // user1 本周 120km（创建资格记录）
        jdbc.update("UPDATE running_activity SET duration_s=43200 WHERE id=401");
        jdbc.update("UPDATE running_club SET join_type='PUBLIC' WHERE id=?",clubId);
        members.apply(2L,clubId,null);members.apply(3L,clubId,null);
        Instant now=Instant.now();
        richActivity(601,2,now.plusSeconds(60),10000,3000,150,180,45.0);
        richActivity(602,2,now.plusSeconds(120),21097.5,6600,155,182,46.0);
        richActivity(603,3,now.plusSeconds(60),5000,1800,null,null,null);
        // 本周按跑量：user1 120km > user2 31.1km > user3 5km；前三名次正确
        var week=stats.leaderboard(1L,clubId,"WEEK","DISTANCE");
        assertEquals(3,week.rows().size());
        assertEquals("1",week.rows().get(0).userId());assertEquals(1,week.rows().get(0).rank());
        assertEquals("2",week.rows().get(1).userId());
        assertEquals(0,new BigDecimal("31097.5").compareTo(week.rows().get(1).totalDistanceM()));
        assertEquals(2,week.rows().get(1).runCount());
        // 按次数 user2 第一；按配速 user2(约308s/km) 第一；按最长 user1 第一
        assertEquals("2",stats.leaderboard(1L,clubId,"WEEK","COUNT").rows().get(0).userId());
        assertEquals("2",stats.leaderboard(1L,clubId,"MONTH","PACE").rows().get(0).userId());
        assertEquals("1",stats.leaderboard(1L,clubId,"TOTAL","LONGEST").rows().get(0).userId());
        // user3 关闭基础共享后他人榜单中跑量归零，本人仍可见
        club.updateSharing(3L,new ClubService.Sharing(false,false,false,false,false,true));
        var masked=stats.leaderboard(1L,clubId,"WEEK","DISTANCE").rows().stream()
                .filter(r->r.userId().equals("3")).findFirst().orElseThrow();
        assertEquals(0,masked.runCount());assertNull(masked.averagePaceSeconds());
        assertEquals(1,stats.leaderboard(3L,clubId,"WEEK","DISTANCE").rows().stream()
                .filter(r->r.userId().equals("3")).findFirst().orElseThrow().runCount());
        // 非成员与非法参数拒绝
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 4,'club-outsider','外人' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=4)");
        jdbc.update("UPDATE sys_user SET enabled=TRUE,role='USER' WHERE id=4");
        assertThrows(com.running.studio.common.ApiException.class,()->stats.leaderboard(4L,clubId,"WEEK","DISTANCE"));
        assertThrows(com.running.studio.common.ApiException.class,()->stats.leaderboard(1L,clubId,"YEAR","DISTANCE"));
        assertThrows(com.running.studio.common.ApiException.class,()->stats.leaderboard(1L,clubId,"WEEK","SPEED"));
    }

    @Test void compareTypesSharingAndMissingData(){
        long clubId=createClubForOwner();
        jdbc.update("UPDATE running_activity SET duration_s=43200,average_heart_rate=140,average_cadence=175,vo2max=44 WHERE id=401");
        jdbc.update("UPDATE running_club SET join_type='PUBLIC' WHERE id=?",clubId);
        members.apply(2L,clubId,null);members.apply(3L,clubId,null);
        Instant now=Instant.now();
        richActivity(701,2,now.plusSeconds(60),10000,3000,150,180,45.0);
        richActivity(702,2,now.plusSeconds(120),21097.5,6600,155,182,46.0);
        richActivity(703,3,now.plusSeconds(60),5000,1800,null,null,null);
        // 默认共享：心率/步频/VO2max 未开放为 null，功率无真实字段为 null
        var month=stats.compare(1L,clubId,new ClubStatsService.CompareInput(List.of("1", "2", "3"),"MONTH",null,null,null));
        assertEquals(3,month.persons().size());
        var other=month.persons().get(1);
        assertEquals(2,other.runCount());assertNull(other.averageHeartRate());
        assertNull(other.averageCadence());assertNull(other.vo2max());assertNull(other.averagePowerW());
        assertEquals(1500L,other.best5kSeconds());assertEquals(3000L,other.best10kSeconds());
        assertEquals(6600L,other.bestHalfSeconds());assertNull(other.bestFullSeconds());
        var third=month.persons().get(2);
        assertNull(third.best10kSeconds());assertNull(third.averageHeartRate());
        // 开放共享后心率/步频/VO2max 可见
        club.updateSharing(2L,new ClubService.Sharing(true,true,true,true,false,true));
        var opened=stats.compare(1L,clubId,new ClubStatsService.CompareInput(List.of("1", "2"),"TOTAL",null,null,null));
        assertNotNull(opened.persons().get(1).averageHeartRate());
        assertEquals(0,new BigDecimal("46").compareTo(opened.persons().get(1).vo2max()));
        // 单次：自由选各自记录；选他人未共享/不存在记录拒绝
        var single=stats.compare(1L,clubId,new ClubStatsService.CompareInput(List.of("2", "3"),"SINGLE",null,null,Map.of("2","701","3","703")));
        assertEquals("701",single.persons().get(0).activityId());
        assertEquals(1,single.persons().get(0).runCount());
        assertThrows(com.running.studio.common.ApiException.class,()->stats.compare(1L,clubId,
                new ClubStatsService.CompareInput(List.of("2", "3"),"SINGLE",null,null,Map.of("2","703"))));
        // 自定义区间与校验：人数 2-4、区间合法、成员校验、非成员拒绝
        var today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
        var custom=stats.compare(1L,clubId,new ClubStatsService.CompareInput(List.of("1", "2"),"CUSTOM",today.minusDays(1),today,null));
        assertEquals(2,custom.persons().get(1).runCount());
        assertThrows(com.running.studio.common.ApiException.class,()->stats.compare(1L,clubId,
                new ClubStatsService.CompareInput(List.of("1"),"MONTH",null,null,null)));
        assertThrows(com.running.studio.common.ApiException.class,()->stats.compare(1L,clubId,
                new ClubStatsService.CompareInput(List.of("1", "2", "3", "4", "5"),"MONTH",null,null,null)));
        assertThrows(com.running.studio.common.ApiException.class,()->stats.compare(1L,clubId,
                new ClubStatsService.CompareInput(List.of("1", "99"),"MONTH",null,null,null)));
        assertThrows(com.running.studio.common.ApiException.class,()->stats.compare(1L,clubId,
                new ClubStatsService.CompareInput(List.of("1", "2"),"CUSTOM",today,today.minusDays(1),null)));
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 4,'club-outsider','外人' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=4)");
        jdbc.update("UPDATE sys_user SET enabled=TRUE,role='USER' WHERE id=4");
        assertThrows(com.running.studio.common.ApiException.class,()->stats.compare(4L,clubId,
                new ClubStatsService.CompareInput(List.of("1", "2"),"MONTH",null,null,null)));
    }

    @Test void batch007StatsRespectSharingHiddenHistoryAndPagination(){
        long clubId=createClubForOwner(); // user1 120km
        jdbc.update("UPDATE running_club SET join_type='PUBLIC' WHERE id=?",clubId);
        // user2 加入前 50km 历史 + 加入后 10km，关闭历史共享并隐藏加入后记录中的 4km
        insertActivity(801,2,"OUTDOOR_RUN",Instant.now().minusSeconds(40L*86400),50000);
        members.apply(2L,clubId,null);
        insertActivity(802,2,"OUTDOOR_RUN",Instant.now().plusSeconds(60),6000);
        insertActivity(803,2,"OUTDOOR_RUN",Instant.now().plusSeconds(120),4000);
        club.updateSharing(2L,new ClubService.Sharing(true,false,false,false,false,true,30));
        clubActivities.setHidden(2L,803,new ClubActivityService.HideInput(true));
        // 跑团卡片总跑量只算共享口径：120km + 6km（历史50/隐藏4不计）
        assertEquals(0,new BigDecimal("126000").compareTo(clubs.detail(1L,clubId).totalDistanceM()));
        // 成员列表他人视角同样口径；本人视角看自己全部
        var seenByOwner=members.members(1L,clubId,"").stream().filter(m->m.userId().equals("2")).findFirst().orElseThrow();
        assertEquals(0,new BigDecimal("6000").compareTo(seenByOwner.totalDistanceM()));
        var seenBySelf=members.members(2L,clubId,"").stream().filter(m->m.userId().equals("2")).findFirst().orElseThrow();
        assertEquals(0,new BigDecimal("60000").compareTo(seenBySelf.totalDistanceM()));
        // 搜索跑友：关闭基础共享后近30天归零，本人搜索自己仍可见
        club.updateSharing(2L,new ClubService.Sharing(false,false,false,false,false,true));
        String code2=club.ensureRunnerCode(2L);
        assertEquals(0,BigDecimal.ZERO.compareTo(club.search(1L,code2).get(0).last30DistanceM()));
        assertTrue(club.search(2L,code2).get(0).last30DistanceM().signum()>0);
        // 申请列表跑量同样尊重共享开关
        jdbc.update("UPDATE running_club SET join_type='APPROVAL' WHERE id=?",clubId);
        members.apply(3L,clubId,null);
        insertActivity(804,3,"OUTDOOR_RUN",Instant.now().minusSeconds(3600),8000);
        club.updateSharing(3L,new ClubService.Sharing(false,false,false,false,false,true));
        var app=members.applications(1L,clubId).stream().filter(a->a.userId().equals("3")).findFirst().orElseThrow();
        assertEquals(0,BigDecimal.ZERO.compareTo(app.totalDistanceM()));
        // 分页极端页码不溢出报错，返回空页
        assertTrue(clubs.browse(1L,"","ALL","","",Integer.MAX_VALUE,12).records().isEmpty());
        assertTrue(clubActivities.feed(1L,clubId,Integer.MAX_VALUE,20).records().isEmpty());
        assertEquals(1,clubs.browse(1L,"","ALL","","",-5,0).page());
    }

    @Test void homepageVisibilitySwitchAndClubVisibilitySettings(){
        club.ensureRunnerCode(1L);club.ensureRunnerCode(2L);club.ensureRunnerCode(3L);
        // 主页默认开启；关闭后搜索标记不可见、他人直达主页被拒、本人可看；旧客户端不传保持关闭。
        assertTrue(club.sharing(2L).homepageVisible());
        assertTrue(friends.search(1L,"晨跑").get(0).homepageVisible());
        club.updateSharing(2L,new ClubService.Sharing(true,true,false,false,false,true,30,false));
        assertFalse(friends.search(1L,"晨跑").get(0).homepageVisible());
        var denied=assertThrows(com.running.studio.common.ApiException.class,()->friends.homepage(1L,2L));
        assertTrue(denied.getMessage().contains("关闭跑友主页"));
        assertNotNull(friends.homepage(2L,2L));
        club.updateSharing(2L,new ClubService.Sharing(true,true,false,false,false,true));
        assertFalse(club.sharing(2L).homepageVisible());
        club.updateSharing(2L,new ClubService.Sharing(true,true,false,false,false,true,30,true));
        assertNotNull(friends.homepage(1L,2L));
        // 跑团可见范围：默认全部成员；团长改仅管理层后普通成员四项全拒、管理层可看；普通成员不能改设置。
        long clubId=createClubForOwner();
        jdbc.update("UPDATE running_club SET join_type='PUBLIC' WHERE id=?",clubId);
        members.apply(2L,clubId,null);members.apply(3L,clubId,null);
        members.changeRole(1L,clubId,3L,new ClubMemberService.RoleInput("ADMIN"));
        var defaults=members.visibility(2L,clubId);
        assertEquals("MEMBER",defaults.memberList());assertEquals("MEMBER",defaults.feed());
        assertEquals(3,members.members(2L,clubId,"").size());
        assertThrows(com.running.studio.common.ApiException.class,
            ()->members.updateVisibility(2L,clubId,new ClubMemberService.Visibility("MANAGER","MANAGER","MANAGER","MANAGER")));
        members.updateVisibility(1L,clubId,new ClubMemberService.Visibility("MANAGER","MANAGER","MANAGER","MANAGER"));
        assertThrows(com.running.studio.common.ApiException.class,()->members.members(2L,clubId,""));
        assertThrows(com.running.studio.common.ApiException.class,()->clubActivities.feed(2L,clubId,1,20));
        assertThrows(com.running.studio.common.ApiException.class,()->stats.leaderboard(2L,clubId,"WEEK","DISTANCE"));
        assertThrows(com.running.studio.common.ApiException.class,
            ()->stats.compare(2L,clubId,new ClubStatsService.CompareInput(List.of("1","2"),"MONTH",null,null,Map.of())));
        assertEquals(3,members.members(3L,clubId,"").size());
        assertNotNull(clubActivities.feed(3L,clubId,1,20));
        assertNotNull(stats.leaderboard(3L,clubId,"WEEK","DISTANCE"));
        // 成员列表带主页开关标记（成员3关闭主页）。
        club.updateSharing(3L,new ClubService.Sharing(true,true,false,false,false,true,30,false));
        var row=members.members(1L,clubId,"").stream().filter(m->m.userId().equals("3")).findFirst().orElseThrow();
        assertFalse(row.homepageVisible());
        // 非法取值拒绝；恢复全部成员后普通成员可看。
        assertThrows(com.running.studio.common.ApiException.class,
            ()->members.updateVisibility(1L,clubId,new ClubMemberService.Visibility("ALL","MEMBER","MEMBER","MEMBER")));
        members.updateVisibility(1L,clubId,new ClubMemberService.Visibility("MEMBER","MEMBER","MEMBER","MEMBER"));
        assertEquals(3,members.members(2L,clubId,"").size());
    }

    @Test void adminClubPinHeatMembersAndDissolve()throws Exception{
        long clubId=createClubForOwner();
        insertActivity(501,2,"OUTDOOR_RUN",Instant.now().minusSeconds(3600),120000);
        long otherId=Long.parseLong(clubs.create(2L,input("夜跑团")).id());
        jdbc.update("INSERT INTO sys_user(id,username,nickname) SELECT 99,'club-admin','管理员' WHERE NOT EXISTS(SELECT 1 FROM sys_user WHERE id=99)");
        jdbc.update("UPDATE sys_user SET nickname='管理员',password_hash=?,enabled=TRUE,role='ADMIN',permissions_custom=FALSE WHERE id=99",passwords.encode("club-password"));
        jdbc.update("INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'ADMIN','club:admin' WHERE NOT EXISTS(SELECT 1 FROM sys_role_permission WHERE role_code='ADMIN' AND permission_code='club:admin')");
        assertTrue(com.running.studio.security.PermissionCatalog.ADMIN.containsKey("club:admin"));
        // 管理端列表搜索/筛选与成员查看。
        assertEquals(2,adminClubs.list(null,null,null,null,1,10).total());
        assertEquals(1,adminClubs.list("夜跑",null,null,null,1,10).total());
        assertEquals(1,adminClubs.list("晨跑者",null,null,null,1,10).total());
        assertEquals(0,adminClubs.list(null,null,true,null,1,10).total());
        var detail=adminClubs.detailWithMembers(clubId);
        assertEquals("清晨跑团",detail.club().name());
        assertEquals(1,detail.members().size());
        assertEquals("OWNER",detail.members().get(0).role());
        // 热度影响广场推荐排序；置顶优先于热度；取消置顶后恢复热度序。
        adminClubs.setHeat(99L,otherId,100);
        assertEquals("夜跑团",clubs.browse(3L,null,"RECOMMEND",null,null,1,12).records().get(0).name());
        var pinned=adminClubs.setPinned(99L,clubId,true);
        assertTrue(pinned.pinned());
        var recommend=clubs.browse(3L,null,"RECOMMEND",null,null,1,12).records();
        assertEquals("清晨跑团",recommend.get(0).name());
        assertTrue(recommend.get(0).pinned());
        assertEquals(100,recommend.get(1).heatValue());
        assertEquals(1,adminClubs.list(null,null,true,null,1,10).total());
        adminClubs.setPinned(99L,clubId,false);
        assertEquals("夜跑团",clubs.browse(3L,null,"RECOMMEND",null,null,1,12).records().get(0).name());
        assertThrows(com.running.studio.common.ApiException.class,()->adminClubs.setHeat(99L,clubId,-1));
        assertTrue(members.logs(1L,clubId).stream().anyMatch(l->l.operationType().equals("ADMIN_CLUB_PINNED")));
        // 接口层：管理员可访问，普通用户拒绝。
        var admin=login("club-admin");
        mvc.perform(get("/api/admin/clubs").session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2));
        var normal=login("club-third");
        mvc.perform(get("/api/admin/clubs").session(normal)).andExpect(status().isForbidden());
        // 管理员解散：非管理员与名称输错拒绝；确认后级联清理并留痕，运动记录保留。
        assertThrows(com.running.studio.common.ApiException.class,
            ()->members.dissolveAsAdmin(1L,otherId,new ClubMemberService.DissolveInput("夜跑团")));
        assertThrows(com.running.studio.common.ApiException.class,
            ()->members.dissolveAsAdmin(99L,otherId,new ClubMemberService.DissolveInput("夜跑")));
        assertEquals("DISSOLVED",members.dissolveAsAdmin(99L,otherId,new ClubMemberService.DissolveInput("夜跑团")).status());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM running_club WHERE id=?",Long.class,otherId).longValue());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM running_club_member WHERE club_id=?",Long.class,otherId).longValue());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM running_club_operation_log WHERE club_id IS NULL AND operator_user_id=99 AND operation_type='ADMIN_CLUB_DISSOLVED'",Long.class).longValue());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM running_activity WHERE id=501 AND user_id=2",Long.class).longValue());
        assertEquals(1,adminClubs.list(null,null,null,null,1,10).total());
    }
}
