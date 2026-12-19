package com.running.studio.security;
import com.running.studio.admin.aiuser.AiUserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 管理端一键登录 AI 用户的独立令牌过滤器。
 * 令牌只在新标签页 sessionStorage 中、随请求头发送；管理端仍走原 JSESSIONID 会话，
 * 两者互不覆盖、不互踢。令牌不能访问 /api/admin/**。
 */
public class ImpersonationFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Paochong-Impersonate";
    private final JdbcTemplate jdbc;
    private final LocalAccountService accounts;
    private final SecurityContextRepository contexts;
    public ImpersonationFilter(JdbcTemplate jdbc, LocalAccountService accounts, SecurityContextRepository contexts) {
        this.jdbc = jdbc; this.accounts = accounts; this.contexts = contexts;
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var originalContext = SecurityContextHolder.getContext();
        var original = originalContext.getAuthentication();
        boolean applied = false;
        String token = request.getHeader(HEADER);
        String uri = request.getRequestURI();
        if (token != null && !token.isBlank() && !uri.startsWith("/api/admin/")) {
            var ids = jdbc.queryForList(
                    "SELECT user_id FROM ai_impersonation_token WHERE token_hash=? AND expires_at>CURRENT_TIMESTAMP",
                    Long.class, AiUserService.sha256(token.trim()));
            if (!ids.isEmpty()) {
                var user = accounts.byId(ids.get(0));
                if (user != null && Boolean.TRUE.equals(user.getEnabled())) {
                    var principal = accounts.principal(user);
                    // 换全新 context，避免触发原会话的延迟保存把 AI 身份写回管理端 session
                    var impersonated = SecurityContextHolder.createEmptyContext();
                    impersonated.setAuthentication(
                            UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
                    SecurityContextHolder.setContext(impersonated);
                    applied = true;
                }
            }
        }
        try {
            // 令牌请求使用隔离的临时 session，避免身份被写回管理端 JSESSIONID（并发下也会互踢）
            chain.doFilter(applied ? new IsolatedSessionRequest(request) : request, response);
        } finally {
            // 恢复原会话身份，避免令牌身份被写回 JSESSIONID 会话导致管理端被踢
            if (applied) SecurityContextHolder.setContext(originalContext);
        }
    }

    static class IsolatedSessionRequest extends HttpServletRequestWrapper {
        private final HttpSession session = new TransientSession();
        IsolatedSessionRequest(HttpServletRequest request) { super(request); }
        @Override public HttpSession getSession() { return session; }
        @Override public HttpSession getSession(boolean create) { return session; }
    }

    static class TransientSession implements HttpSession {
        private final java.util.Map<String, Object> attrs = new java.util.concurrent.ConcurrentHashMap<>();
        private final String id = java.util.UUID.randomUUID().toString();
        private final long created = System.currentTimeMillis();
        public long getCreationTime() { return created; }
        public String getId() { return id; }
        public long getLastAccessedTime() { return created; }
        public jakarta.servlet.ServletContext getServletContext() { return null; }
        public void setMaxInactiveInterval(int interval) {}
        public int getMaxInactiveInterval() { return 7200; }
        public Object getAttribute(String name) { return attrs.get(name); }
        public java.util.Enumeration<String> getAttributeNames() { return java.util.Collections.enumeration(attrs.keySet()); }
        public void setAttribute(String name, Object value) { if (value == null) attrs.remove(name); else attrs.put(name, value); }
        public void removeAttribute(String name) { attrs.remove(name); }
        public void invalidate() { attrs.clear(); }
        public boolean isNew() { return true; }
    }
}
