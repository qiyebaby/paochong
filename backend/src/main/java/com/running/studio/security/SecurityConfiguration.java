package com.running.studio.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, ObjectMapper mapper, CsrfTokenRepository csrf, SecurityContextRepository contexts, LocalAccountService accounts, org.springframework.jdbc.core.JdbcTemplate jdbc, RememberMeService remember) throws Exception {
        http.authorizeHttpRequests(auth -> auth
            .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
            .requestMatchers(HttpMethod.POST, "/api/huawei/trainingcamp/bookmark-connect").permitAll()
            .requestMatchers(HttpMethod.GET, "/api/system/info").authenticated()
            .requestMatchers(HttpMethod.GET, "/api/auth/status", "/api/auth/csrf").permitAll()
            .requestMatchers(HttpMethod.POST, "/api/auth/setup", "/api/auth/login", "/api/auth/register").permitAll()
            .requestMatchers(HttpMethod.GET, "/api/generated-images/**").authenticated()
            .requestMatchers("/api/admin/**").hasRole("ADMIN")
            .requestMatchers("/api/profile", "/api/profile/**").authenticated()
            .requestMatchers("/api/maps/**","/_AMapService/**").access((authz,context)->new org.springframework.security.authorization.AuthorizationDecision(authz.get().getAuthorities().stream().anyMatch(a->java.util.Set.of("running:access","settings:read").contains(a.getAuthority()))))
            .requestMatchers("/api/dashboard/overview", "/api/dashboard/goals", "/api/activities/**", "/api/analytics/**", "/api/poster/**").hasAuthority("running:access")
            .requestMatchers("/api/devices/*/coros/**").access((authz,context)->new org.springframework.security.authorization.AuthorizationDecision(authz.get().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("device:manage"))&&authz.get().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("running:access"))))
            .requestMatchers("/api/fit-import/**").access((authz,context)->new org.springframework.security.authorization.AuthorizationDecision(authz.get().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("fit:import"))&&authz.get().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("running:access"))))
            .requestMatchers("/api/club/**").access((authz,context)->new org.springframework.security.authorization.AuthorizationDecision(authz.get().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("club:access"))&&authz.get().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("running:access"))))
            .requestMatchers("/api/ranking/**").access((authz,context)->new org.springframework.security.authorization.AuthorizationDecision(authz.get().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ranking:access"))&&authz.get().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("running:access"))))
            .requestMatchers("/api/races/**").access((authz,context)->new org.springframework.security.authorization.AuthorizationDecision(authz.get().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("race:access"))&&authz.get().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("running:access"))))
            .requestMatchers("/api/devices/**", "/api/device-sync-logs").hasAuthority("device:manage")
            .requestMatchers("/api/platforms").authenticated()
            .requestMatchers("/error").permitAll()
            .anyRequest().denyAll());
        http.addFilterAfter(new RememberMeFilter(remember,accounts,contexts),org.springframework.security.web.context.SecurityContextHolderFilter.class);
        http.addFilterAfter(new AccountSessionFilter(accounts),RememberMeFilter.class);
        http.addFilterAfter(new ImpersonationFilter(jdbc,accounts,contexts),AccountSessionFilter.class);
        // CSRF, frame protection, and other Spring Security defaults remain enabled.
        http.csrf(config -> config.csrfTokenRepository(csrf).ignoringRequestMatchers(request -> request.getHeader(ImpersonationFilter.HEADER) != null
            || "/api/huawei/trainingcamp/bookmark-connect".equals(request.getRequestURI())));
        // 书签脚本从 https://health.cloud.huawei.com 跨源回传到本机：仅放行该来源与该接口，
        // 并允许 Chrome Private Network Access 预检（公网页面 -> localhost）。
        http.cors(config -> config.configurationSource(request -> {
            if (!"/api/huawei/trainingcamp/bookmark-connect".equals(request.getRequestURI())) return null;
            var cors = new org.springframework.web.cors.CorsConfiguration();
            cors.setAllowedOrigins(java.util.List.of("https://health.cloud.huawei.com"));
            cors.setAllowedMethods(java.util.List.of("POST", "OPTIONS"));
            cors.setAllowedHeaders(java.util.List.of("Content-Type"));
            cors.setAllowPrivateNetwork(true);
            cors.setMaxAge(600L);
            return cors;
        }));
        http.securityContext(config -> config.securityContextRepository(contexts));
        http.logout(config -> config.logoutUrl("/api/auth/logout").deleteCookies("JSESSIONID").addLogoutHandler((request,response,auth) -> remember.revoke(request,response)).logoutSuccessHandler((request,response,auth) -> { response.setContentType("application/json;charset=UTF-8");mapper.writeValue(response.getOutputStream(),ApiResponse.success(null)); }));
        http.headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'")));
        http.exceptionHandling(errors -> errors
            .accessDeniedHandler((request, response, exception) -> {
                response.setStatus(403); response.setContentType("application/json;charset=UTF-8");
                mapper.writeValue(response.getOutputStream(), ApiResponse.error(403, "请求未通过安全校验，请刷新后重试"));
            })
            .authenticationEntryPoint((request, response, exception) -> {
                int status=request.getRequestURI().startsWith("/api/profile") || request.getRequestURI().startsWith("/api/admin") || request.getRequestURI().equals("/api/platforms") || request.getRequestURI().startsWith("/api/maps/") || request.getRequestURI().startsWith("/_AMapService/") || request.getRequestURI().startsWith("/api/devices") || request.getRequestURI().equals("/api/device-sync-logs") || request.getRequestURI().startsWith("/api/fit-import") || request.getRequestURI().startsWith("/api/club") || request.getRequestURI().startsWith("/api/ranking") || request.getRequestURI().startsWith("/api/races") || request.getRequestURI().startsWith("/api/activities") || request.getRequestURI().startsWith("/api/analytics") || request.getRequestURI().startsWith("/api/dashboard/") || request.getRequestURI().startsWith("/api/poster/") || request.getRequestURI().equals("/api/system/info") ? 401 : 403;
                response.setStatus(status); response.setContentType("application/json;charset=UTF-8");
                mapper.writeValue(response.getOutputStream(), ApiResponse.error(status, status==401?"请先登录":"当前操作未开放"));
            }));
        return http.build();
    }
    @Bean
    UserDetailsService userDetailsService(LocalAccountService accounts) { return accounts::load; }
    @Bean AuthenticationManager authenticationManager(UserDetailsService users, PasswordEncoder encoder) { var provider=new DaoAuthenticationProvider(users);provider.setPasswordEncoder(encoder);return new ProviderManager(provider); }
    @Bean SecurityContextRepository securityContexts() { return new HttpSessionSecurityContextRepository(); }
    @Bean CsrfTokenRepository csrfTokens() { return new HttpSessionCsrfTokenRepository(); }
    @Bean SessionAuthenticationStrategy sessionAuthenticationStrategy(CsrfTokenRepository csrf) {
        return new CompositeSessionAuthenticationStrategy(java.util.List.of(new ChangeSessionIdAuthenticationStrategy(),new CsrfAuthenticationStrategy(csrf)));
    }
}
