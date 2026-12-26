package com.sunday.ais.analytics;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AnalyticsControllerTests {
    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private ObjectMapper objectMapper;

    @Test
    void overviewAndDailyHaveContractEnvelope() throws Exception {
        mockMvc.perform(get("/api/v1/analytics/overview")
                        .param("start", "2024-07-01").param("end", "2024-07-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.startDate").value("2024-07-01"))
                .andExpect(jsonPath("$.data.ports.length()").value(3));
        mockMvc.perform(get("/api/v1/analytics/ports/USLAX/daily")
                        .param("start", "2024-07-01").param("end", "2024-07-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.portCode").value("USLAX"))
                .andExpect(jsonPath("$.data.series").isArray());
    }

    @Test
    void validatesDatesAndUnknownPort() throws Exception {
        mockMvc.perform(get("/api/v1/analytics/overview")
                        .param("start", "2024-01-01").param("end", "2025-01-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(get("/api/v1/analytics/overview")
                        .param("start", "2024-07-02").param("end", "2024-07-01"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/analytics/ports/UNKNOWN/daily")
                        .param("start", "2024-07-01").param("end", "2024-07-02"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void validatesPortCallFiltersAndPagination() throws Exception {
        var route = get("/api/v1/analytics/ports/USLAX/port-calls")
                .param("start", "2024-07-01T00:00:00Z")
                .param("end", "2024-07-02T00:00:00Z");
        mockMvc.perform(route.param("stayType", "INVALID"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(get("/api/v1/analytics/ports/USLAX/port-calls")
                        .param("start", "2024-07-01T00:00:00Z")
                        .param("end", "2024-07-02T00:00:00Z")
                        .param("sortBy", "id"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/analytics/ports/USLAX/port-calls")
                        .param("start", "2024-07-01T00:00:00Z")
                        .param("end", "2024-07-02T00:00:00Z")
                        .param("page", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/analytics/ports/USLAX/port-calls")
                        .param("start", "2024-07-01T00:00:00+08:00")
                        .param("end", "2024-07-02T00:00:00Z"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void blankOptionalFiltersAreIgnored() throws Exception {
        mockMvc.perform(get("/api/v1/analytics/ports/USLAX/port-calls")
                        .param("start", "2024-07-01T00:00:00Z")
                        .param("end", "2024-07-02T00:00:00Z")
                        .param("category", " "))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/vessels/search")
                        .param("portCode", "").param("category", ""))
                .andExpect(status().isOk());
    }

    @Test
    void overviewCountsPortCallsUsingUtcDateBoundaries() throws Exception {
        String body = mockMvc.perform(get("/api/v1/analytics/overview")
                        .param("start", "2024-07-01").param("end", "2024-07-01"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long expected = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM port_calls
                WHERE port_code = 'USLAX' AND entered_at >= ? AND entered_at < ?
                """, Long.class,
                OffsetDateTime.parse("2024-07-01T00:00:00Z"),
                OffsetDateTime.parse("2024-07-02T00:00:00Z"));
        var ports = objectMapper.readTree(body).path("data").path("ports");
        for (var port : ports) {
            if ("USLAX".equals(port.path("portCode").asText())) {
                assertThat(port.path("totalPortCalls").asLong()).isEqualTo(expected);
                return;
            }
        }
        throw new AssertionError("USLAX missing from overview");
    }
}
