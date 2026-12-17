package com.running.studio;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.analytics.RunningAnalyticsService;
import com.running.studio.common.ApiException;
import com.running.studio.config.DatabasePathInitializer;
import com.running.studio.device.service.DeviceService;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.*;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(classes={RunningStudioApplication.class,RunningAnalyticsIntegrationTest.FrozenClock.class})
@AutoConfigureMockMvc @ActiveProfiles("test") @ContextConfiguration(initializers=DatabasePathInitializer.class)
class RunningAnalyticsIntegrationTest {
    static final Path DIRECTORY=TestDatabase.directory();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry values){values.add("studio.data-directory",()->DIRECTORY.toString().replace('\\','/'));values.add("spring.datasource.password",()->"isolated-analytics");}
    @TestConfiguration static class FrozenClock{@Bean @Primary Clock fixedClock(){return Clock.fixed(Instant.parse("2026-12-14T04:00:00Z"),ZoneOffset.UTC);}}
    @Autowired RunningAnalyticsService service;@Autowired RunningActivityMapper mapper;@Autowired JdbcTemplate jdbc;@Autowired MockMvc mvc;@Autowired ObjectMapper json;
    @BeforeEach void reset(){jdbc.update("DELETE FROM running_activity");jdbc.update("DELETE FROM sys_user WHERE id<>1");jdbc.update("UPDATE sys_user SET password_hash=NULL WHERE id=1");}
    RunningActivity row(String time,String provider,BigDecimal distance,Integer duration,Integer heart){var row=new RunningActivity();row.setUserId(1L);row.setProviderCode(provider);row.setExternalActivityId(java.util.UUID.randomUUID().toString());row.setSportType("OUTDOOR_RUN");row.setActivityName("isolated analytics fixture");row.setStartTime(LocalDateTime.ofInstant(Instant.parse(time),ZoneOffset.UTC));row.setDistanceM(distance);row.setDurationS(duration);row.setAverageHeartRate(heart);row.setVersion(0);row.setDeleted(false);row.setCreatedAt(DeviceService.now());row.setUpdatedAt(row.getCreatedAt());return row;}
    void insert(RunningActivity row){mapper.insert(row);}
    @Test void emptyStatisticsAndTrendAreExplicit(){var view=service.overview(1L,"30D","Asia/Shanghai",null);assertEquals(0,view.metrics().runCount());assertEquals(BigDecimal.ZERO,view.metrics().distanceM());assertEquals(0L,view.metrics().durationS());assertNull(view.metrics().averagePaceSeconds());assertNull(view.metrics().averageHeartRate());assertEquals(30,view.trend().size());assertTrue(view.sources().isEmpty());assertTrue(view.recentActivities().isEmpty());}
    @Test void paceUsesPairedDistanceAndTimeWhileHeartUsesTimeWeights(){insert(row("2026-12-12T00:00:00Z","COROS",BigDecimal.valueOf(1000),300,100));var second=row("2026-12-12T01:00:00Z","COROS",BigDecimal.valueOf(10000),5000,180);second.setMovingDurationS(2000);insert(second);insert(row("2026-12-12T02:00:00Z","MANUAL",BigDecimal.valueOf(5000),null,170));insert(row("2026-12-12T03:00:00Z","MANUAL",null,1000,null));var summary=service.overview(1L,"7D","Asia/Shanghai",null).metrics();assertEquals(4,summary.runCount());assertEquals(0,BigDecimal.valueOf(16000).compareTo(summary.distanceM()));assertEquals(3300L,summary.durationS());assertEquals(new BigDecimal("209.091"),summary.averagePaceSeconds());assertEquals(new BigDecimal("169.6"),summary.averageHeartRate());assertEquals(2,summary.paceSamples());assertEquals(2,summary.heartRateSamples());assertEquals(3,summary.distanceSamples());assertEquals(3,summary.durationSamples());}
    @Test void missingMetricsDoNotBecomeZeroOrUnweightedHeart(){insert(row("2026-12-12T00:00:00Z","COROS",null,null,160));var result=service.overview(1L,"7D","Asia/Shanghai",null);assertNull(result.metrics().distanceM());assertNull(result.metrics().durationS());assertNull(result.metrics().averagePaceSeconds());assertNull(result.metrics().averageHeartRate());assertNull(result.trend().stream().filter(point->point.period().equals("2026-12-12")).findFirst().orElseThrow().metrics().distanceM());}
    @Test void timezoneUsesLocalDayAndHalfOpenRange(){insert(row("2026-12-07T16:00:00Z","COROS",BigDecimal.ONE,1,null));insert(row("2026-12-07T15:59:59Z","COROS",BigDecimal.ONE,1,null));insert(row("2026-12-14T16:00:00Z","COROS",BigDecimal.ONE,1,null));assertEquals(1,service.overview(1L,"7D","Asia/Shanghai",null).metrics().runCount());assertEquals(1,service.overview(1L,"7D","Asia/Shanghai",null).trend().get(0).metrics().runCount());assertEquals(1,service.overview(1L,"7D","UTC",null).metrics().runCount());}
    @Test void sourceDeletedAndOtherUserRecordsAreIsolated(){insert(row("2026-12-12T00:00:00Z","COROS",BigDecimal.TEN,10,null));insert(row("2026-12-12T01:00:00Z","MANUAL",BigDecimal.TEN,10,null));var removed=row("2026-12-12T02:00:00Z","COROS",BigDecimal.TEN,10,null);removed.setDeleted(true);insert(removed);jdbc.update("INSERT INTO sys_user(id,username,nickname) VALUES(2,'isolated-other','fixture')");var other=row("2026-12-12T03:00:00Z","COROS",BigDecimal.TEN,10,null);other.setUserId(2L);insert(other);assertEquals(2,service.overview(1L,"ALL","Asia/Shanghai",null).metrics().runCount());assertEquals(1,service.overview(1L,"ALL","Asia/Shanghai","COROS").metrics().runCount());assertEquals(1,service.overview(2L,"ALL","Asia/Shanghai",null).metrics().runCount());assertEquals(2,service.overview(1L,"ALL","Asia/Shanghai",null).sources().size());}
    @Test void yearAndLongHistoryUseMonthlyBucketsAndRecentOrder(){insert(row("2026-09-01T00:00:00Z","COROS",BigDecimal.ONE,1,null));insert(row("2026-12-12T00:00:00Z","COROS",BigDecimal.ONE,1,null));var year=service.overview(1L,"YEAR","Asia/Shanghai",null);assertEquals("MONTH",year.granularity());assertEquals(12,year.trend().size());assertEquals("MONTH",service.overview(1L,"ALL","Asia/Shanghai",null).granularity());assertEquals("2026-12-12T00:00:00Z",year.recentActivities().get(0).startTime().toString());assertEquals(1,service.overview(1L,"MONTH","Asia/Shanghai",null).metrics().runCount());}
    @Test void badFiltersCannotProduceSilentResults(){assertThrows(ApiException.class,()->service.overview(1L,"BAD","UTC",null));assertThrows(ApiException.class,()->service.overview(1L,"ALL","INVALID",null));assertThrows(ApiException.class,()->service.overview(1L,"ALL","UTC","UNKNOWN"));}
    @Test void httpIsAuthenticatedAndReturnsValidatedRealStatistics()throws Exception{mvc.perform(get("/api/analytics/running-overview")).andExpect(status().isUnauthorized());var csrf=mvc.perform(get("/api/auth/csrf")).andReturn();var token=json.readTree(csrf.getResponse().getContentAsString()).path("data");var setup=mvc.perform(post("/api/auth/setup").session((MockHttpSession)csrf.getRequest().getSession()).header(token.path("headerName").asText(),token.path("token").asText()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("password","isolated-analytics-password")))).andExpect(status().isOk()).andReturn();var session=(MockHttpSession)setup.getRequest().getSession();insert(row("2026-12-12T00:00:00Z","COROS",BigDecimal.valueOf(5000),1500,150));mvc.perform(get("/api/analytics/running-overview?range=7D&provider=COROS").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.data.metrics.runCount").value(1)).andExpect(jsonPath("$.data.metrics.averagePaceSeconds").value(300));mvc.perform(get("/api/analytics/running-overview?range=BAD").session(session)).andExpect(status().isBadRequest());}
}
