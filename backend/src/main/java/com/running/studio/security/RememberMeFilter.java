package com.running.studio.security;
import jakarta.servlet.*;import jakarta.servlet.http.*;import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;
/** session 已失效（后端重启等）时凭长效 cookie 自动恢复登录。一键登录 AI 身份时跳过，保持会话隔离。 */
public class RememberMeFilter extends OncePerRequestFilter{
 private final RememberMeService remember;private final LocalAccountService accounts;private final SecurityContextRepository contexts;
 public RememberMeFilter(RememberMeService remember,LocalAccountService accounts,SecurityContextRepository contexts){this.remember=remember;this.accounts=accounts;this.contexts=contexts;}
 protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException{
  var auth=SecurityContextHolder.getContext().getAuthentication();
  boolean loggedIn=auth!=null&&auth.getPrincipal() instanceof StudioPrincipal;
  if(!loggedIn&&request.getHeader(ImpersonationFilter.HEADER)==null
      &&!"/api/auth/logout".equals(request.getRequestURI())
      &&!("/api/auth/login".equals(request.getRequestURI())||"/api/auth/register".equals(request.getRequestURI())||"/api/auth/setup".equals(request.getRequestURI()))){ // 登录/注册显式建会话，不先消费旧 remember cookie，避免未勾选时轮换残留
   var remembered=remember.consume(request,response);
   if(remembered!=null){
    var user=accounts.byId(remembered.userId());
    if(user!=null&&Boolean.TRUE.equals(user.getEnabled())&&user.getAuthVersion()==remembered.authVersion()){
     var principal=accounts.principal(user);
     var context=SecurityContextHolder.createEmptyContext();
     context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal,null,principal.getAuthorities()));
     SecurityContextHolder.setContext(context);contexts.saveContext(context,request,response);
    }else remember.revoke(request,response);
   }
  }
  chain.doFilter(request,response);}
}
