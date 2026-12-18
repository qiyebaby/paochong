package com.running.studio.integration.coros;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CorosToolCompatibilityTest {
    private final ObjectMapper json=new ObjectMapper();
    private JsonNode tool(String name){return json.createObjectNode().put("name",name);}
    @Test void currentCatalogUsesSummaryForLegacyMetricRequests(){assertEquals("queryActivitySummary",CorosService.resolveTool("getActivityDetail",List.of(tool("queryActivityDetail"),tool("queryActivitySummary"))));}
    @Test void legacyCatalogStillUsesLegacyTool(){assertEquals("getActivityDetail",CorosService.resolveTool("getActivityDetail",List.of(tool("getActivityDetail"))));}
    @Test void equipmentDetailIsNotMistakenForMetricSummary(){assertEquals("getActivityDetail",CorosService.resolveTool("getActivityDetail",List.of(tool("queryActivityDetail"))));}
    @Test void otherRequestsKeepTheirNames(){assertEquals("queryActivityLapData",CorosService.resolveTool("queryActivityLapData",List.of(tool("queryActivityLapData"),tool("queryActivitySummary"))));}
}
