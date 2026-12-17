package com.running.studio;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.running.studio.security.StudioPrincipal;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import com.running.studio.config.DatabasePathInitializer;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ContextConfiguration(initializers = DatabasePathInitializer.class)
class ApiIntegrationTest {
    static final Path DIRECTORY = TestDatabase.directory();
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("studio.data-directory", () -> DIRECTORY.toString().replace('\\', '/'));
        properties.add("spring.datasource.password", () -> UUID.randomUUID().toString());
    }
    @Autowired MockMvc mvc;
    @Test void healthUsesDatabase() throws Exception { mvc.perform(get("/api/health")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.database").value("UP")).andExpect(header().exists("X-Request-Id")); }
    private StudioPrincipal runner() { return new StudioPrincipal(1L,"local","跑者","unused"); }
    private RequestPostProcessor user(StudioPrincipal principal) {
        return request -> {
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal,null,principal.getAuthorities()));
            var session = new MockHttpSession();
            session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,context);
            request.setSession(session);
            return request;
        };
    }
    @Test void infoUsesH2AndNoExternalServices() throws Exception { mvc.perform(get("/api/system/info").with(user(runner()))).andExpect(status().isOk()).andExpect(jsonPath("$.data.databaseEngine").value("H2")).andExpect(jsonPath("$.data.externalServices").isEmpty()); }
    @Test void overviewUsesRealEmptyStatistics() throws Exception { mvc.perform(get("/api/dashboard/overview").with(user(runner()))).andExpect(status().isOk()).andExpect(jsonPath("$.data.lifetime.runCount").value(0)).andExpect(jsonPath("$.data.current.recentActivities").isEmpty()).andExpect(jsonPath("$.data.current.metrics.averageHeartRate").isEmpty()); }
    @Test void overviewAndSystemRequireLogin() throws Exception { mvc.perform(get("/api/dashboard/overview")).andExpect(status().isUnauthorized()); mvc.perform(get("/api/system/info")).andExpect(status().isUnauthorized()); }
    @Test void invalidParametersReturn400() throws Exception { mvc.perform(get("/api/dashboard/overview?range=invalid").with(user(runner()))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400)); }
    @Test void writesAndConsoleRemainProtected() throws Exception { mvc.perform(post("/api/dashboard/overview")).andExpect(status().isForbidden()); mvc.perform(get("/h2-console")).andExpect(status().isForbidden()); }
}
