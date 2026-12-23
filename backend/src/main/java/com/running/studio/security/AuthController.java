package com.running.studio.security;

import com.running.studio.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AuthController {
    public record PasswordInput(@NotBlank @Size(min = 8, max = 72) String password) {}
    // rememberMe 可空：旧客户端不传时默认 true（与新版登录页默认勾选一致）
    public record LoginInput(@NotBlank @Size(max = 64) String username, @NotBlank @Size(max = 72) String password, Boolean rememberMe) {}
    public record UserView(String id,String username,String nickname,String role,java.util.List<String> permissions) {}
    public record Status(boolean setupRequired, boolean authenticated, String localUsername, UserView user) {}
    @org.springframework.beans.factory.annotation.Value("${studio.accounts.legacy-setup-enabled:false}") private boolean legacySetup;
    public record RegisterInput(@NotBlank @Size(max=32) String username,@Size(max=100) String nickname,@NotBlank @Size(min=8,max=72) String password,@NotBlank @Size(max=72) String confirmPassword){}
    private final LocalAccountService accounts;
    private final AuthenticationManager manager;
    private final SecurityContextRepository repository;
    private final SessionAuthenticationStrategy sessions;
    private final LoginLimiter limiter;private final RememberMeService remember;
    public AuthController(LocalAccountService accounts, AuthenticationManager manager, SecurityContextRepository repository, SessionAuthenticationStrategy sessions, LoginLimiter limiter, RememberMeService remember) { this.accounts=accounts;this.manager=manager;this.repository=repository;this.sessions=sessions;this.limiter=limiter;this.remember=remember; }
    private Status status(Authentication authentication) {
        var user = authentication != null && authentication.getPrincipal() instanceof StudioPrincipal principal ? principal : null;
        return new Status(legacySetup&&accounts.setupRequired(), user != null, accounts.local().getUsername(), user == null ? null : new UserView(user.getId().toString(),user.getUsername(),user.getNickname(),user.getRole(),user.getAuthorities().stream().map(a->a.getAuthority()).filter(a->!a.startsWith("ROLE_")).sorted().toList()));
    }
    @GetMapping("/status") public ApiResponse<Status> statusView(Authentication authentication) { return ApiResponse.success(status(authentication)); }
    @GetMapping("/csrf") public ApiResponse<Map<String,String>> csrf(CsrfToken token) { return ApiResponse.success(Map.of("token",token.getToken(),"headerName",token.getHeaderName())); }
    private ApiResponse<Status> authenticate(String username, String password, boolean rememberMe, HttpServletRequest request, HttpServletResponse response) {
        LocalAccountService.password(password,1);username=username.trim().toLowerCase(java.util.Locale.ROOT);String key=request.getRemoteAddr()+":"+username;limiter.check(key);
        try {
            var authentication=manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(username,password));
            sessions.onAuthentication(authentication,request,response);
            var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(authentication);SecurityContextHolder.setContext(context);repository.saveContext(context,request,response);limiter.succeeded(key);var principal=(StudioPrincipal)authentication.getPrincipal();accounts.loggedIn(principal.getId());if(rememberMe)remember.issue(principal.getId(),principal.getAuthVersion(),response);else remember.revoke(request,response);// 未勾选：不发长效 cookie，并吊销/清除浏览器残留的旧 remember token，只留会话 cookie
            return ApiResponse.success(status(authentication));
        } catch(AuthenticationException exception) { limiter.failed(key);throw exception; }
    }
    @PostMapping("/setup") public ApiResponse<Status> setup(@Valid @RequestBody PasswordInput input,HttpServletRequest request,HttpServletResponse response) { if(!legacySetup)throw new com.running.studio.common.ApiException(410,"请使用注册功能创建账号");return authenticate(accounts.setup(input.password()),input.password(),true,request,response); }
    @PostMapping("/register") public ApiResponse<Status> register(@Valid @RequestBody RegisterInput input,HttpServletRequest request,HttpServletResponse response){String key=request.getRemoteAddr()+":register";limiter.check(key);limiter.failed(key);var user=accounts.register(input.username(),input.nickname(),input.password(),input.confirmPassword());return authenticate(user.getUsername(),input.password(),true,request,response);}
    @PostMapping("/login") public ApiResponse<Status> login(@Valid @RequestBody LoginInput input,HttpServletRequest request,HttpServletResponse response) { return authenticate(input.username(),input.password(),input.rememberMe()==null||input.rememberMe(),request,response); }
}
