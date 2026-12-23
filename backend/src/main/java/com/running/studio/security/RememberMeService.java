package com.running.studio.security;
import jakarta.servlet.http.*;
import java.nio.charset.StandardCharsets;import java.security.*;import java.sql.Timestamp;import java.time.*;import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.stereotype.Service;
/** 记住我：7 天滑动续期的 remember token，数据库只存 SHA-256 哈希。
 *  后端重启/代码更新只丢内存 session，勾选记住我的浏览器凭此 cookie 自动恢复登录；
 *  未勾选只靠 JSESSIONID 会话 cookie（无 Max-Age，浏览器关闭即失效）。 */
@Service public class RememberMeService implements org.springframework.boot.ApplicationRunner {
 public static final String COOKIE="PAOCHONG_REMEMBER";
 static final Duration TTL=Duration.ofDays(7);
 private final JdbcTemplate jdbc;private final SecureRandom random=new SecureRandom();
 public RememberMeService(JdbcTemplate jdbc){this.jdbc=jdbc;}
 /** 存量迁移：旧版 30 天 token 在后端启动时一律截断到启动后 7 天，不再继续 30 天；
  *  截断后首次访问仍可恢复并轮换为新的 7 天 token，7 天内未访问则自然过期需重新登录。 */
 public void run(org.springframework.boot.ApplicationArguments args){truncateLegacyTokens();}
 public void truncateLegacyTokens(){
  var cap=Timestamp.from(Instant.now().plus(TTL));
  jdbc.update("UPDATE auth_remember_token SET expires_at=? WHERE expires_at>?",cap,cap);
  jdbc.update("DELETE FROM auth_remember_token WHERE expires_at<CURRENT_TIMESTAMP");}
 static String sha256(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 private String newToken(){byte[] b=new byte[32];random.nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
 private void writeCookie(HttpServletResponse response,String value,int maxAge){
  var cookie=new Cookie(COOKIE,value);cookie.setHttpOnly(true);cookie.setPath("/");cookie.setMaxAge(maxAge);
  cookie.setAttribute("SameSite","Strict");response.addCookie(cookie);}
 public void issue(long userId,int authVersion,HttpServletResponse response){
  String token=newToken();var now=Instant.now();
  jdbc.update("INSERT INTO auth_remember_token(token_hash,user_id,auth_version,expires_at) VALUES(?,?,?,?)",
   sha256(token),userId,authVersion,Timestamp.from(now.plus(TTL)));
  jdbc.update("DELETE FROM auth_remember_token WHERE expires_at<CURRENT_TIMESTAMP");
  writeCookie(response,token,(int)TTL.toSeconds());}
 public record Remembered(long userId,int authVersion){}
 /** 校验 cookie；有效则轮换 token 并滑动续期 7 天，返回身份。
  *  后端重启恢复瞬间多个并发请求会带同一旧 token：旧 token 留 2 分钟宽限、
  *  未知 token 不清 cookie，避免竞态输家把赢家刚轮换的新 cookie 清掉导致掉登录。 */
 public Remembered consume(HttpServletRequest request,HttpServletResponse response){
  String token=read(request);if(token==null)return null;
  var rows=jdbc.query("SELECT user_id,auth_version FROM auth_remember_token WHERE token_hash=? AND expires_at>CURRENT_TIMESTAMP",
   (rs,i)->new Remembered(rs.getLong(1),rs.getInt(2)),sha256(token));
  if(rows.isEmpty())return null;
  var grace=Timestamp.from(Instant.now().plus(Duration.ofMinutes(2)));
  jdbc.update("UPDATE auth_remember_token SET expires_at=? WHERE token_hash=? AND expires_at>?",grace,sha256(token),grace);
  var remembered=rows.get(0);issue(remembered.userId(),remembered.authVersion(),response);return remembered;}
 public void revoke(HttpServletRequest request,HttpServletResponse response){
  String token=read(request);
  if(token!=null)jdbc.update("DELETE FROM auth_remember_token WHERE token_hash=?",sha256(token));
  writeCookie(response,"",0);}
 private String read(HttpServletRequest request){
  if(request.getCookies()==null)return null;
  for(var c:request.getCookies())if(COOKIE.equals(c.getName())&&c.getValue()!=null&&!c.getValue().isBlank())return c.getValue();
  return null;}
}
