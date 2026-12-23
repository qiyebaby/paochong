package com.running.studio;
import static org.junit.jupiter.api.Assertions.*;import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.*;import com.fasterxml.jackson.databind.node.ObjectNode;import com.running.studio.config.DatabasePathInitializer;import com.running.studio.security.*;import com.running.studio.system.service.DatabaseBackupService;import com.running.studio.system.service.DatabaseRecoveryService;
import java.nio.file.*;import java.util.*;import java.sql.*;import org.junit.jupiter.api.*;import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;import org.springframework.boot.test.context.SpringBootTest;import org.springframework.test.context.*;import org.springframework.mock.web.MockHttpSession;import org.springframework.http.MediaType;import org.springframework.test.web.servlet.*;import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.security.crypto.password.PasswordEncoder;
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @ContextConfiguration(initializers=DatabasePathInitializer.class)
class MultiUserSecurityIntegrationTest {
 static final Path ROOT=Path.of(System.getProperty("user.dir")).getFileName().toString().equals("backend")?Path.of(System.getProperty("user.dir")).getParent():Path.of(System.getProperty("user.dir"));
 static final Path DIRECTORY=ROOT.resolve("data/tests/multiuser-"+UUID.randomUUID());static final String DB_PASSWORD=UUID.randomUUID().toString();
 @DynamicPropertySource static void properties(DynamicPropertyRegistry registry){registry.add("studio.data-directory",()->DIRECTORY.toString().replace('\\','/'));registry.add("spring.datasource.password",()->DB_PASSWORD);registry.add("studio.accounts.bootstrap-enabled",()->true);registry.add("studio.accounts.legacy-setup-enabled",()->false);}
 @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired JdbcTemplate jdbc;@Autowired LocalAccountService accounts;@Autowired PasswordEncoder encoder;@Autowired AccountBootstrap bootstrap;@Autowired LoginLimiter limiter;@Autowired RememberMeService remember;@Autowired DatabaseBackupService backup;@Autowired DatabaseRecoveryService recovery;
 @BeforeEach void clean(){for(String table:List.of("coros_activity_detail","coros_sync_state","coros_data_snapshot","coros_login_session","provider_sync_log","device_authorization","user_device_config","running_activity","sys_user_permission","sys_admin_audit"))jdbc.update("DELETE FROM "+table);jdbc.update("DELETE FROM sys_user WHERE username<>'admin' AND id<>1");jdbc.update("UPDATE sys_user SET enabled=TRUE,auth_version=0,permissions_custom=FALSE");jdbc.update("UPDATE sys_user SET password_hash=? WHERE username='admin'",encoder.encode("123456"));jdbc.update("DELETE FROM sys_role_permission");for(String permission:PermissionCatalog.ADMIN.keySet())jdbc.update("INSERT INTO sys_role_permission(role_code,permission_code) VALUES('ADMIN',?)",permission);for(String permission:PermissionCatalog.USER.keySet())jdbc.update("INSERT INTO sys_role_permission(role_code,permission_code) VALUES('USER',?)",permission);jdbc.update("UPDATE sys_platform SET enabled=TRUE,version=0");limiter.succeeded("127.0.0.1:register");}
 MvcResult write(MockHttpServletRequestBuilder builder,MockHttpSession session,Object body,int expected)throws Exception{var csrf= get("/api/auth/csrf");if(session!=null)csrf.session(session);var token=mvc.perform(csrf).andReturn();var data=json.readTree(token.getResponse().getContentAsString()).path("data");var actual=(MockHttpSession)token.getRequest().getSession(false);builder.session(actual).header(data.path("headerName").asText(),data.path("token").asText());if(body!=null)builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));return mvc.perform(builder).andExpect(status().is(expected)).andReturn();}
 JsonNode data(MvcResult result)throws Exception{return json.readTree(result.getResponse().getContentAsString()).path("data");}
 MvcResult register(String name)throws Exception{return write(post("/api/auth/register"),null,Map.of("username",name,"nickname",name,"password","running-password","confirmPassword","running-password"),200);}
 MockHttpSession session(MvcResult result){return (MockHttpSession)result.getRequest().getSession(false);}
 MockHttpSession admin()throws Exception{return session(write(post("/api/auth/login"),null,Map.of("username","admin","password","123456"),200));}
 @Test void defaultAdminAndRegistrationEstablishSeparateRoles()throws Exception{var manager=admin();mvc.perform(get("/api/admin/users").session(manager)).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2));mvc.perform(get("/api/activities").session(manager)).andExpect(status().isForbidden());mvc.perform(get("/api/dashboard/overview").session(manager)).andExpect(status().isForbidden());var created=register("runner_a");assertEquals("USER",data(created).path("user").path("role").asText());assertFalse(created.getResponse().getContentAsString().contains("passwordHash"));mvc.perform(get("/api/activities").session(session(created))).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));mvc.perform(get("/api/admin/users").session(session(created))).andExpect(status().isForbidden());}
 @Test void registrationRejectsEscalationDuplicatesAndLegacyClaim()throws Exception{var body=new HashMap<String,Object>(Map.of("username","attacker","password","running-password","confirmPassword","running-password"));body.put("role","ADMIN");write(post("/api/auth/register"),null,body,400);register("unique_user");write(post("/api/auth/register"),null,Map.of("username","unique_user","password","running-password","confirmPassword","running-password"),409);write(post("/api/auth/setup"),null,Map.of("password","running-password"),410);}
 @Test void activitiesAreIsolatedAndAdminCannotMaintainThem()throws Exception{var one=session(register("runner_a"));var two=session(register("runner_b"));var created=write(post("/api/activities"),one,Map.of("activityName","isolated fixture","sportType","OUTDOOR_RUN","startTime","2026-01-01T00:00:00Z","distanceM",1000,"durationS",300),201);String id=data(created).path("id").asText();mvc.perform(get("/api/activities/"+id).session(two)).andExpect(status().isNotFound());mvc.perform(get("/api/activities").session(two)).andExpect(jsonPath("$.data.total").value(0));write(delete("/api/activities/"+id+"?version=0"),two,null,404);mvc.perform(get("/api/activities/"+id).session(admin())).andExpect(status().isForbidden());}
 @Test void disablingAnAccountImmediatelyInvalidatesItsSession()throws Exception{var created=register("runner_a");String id=data(created).path("user").path("id").asText();var update=json.createObjectNode().put("nickname","runner").put("role","USER").put("enabled",false).put("version",0).putNull("permissions");write(put("/api/admin/users/"+id),admin(),update,200);mvc.perform(get("/api/activities").session(session(created))).andExpect(status().isUnauthorized());write(post("/api/auth/login"),null,Map.of("username","runner_a","password","running-password"),401);}
 @Test void changedDefaultPermissionsRevokeSessionsAndBlockRawCorosData()throws Exception{var created=register("runner_a");write(put("/api/admin/roles/USER"),admin(),Map.of("permissions",List.of("device:manage")),200);mvc.perform(get("/api/activities").session(session(created))).andExpect(status().isUnauthorized());var newSession=session(write(post("/api/auth/login"),null,Map.of("username","runner_a","password","running-password"),200));mvc.perform(get("/api/activities").session(newSession)).andExpect(status().isForbidden());mvc.perform(get("/api/devices").session(newSession)).andExpect(status().isOk());mvc.perform(get("/api/devices/1/coros/snapshots").session(newSession)).andExpect(status().isForbidden());}
 @Test void platformClosureBlocksNewConfigurationsWithoutRemovingData()throws Exception{var manager=admin();var user=session(register("runner_a"));var request=Map.of("providerCode","COROS","displayName","fixture watch","enabled",true);var added=write(post("/api/devices"),user,request,201);write(put("/api/admin/platforms/COROS"),manager,Map.of("enabled",false,"version",0),200);write(post("/api/devices"),user,request,409);write(post("/api/devices/"+data(added).path("id").asText()+"/coros/authorize"),user,Map.of("region","CN"),409);mvc.perform(get("/api/devices").session(user)).andExpect(jsonPath("$.data.total").value(1));}
 @Test void bootstrapDoesNotResetAdminPasswordAndSchema6BackupRestores()throws Exception{jdbc.update("UPDATE sys_user SET password_hash=? WHERE username='admin'",encoder.encode("changed-admin-password"));bootstrap.run(new org.springframework.boot.DefaultApplicationArguments());write(post("/api/auth/login"),null,Map.of("username","admin","password","changed-admin-password"),200);assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE username='admin'",Integer.class));Path saved=backup.createSnapshot();assertTrue(Files.exists(recovery.verify(saved).resolve("ai_running_studio.mv.db")));}
 @Test void oldSchemaIsBackedUpAndOriginalOwnerSurvivesUpgrade()throws Exception{Path directory=ROOT.resolve("data/tests/legacy-"+UUID.randomUUID());Files.createDirectories(directory.resolve("h2"));String password=UUID.randomUUID().toString();String hash=encoder.encode("original-owner-password");String schema=Files.readString(ROOT.resolve("database/schema.sql")).split("-- schema6:")[0];String sql=Files.readString(ROOT.resolve("database/data.sql"));sql=sql.substring(0,sql.indexOf("INSERT INTO sys_role_permission"));try(var connection=DriverManager.getConnection("jdbc:h2:file:"+directory.resolve("h2/ai_running_studio").toString().replace('\\','/'),"running_studio",password)){org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,new org.springframework.core.io.ByteArrayResource(schema.getBytes(java.nio.charset.StandardCharsets.UTF_8)));org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,new org.springframework.core.io.ByteArrayResource(sql.getBytes(java.nio.charset.StandardCharsets.UTF_8)));try(var statement=connection.prepareStatement("UPDATE sys_user SET password_hash=? WHERE id=1")){statement.setString(1,hash);statement.executeUpdate();}try(var statement=connection.createStatement()){statement.executeUpdate("INSERT INTO user_device_config(id,user_id,provider_code,display_name,enabled,created_at,updated_at) VALUES(20,1,'COROS','legacy watch fixture',TRUE,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");statement.executeUpdate("INSERT INTO device_authorization(id,device_config_id,user_id,provider_code,authorization_status,access_token_ciphertext,created_at,updated_at) VALUES(21,20,1,'COROS','AUTHORIZED','fixture-cipher',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");statement.executeUpdate("INSERT INTO running_activity(id,user_id,provider_code,external_activity_id,sport_type,activity_name,start_time,distance_m,duration_s,created_at,updated_at) VALUES(10,1,'MANUAL','legacy','OUTDOOR_RUN','legacy fixture',CURRENT_TIMESTAMP,1000,300,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");}}
  try(var context=new org.springframework.boot.builder.SpringApplicationBuilder(RunningStudioApplication.class).web(org.springframework.boot.WebApplicationType.NONE).profiles("test").initializers(new DatabasePathInitializer()).run("--studio.data-directory="+directory.toString().replace('\\','/'),"--spring.datasource.password="+password,"--studio.backup-enabled=true","--studio.accounts.bootstrap-enabled=true","--studio.accounts.legacy-setup-enabled=false")){var db=context.getBean(JdbcTemplate.class);assertEquals("6",db.queryForObject("SELECT setting_value FROM sys_setting WHERE setting_key='schema.version'",String.class));assertEquals("fixture-cipher",db.queryForObject("SELECT access_token_ciphertext FROM device_authorization WHERE id=21 AND user_id=1",String.class));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_device_config WHERE id=20 AND user_id=1",Integer.class));assertEquals(hash,db.queryForObject("SELECT password_hash FROM sys_user WHERE id=1",String.class));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM running_activity WHERE id=10 AND user_id=1",Integer.class));try(var files=Files.list(directory.resolve("backups"))){Path before=files.filter(path->path.getFileName().toString().startsWith("pre-schema6-")).findFirst().orElseThrow();assertTrue(Files.exists(context.getBean(DatabaseRecoveryService.class).verify(before).resolve("ai_running_studio.mv.db")));}}
 }

 @Test void rememberCookieRestoresLoginAfterSessionLossAndLogoutRevokes()throws Exception{
  var created=register("remember_user");
  var cookie=created.getResponse().getCookie("PAOCHONG_REMEMBER");
  assertNotNull(cookie);assertTrue(cookie.isHttpOnly());assertEquals(7*24*3600,cookie.getMaxAge());
  // 模拟后端重启：不带 session，只带长效 cookie，应自动恢复登录并轮换 token
  var restored=mvc.perform(get("/api/auth/status").cookie(cookie)).andExpect(status().isOk())
   .andExpect(jsonPath("$.data.authenticated").value(true))
   .andExpect(jsonPath("$.data.user.username").value("remember_user")).andReturn();
  var rotated=restored.getResponse().getCookie("PAOCHONG_REMEMBER");
  assertNotNull(rotated);assertNotEquals(cookie.getValue(),rotated.getValue());
  // 重启恢复瞬间并发请求带同一旧 token：2 分钟宽限内仍可恢复，不互相清 cookie
  mvc.perform(get("/api/auth/status").cookie(cookie)).andExpect(jsonPath("$.data.authenticated").value(true));
  // 宽限过期后旧 token 作废
  jdbc.update("UPDATE auth_remember_token SET expires_at=DATEADD('MINUTE',-1,CURRENT_TIMESTAMP)");
  mvc.perform(get("/api/auth/status").cookie(cookie)).andExpect(jsonPath("$.data.authenticated").value(false));
  // 退出登录吊销当前 token
  var relogin=write(post("/api/auth/login"),null,Map.of("username","remember_user","password","running-password"),200);
  var fresh=relogin.getResponse().getCookie("PAOCHONG_REMEMBER");assertNotNull(fresh);
  write(post("/api/auth/logout").cookie(fresh),session(relogin),null,200);
  mvc.perform(get("/api/auth/status").cookie(fresh)).andExpect(jsonPath("$.data.authenticated").value(false));
 }

 @Test void rememberMeChoiceControlsSevenDayCookieAndLegacyTokensAreTruncated()throws Exception{
  var created=register("choice_user");
  var old=created.getResponse().getCookie("PAOCHONG_REMEMBER");assertNotNull(old);
  assertEquals(604800,old.getMaxAge());
  // 不勾选：只留会话登录，清掉旧 remember cookie 且吊销旧 token，旧 cookie 不能再恢复
  var shortLogin=write(post("/api/auth/login").cookie(old),null,Map.of("username","choice_user","password","running-password","rememberMe",false),200);
  var cleared=shortLogin.getResponse().getCookie("PAOCHONG_REMEMBER");
  assertNotNull(cleared);assertEquals(0,cleared.getMaxAge());assertTrue(cleared.getValue()==null||cleared.getValue().isBlank());
  mvc.perform(get("/api/auth/status").session(session(shortLogin))).andExpect(jsonPath("$.data.authenticated").value(true));
  mvc.perform(get("/api/auth/status").cookie(old)).andExpect(jsonPath("$.data.authenticated").value(false));
  // 勾选：7 天 cookie，DB 过期时间也在 7 天内
  var remembered=write(post("/api/auth/login"),null,Map.of("username","choice_user","password","running-password","rememberMe",true),200);
  var cookie=remembered.getResponse().getCookie("PAOCHONG_REMEMBER");assertNotNull(cookie);
  assertEquals(604800,cookie.getMaxAge());
  var expires=jdbc.queryForObject("SELECT MAX(expires_at) FROM auth_remember_token",java.sql.Timestamp.class);
  assertTrue(expires.toInstant().isBefore(java.time.Instant.now().plus(java.time.Duration.ofDays(7)).plusSeconds(60)));
  assertTrue(expires.toInstant().isAfter(java.time.Instant.now().plus(java.time.Duration.ofDays(6))));
  // 旧客户端不传 rememberMe：默认记住（7 天），兼容旧版无条件长效登录
  var legacy=write(post("/api/auth/login"),null,Map.of("username","choice_user","password","running-password"),200);
  assertEquals(604800,legacy.getResponse().getCookie("PAOCHONG_REMEMBER").getMaxAge());
  // 存量 30 天 token：启动截断后不超过 7 天，不继续 30 天
  jdbc.update("UPDATE auth_remember_token SET expires_at=DATEADD('DAY',30,CURRENT_TIMESTAMP)");
  remember.truncateLegacyTokens();
  var truncated=jdbc.queryForObject("SELECT MAX(expires_at) FROM auth_remember_token",java.sql.Timestamp.class);
  assertTrue(truncated.toInstant().isBefore(java.time.Instant.now().plus(java.time.Duration.ofDays(7)).plusSeconds(60)),"存量 token 应截断到 7 天内: "+truncated);
  assertTrue(truncated.toInstant().isAfter(java.time.Instant.now().plus(java.time.Duration.ofDays(6))));
 }

 @Test void adminCanImpersonateNormalUserWithIsolatedTokenAndAudit()throws Exception{
  var created=register("runner_a");String id=data(created).path("user").path("id").asText();
  var manager=admin();
  var issued=write(post("/api/admin/users/"+id+"/impersonate"),manager,null,200);
  String token=data(issued).path("token").asText();assertFalse(token.isBlank());
  // 令牌以该用户身份访问用户端
  mvc.perform(get("/api/auth/status").session(manager).header("X-Paochong-Impersonate",token))
   .andExpect(jsonPath("$.data.user.username").value("runner_a"));
  // 令牌不能进管理端，管理端会话身份不被覆盖
  mvc.perform(get("/api/admin/users").header("X-Paochong-Impersonate",token)).andExpect(status().isUnauthorized());
  mvc.perform(get("/api/auth/status").session(manager)).andExpect(jsonPath("$.data.user.username").value("admin"));
  // 普通用户不能签发
  write(post("/api/admin/users/"+id+"/impersonate"),session(created),null,403);
  // 自身/管理员目标拦截（admin 自身即管理员）
  String adminId=jdbc.queryForObject("SELECT id FROM sys_user WHERE username='admin'",Long.class).toString();
  write(post("/api/admin/users/"+adminId+"/impersonate"),manager,null,409);
  // 停用账号拦截
  jdbc.update("UPDATE sys_user SET enabled=FALSE WHERE id=?",Long.valueOf(id));
  write(post("/api/admin/users/"+id+"/impersonate"),manager,null,409);
  // 停用后已签发令牌也失效
  mvc.perform(get("/api/auth/status").header("X-Paochong-Impersonate",token))
   .andExpect(jsonPath("$.data.authenticated").value(false));
  // 审计留痕
  assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM sys_admin_audit WHERE operation='USER_IMPERSONATE' AND target=?",Integer.class,id));
 }
}
