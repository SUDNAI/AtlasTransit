package com.sunday.ais;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class Task03ApiIntegrationTests {
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    void portsAndZonesMatchContract() throws Exception {
        String portsResponse = mockMvc.perform(get("/api/v1/ports"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.message").value("success"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].boundingBox.west").isNumber())
                .andExpect(jsonPath("$.data[0].availableTimeRange.start").exists())
                .andReturn().getResponse().getContentAsString();
        JsonNode ports = objectMapper.readTree(portsResponse).path("data");
        for (JsonNode port : ports) {
            assertThat(port.path("availableTimeRange").path("endExclusive").asText())
                    .endsWith("T00:00:00Z");
        }
        mockMvc.perform(get("/api/v1/ports/USLAX/zones"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value("FeatureCollection"))
                .andExpect(jsonPath("$.data.features.length()").value(3))
                .andExpect(jsonPath("$.data.features[0].geometry.type").value("MultiPolygon"))
                .andExpect(jsonPath("$.data.features[0].properties.portCode").value("USLAX"));
        mockMvc.perform(get("/api/v1/ports/UNKNOWN/zones"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mockMvc.perform(get("/api/v1/no-such-route"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void playbackUsesLastObservationInEachBucket() throws Exception {
        String response = mockMvc.perform(get("/api/v1/ports/USLAX/playback")
                        .param("start", "2024-07-01T12:00:00Z")
                        .param("end", "2024-07-01T13:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.pointSchema[6]").value("navStatus"))
                .andReturn().getResponse().getContentAsString();
        JsonNode data = objectMapper.readTree(response).path("data");
        assertThat(data.path("frames").size()).isPositive();
        JsonNode frame = data.path("frames").get(0);
        JsonNode point = frame.path("points").get(0);
        assertThat(point.size()).isEqualTo(7);
        assertThat(data.path("vessels").has(point.get(0).asText())).isTrue();
        Instant bucket = Instant.parse(frame.path("ts").asText());
        Map<String, Object> latest = jdbcTemplate.queryForMap("""
                SELECT lon, lat FROM ais_positions
                WHERE port_code = 'USLAX' AND mmsi = ?
                  AND base_date_time >= ? AND base_date_time < ?
                ORDER BY base_date_time DESC LIMIT 1
                """, point.get(0).asLong(), OffsetDateTime.ofInstant(bucket, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(bucket.plusSeconds(300), ZoneOffset.UTC));
        assertThat(point.get(1).asDouble()).isEqualTo(((Number) latest.get("lon")).doubleValue());
        assertThat(point.get(2).asDouble()).isEqualTo(((Number) latest.get("lat")).doubleValue());
    }

    @Test
    void rejectsInvalidPlaybackParametersWithWrappedErrors() throws Exception {
        mockMvc.perform(get("/api/v1/ports/USLAX/playback")
                        .param("start", "2024-07-01T12:00:00Z")
                        .param("end", "2024-07-01T12:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(get("/api/v1/ports/USLAX/playback")
                        .param("start", "2024-07-01T00:00:00Z")
                        .param("end", "2024-07-02T00:00:01Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(get("/api/v1/ports/USLAX/playback")
                        .param("start", "2024-07-01T12:00:00Z")
                        .param("end", "2024-07-01T13:00:00Z")
                        .param("bucketSeconds", "120"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(get("/api/v1/ports/USLAX/playback")
                        .param("end", "2024-07-01T13:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void vesselSearchDetailAndTrackMatchContract() throws Exception {
        String search = mockMvc.perform(get("/api/v1/vessels/search")
                        .param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(2))
                .andReturn().getResponse().getContentAsString();
        JsonNode list = objectMapper.readTree(search).path("data");
        assertThat(list.path("total").asLong()).isPositive();
        assertThat(list.path("items").get(0).has("lastSeenAt")).isTrue();

        Long mmsi = jdbcTemplate.queryForObject("""
                SELECT mmsi FROM ais_positions
                WHERE port_code = 'USLAX'
                  AND base_date_time >= '2024-07-01T00:00:00Z'
                  AND base_date_time < '2024-07-02T00:00:00Z'
                GROUP BY mmsi ORDER BY COUNT(*) DESC LIMIT 1
                """, Long.class);
        mockMvc.perform(get("/api/v1/vessels/{mmsi}", mmsi))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mmsi").value(mmsi))
                .andExpect(jsonPath("$.data.transceiver").exists());
        String track = mockMvc.perform(get("/api/v1/vessels/{mmsi}/track", mmsi)
                        .param("start", "2024-07-01T00:00:00Z")
                        .param("end", "2024-07-02T00:00:00Z")
                        .param("portCode", "USLAX").param("zoom", "11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.toleranceDegrees").value(0.001))
                .andExpect(jsonPath("$.data.trackGeoJson.geometry.type").value("LineString"))
                .andExpect(jsonPath("$.data.portCalls").isArray())
                .andReturn().getResponse().getContentAsString();
        JsonNode trackData = objectMapper.readTree(track).path("data");
        assertThat(trackData.path("rawPointCount").asLong()).isGreaterThan(240);
        assertThat(trackData.path("telemetry").size()).isBetween(1, 240);
        assertThat(trackData.path("simplifiedPointCount").asLong()).isPositive();
        mockMvc.perform(get("/api/v1/vessels/999999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void legacyEndpointsRemainAccessible() throws Exception {
        mockMvc.perform(get("/api/ais/snapshot")).andExpect(status().isOk());
        mockMvc.perform(get("/api/ais/manifest")).andExpect(status().isOk());
        mockMvc.perform(get("/api/download/progress")).andExpect(status().isOk());
    }
}
