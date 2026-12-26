package com.sunday.ais.land;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.auth.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class LandApiIntegrationTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtTokenProvider jwt;

    @Test
    void appliesLandMigrationsWithValidPostgisGeometries() {
        Integer tables = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = 'public' AND table_name IN (
                    'land_corridors', 'land_hubs', 'land_corridor_metrics',
                    'land_hub_metrics', 'land_daily_metrics')
                """, Integer.class);
        assertThat(tables).isEqualTo(5);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success AND version IN ('4', '5', '6')",
                Integer.class)).isEqualTo(3);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM land_corridors", Integer.class))
                .isEqualTo(18);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM land_hubs", Integer.class))
                .isEqualTo(12);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM land_corridors
                WHERE ST_IsValid(geom) AND ST_SRID(geom) = 4326
                  AND ST_GeometryType(geom) = 'ST_MultiLineString'
                """, Integer.class)).isEqualTo(18);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM land_hubs
                WHERE ST_IsValid(geom) AND ST_SRID(geom) = 4326
                  AND ST_GeometryType(geom) = 'ST_Point'
                """, Integer.class)).isEqualTo(12);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM pg_inherits WHERE inhparent = 'land_corridor_metrics'::regclass
                """, Integer.class)).isEqualTo(4);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM pg_inherits WHERE inhparent = 'land_hub_metrics'::regclass
                """, Integer.class)).isEqualTo(4);
    }

    @Test
    void servesLandNetworkPlaybackProfilesAndSeaLandAnalytics() throws Exception {
        mockMvc.perform(get("/api/v1/ports/USLAX/land/network"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.corridors.features.length()").value(6))
                .andExpect(jsonPath("$.data.hubs.features.length()").value(4));

        mockMvc.perform(get("/api/v1/ports/UNKNOWN/land/network"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(get("/api/v1/ports/USLAX/land/playback")
                        .param("start", "2024-07-01T12:00:00Z")
                        .param("end", "2024-07-01T15:00:00Z")
                        .param("bucketSeconds", "300"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.corridorSchema.length()").value(5))
                .andExpect(jsonPath("$.data.hubSchema.length()").value(6))
                .andExpect(jsonPath("$.data.frames.length()").value(36));

        mockMvc.perform(get("/api/v1/ports/USLAX/land/playback")
                        .param("start", "2024-07-01T12:00:00Z")
                        .param("end", "2024-07-01T15:00:00Z")
                        .param("bucketSeconds", "123"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/land/corridors/USLAX_HWY_I710/profile")
                        .param("start", "2024-07-01T00:00:00Z")
                        .param("end", "2024-07-02T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.corridor.corridorCode").value("USLAX_HWY_I710"))
                .andExpect(jsonPath("$.data.series").isArray());

        mockMvc.perform(get("/api/v1/land/hubs/USLAX_GATE_PIER400/profile")
                        .param("start", "2024-07-01T00:00:00Z")
                        .param("end", "2024-07-02T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hub.hubCode").value("USLAX_GATE_PIER400"))
                .andExpect(jsonPath("$.data.linkedMaritime.linkedZoneCode").value("USLAX_BERTH"));

        mockMvc.perform(get("/api/v1/analytics/sea-land/overview")
                        .param("start", "2024-07-01")
                        .param("end", "2024-07-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ports.length()").value(3));

        mockMvc.perform(get("/api/v1/analytics/ports/USLAX/sea-land")
                        .param("start", "2024-07-01")
                        .param("end", "2024-07-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.portCode").value("USLAX"))
                .andExpect(jsonPath("$.data.topCorridors.length()").value(6))
                .andExpect(jsonPath("$.data.topHubs.length()").value(4))
                .andExpect(jsonPath("$.data.lagCorrelation.lags.length()").value(3));
    }

    @Test
    void geofenceScanIncludesLandImpactAndSupportsLandExportAndRecompute() throws Exception {
        String username = "land_it_" + UUID.randomUUID().toString().substring(0, 8);
        jdbcTemplate.update(
                "INSERT INTO users(username, email, password_hash, role) VALUES (?, ?, 'hash', 'ANALYST')",
                username, username + "@example.com");
        Long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?", Long.class, username);
        String token = jwt.issue(userId, username, "ANALYST");

        try {
            String scanBody = """
                    {
                      "portCode": "USLAX",
                      "geometry": {
                        "type": "Polygon",
                        "coordinates": [[
                          [-118.29, 33.72], [-118.18, 33.72],
                          [-118.18, 33.83], [-118.29, 33.83],
                          [-118.29, 33.72]
                        ]]
                      },
                      "start": "2024-07-01T12:00:00Z",
                      "end": "2024-07-01T14:00:00Z"
                    }
                    """;
            String scanRes = mockMvc.perform(post("/api/v1/jobs/geofence-scan")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", "land-scan-" + username)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(scanBody))
                    .andExpect(status().isAccepted())
                    .andReturn().getResponse().getContentAsString();
            String scanJobId = objectMapper.readTree(scanRes).path("data").path("jobId").asText();
            JsonNode completedScan = waitForJob(token, scanJobId);
            assertThat(completedScan.path("status").asText()).isEqualTo("COMPLETED");
            assertThat(completedScan.path("resultSummary").path("landImpact").path("matchedCorridorCount").asInt())
                    .isGreaterThan(0);
            assertThat(completedScan.path("resultSummary").path("landImpact").path("matchedHubCount").asInt())
                    .isGreaterThan(0);
            deleteArtifact(scanJobId);

            String exportBody = """
                    {
                      "portCode": "USLAX",
                      "dataset": "LAND_CORRIDOR_METRICS",
                      "format": "CSV",
                      "start": "2024-07-01T12:00:00Z",
                      "end": "2024-07-01T13:00:00Z"
                    }
                    """;
            String exportRes = mockMvc.perform(post("/api/v1/jobs/export")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", "land-exp-" + username)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(exportBody))
                    .andExpect(status().isAccepted())
                    .andReturn().getResponse().getContentAsString();
            String exportJobId = objectMapper.readTree(exportRes).path("data").path("jobId").asText();
            JsonNode completedExport = waitForJob(token, exportJobId);
            assertThat(completedExport.path("status").asText()).isEqualTo("COMPLETED");
            assertThat(completedExport.path("resultSummary").path("exportedRowCount").asLong()).isGreaterThan(0);
            deleteArtifact(exportJobId);

            String recomputeBody = """
                    {
                      "portCode": "USLAX",
                      "startDate": "2024-07-01",
                      "endDate": "2024-07-02"
                    }
                    """;
            String recRes = mockMvc.perform(post("/api/v1/jobs/land-recompute")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", "land-rec-" + username)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(recomputeBody))
                    .andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.data.jobType").value("LAND_RECOMPUTE"))
                    .andReturn().getResponse().getContentAsString();
            String recJobId = objectMapper.readTree(recRes).path("data").path("jobId").asText();
            JsonNode completedRec = waitForJob(token, recJobId);
            assertThat(completedRec.path("status").asText()).isEqualTo("COMPLETED");
            assertThat(completedRec.path("resultSummary").path("recomputedDays").asInt()).isEqualTo(2);
        } finally {
            jdbcTemplate.update("DELETE FROM async_jobs WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
        }
    }

    private JsonNode waitForJob(String token, String jobId) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            String body = mockMvc.perform(get("/api/v1/jobs/" + jobId)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            JsonNode data = objectMapper.readTree(body).path("data");
            String status = data.path("status").asText();
            if ("COMPLETED".equals(status) || "FAILED".equals(status)) {
                return data;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Timed out waiting for job " + jobId);
    }

    private void deleteArtifact(String jobId) {
        String path = jdbcTemplate.queryForObject(
                "SELECT artifact_path FROM async_jobs WHERE job_id = ?::uuid", String.class, jobId);
        if (path != null) {
            try { Files.deleteIfExists(Path.of(path)); } catch (Exception ignored) {}
        }
    }
}
