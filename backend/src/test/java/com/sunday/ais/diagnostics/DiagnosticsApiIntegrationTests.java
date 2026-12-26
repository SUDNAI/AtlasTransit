package com.sunday.ais.diagnostics;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DiagnosticsApiIntegrationTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    void returnsCausalBottleneckAndIncidentDiagnostics() throws Exception {
        mockMvc.perform(get("/api/v1/diagnostics/causal")
                        .param("portCode", "USLAX")
                        .param("startDate", "2024-06-01")
                        .param("endDate", "2024-08-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.portCode").value("USLAX"))
                .andExpect(jsonPath("$.data.nodes.length()").value(5))
                .andExpect(jsonPath("$.data.edges.length()").value(4))
                .andExpect(jsonPath("$.data.attribution.length()").value(4));

        mockMvc.perform(get("/api/v1/diagnostics/bottlenecks")
                        .param("portCode", "USLAX")
                        .param("startDate", "2024-06-01")
                        .param("endDate", "2024-08-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.funnel.length()").value(4))
                .andExpect(jsonPath("$.data.corridors.length()").value(6))
                .andExpect(jsonPath("$.data.hubs.length()").value(4));

        mockMvc.perform(get("/api/v1/diagnostics/incidents")
                        .param("portCode", "USLAX")
                        .param("startDate", "2024-07-01")
                        .param("endDate", "2024-07-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.portCode").value("USLAX"))
                .andExpect(jsonPath("$.data.counts.total").isNumber());
    }

    @Test
    void simulatesCorridorFaultAndValidatesBadInput() throws Exception {
        String corridorCode = jdbcTemplate.queryForObject(
                "SELECT corridor_code FROM land_corridors WHERE port_code = 'USLAX' ORDER BY corridor_code LIMIT 1",
                String.class);

        mockMvc.perform(post("/api/v1/diagnostics/fault-simulation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "portCode": "USLAX",
                                  "targetType": "CORRIDOR",
                                  "targetCode": "%s",
                                  "capacityDropPct": 70,
                                  "durationHours": 8,
                                  "startDate": "2024-07-01",
                                  "endDate": "2024-07-31"
                                }
                                """.formatted(corridorCode)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.targetCode").value(corridorCode))
                .andExpect(jsonPath("$.data.corridorImpacts.length()").value(6))
                .andExpect(jsonPath("$.data.recommendations.length()").value(3));

        mockMvc.perform(post("/api/v1/diagnostics/fault-simulation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "portCode": "USLAX",
                                  "targetType": "INVALID",
                                  "targetCode": "%s",
                                  "capacityDropPct": 50,
                                  "durationHours": 6
                                }
                                """.formatted(corridorCode)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
