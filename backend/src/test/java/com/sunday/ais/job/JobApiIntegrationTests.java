package com.sunday.ais.job;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.analytics.AnalyticsRecomputeService;
import com.sunday.ais.auth.JwtTokenProvider;
import com.sunday.ais.lock.DistributedLockService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "atlastransit.ratelimit.user-limit=2")
@AutoConfigureMockMvc
class JobApiIntegrationTests {
    private static final String WINDOW_START = "2024-07-01T00:00:00Z";
    private static final String WINDOW_END = "2024-07-01T00:05:00Z";
    private static final String EXPORT = "{\"portCode\":\"USLAX\",\"dataset\":\"POSITIONS\"," +
            "\"format\":\"CSV\",\"start\":\"" + WINDOW_START + "\",\"end\":\"" + WINDOW_END + "\"}";
    private static final String POLYGON = "{\"type\":\"Polygon\",\"coordinates\":[[[" +
            "-118.30,33.70],[-118.25,33.70],[-118.25,33.75],[-118.30,33.75],[-118.30,33.70]]]}";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JwtTokenProvider tokens;
    @Autowired private AsyncJobMapper jobs;
    @Autowired private JobProgressService progress;
    @Autowired private DistributedLockService locks;
    @Autowired private JobService jobService;
    @MockitoBean private AnalyticsRecomputeService analytics;
    private final List<Long> users = new ArrayList<>();

    @AfterEach
    void clean() throws Exception {
        for (long userId : users) {
            List<UUID> jobIds = jdbc.queryForList(
                    "SELECT job_id FROM async_jobs WHERE user_id = ?", UUID.class, userId);
            List<String> paths = jdbc.queryForList(
                    "SELECT artifact_path FROM async_jobs WHERE user_id = ? AND artifact_path IS NOT NULL",
                    String.class, userId);
            jdbc.update("DELETE FROM async_jobs WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM users WHERE id = ?", userId);
            for (String path : paths) Files.deleteIfExists(Path.of(path));
            for (UUID id : jobIds) redis.delete("atlastransit:job:progress:" + id);
            redis.delete("atlastransit:ratelimit:user:" + userId);
        }
    }

    @Test
    void idempotencyAndUserRateLimit() throws Exception {
        String token = register();
        JsonNode first = submit("/export", EXPORT, token, "same-key", 202);
        JsonNode again = submit("/export", EXPORT, token, "same-key", 200);
        assertThat(again.path("data").path("jobId").asText())
                .isEqualTo(first.path("data").path("jobId").asText());
        mvc.perform(post("/api/v1/jobs/export").header("Authorization", bearer(token))
                        .header("Idempotency-Key", "third-key")
                        .contentType(MediaType.APPLICATION_JSON).content(EXPORT))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After")).isNotBlank());
        awaitTerminal(first.path("data").path("jobId").asText(), token);
    }

    @Test
    void missingIdempotencyHeaderUsesCanonicalParameters() throws Exception {
        String token = register();
        JsonNode first = submit("/export", EXPORT, token, null, 202);
        String reordered = "{\"end\":\"" + WINDOW_END + "\",\"format\":\"CSV\"," +
                "\"dataset\":\"POSITIONS\",\"start\":\"" + WINDOW_START +
                "\",\"portCode\":\"USLAX\"}";
        JsonNode again = submit("/export", reordered, token, null, 200);
        assertThat(again.path("data").path("jobId").asText())
                .isEqualTo(first.path("data").path("jobId").asText());
        awaitTerminal(first.path("data").path("jobId").asText(), token);
    }

    @Test
    void scanCompletesAndSsePublishesTerminalEvent() throws Exception {
        String token = register();
        String scan = "{\"portCode\":\"USLAX\",\"geometry\":" + POLYGON +
                ",\"start\":\"" + WINDOW_START + "\",\"end\":\"" + WINDOW_END + "\"}";
        String id = submit("/geofence-scan", scan, token, null, 202)
                .path("data").path("jobId").asText();
        JsonNode finished = awaitTerminal(id, token);
        assertThat(finished.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(finished.path("resultSummary").path("matchedPointCount").asLong()).isPositive();
        assertThat(finished.path("resultSummary").path("uniqueVesselCount").asLong()).isPositive();
        assertThat(finished.path("resultSummary").path("topVessels").size()).isBetween(1, 20);
        assertThat(finished.path("resultSummary").path("downloadReady").asBoolean()).isTrue();
        MvcResult stream = mvc.perform(get("/api/v1/jobs/{id}/events", id).param("token", token))
                .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(stream)).andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("event:completed", "\"jobId\":\"" + id + "\""));
    }

    @Test
    void runningSseStreamsProgressThenCompletion() throws Exception {
        String token = register();
        long userId = tokens.parse(token).userId();
        UUID id = UUID.randomUUID();
        jobs.insert(id, userId, "GEOFENCE_SCAN", "sse-" + id, "{}");
        MvcResult stream = mvc.perform(get("/api/v1/jobs/{id}/events", id)
                        .header("Authorization", bearer(token)))
                .andExpect(request().asyncStarted()).andReturn();
        progress.update(id, "RUNNING", 40, "Spatial filter completed", null, null, null);
        progress.update(id, "COMPLETED", 100, "Scan completed", java.util.Map.of("downloadReady", true), null, null);
        mvc.perform(asyncDispatch(stream)).andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("event:progress", "\"progressPct\":40", "event:completed"));
    }

    @Test
    void savedGeofenceRequiresOwnerOnScan() throws Exception {
        String owner = register();
        String other = register();
        String create = "{\"portCode\":\"USLAX\",\"name\":\"Job test\",\"geometry\":" + POLYGON + "}";
        String created = mvc.perform(post("/api/v1/geofences").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(create))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long fenceId = json.readTree(created).path("data").path("id").asLong();
        try {
            String scan = "{\"portCode\":\"USLAX\",\"geofenceId\":" + fenceId +
                    ",\"start\":\"" + WINDOW_START + "\",\"end\":\"" + WINDOW_END + "\"}";
            mvc.perform(post("/api/v1/jobs/geofence-scan").header("Authorization", bearer(other))
                            .contentType(MediaType.APPLICATION_JSON).content(scan))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
            mvc.perform(post("/api/v1/jobs/geofence-scan").header("Authorization", bearer(owner))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(scan.replace("USLAX", "USNYC")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
            String id = submit("/geofence-scan", scan, owner, null, 202)
                    .path("data").path("jobId").asText();
            assertThat(awaitTerminal(id, owner).path("status").asText()).isEqualTo("COMPLETED");
        } finally {
            jdbc.update("DELETE FROM user_geofences WHERE id = ?", fenceId);
        }
    }

    @Test
    void exportDownloadsAndOtherUserCannotAccess() throws Exception {
        String owner = register();
        String other = register();
        String id = submit("/export", EXPORT, owner, null, 202).path("data").path("jobId").asText();
        JsonNode finished = awaitTerminal(id, owner);
        assertThat(finished.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(finished.path("resultSummary").path("exportedRowCount").asLong()).isPositive();
        mvc.perform(get("/api/v1/jobs/{id}/download", id).header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Content-Disposition"))
                        .contains("atlastransit-" + id + ".csv"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).contains("port_code,mmsi"));
        mvc.perform(get("/api/v1/jobs/{id}", id).header("Authorization", bearer(other)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/jobs/{id}/download", id).header("Authorization", bearer(other)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/jobs/{id}/events", id).header("Authorization", bearer(other)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/jobs").header("Authorization", bearer(owner)))
                .andExpect(jsonPath("$.data.total").value(1));
        String geoBody = EXPORT.replace("POSITIONS", "PORT_CALLS").replace("CSV", "GEOJSON");
        String geoId = submit("/export", geoBody, owner, null, 202).path("data").path("jobId").asText();
        JsonNode geoFinished = awaitTerminal(geoId, owner);
        assertThat(geoFinished.path("status").asText()).isEqualTo("COMPLETED");
        mvc.perform(get("/api/v1/jobs/{id}/download", geoId).header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentType()).startsWith("application/geo+json"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("\"type\":\"FeatureCollection\"", "\"features\":"));
    }

    @Test
    void recomputeAndValidationAndCorsHeaders() throws Exception {
        String token = register();
        String invalid = "{\"portCode\":\"USLAX\",\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[]}," +
                "\"start\":\"" + WINDOW_START + "\",\"end\":\"" + WINDOW_END + "\"}";
        mvc.perform(post("/api/v1/jobs/geofence-scan").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        String overviewKey = "atlastransit:cache:analytics:overview:2024-07-01:2024-07-01";
        String dailyKey = "atlastransit:cache:analytics:daily:USLAX:2024-07-01:2024-07-01";
        redis.opsForValue().set(overviewKey, "cached");
        redis.opsForValue().set(dailyKey, "cached");
        String body = "{\"portCode\":\"USLAX\",\"startDate\":\"2024-07-01\",\"endDate\":\"2024-07-01\"}";
        when(analytics.recompute(eq("USLAX"), eq(java.time.LocalDate.parse("2024-07-01")),
                eq(java.time.LocalDate.parse("2024-07-01")), any()))
                .thenReturn(new AnalyticsRecomputeService.Result(0, 1, 0));
        String id = submit("/port-call-recompute", body, token, null, 202)
                .path("data").path("jobId").asText();
        JsonNode finished = awaitTerminal(id, token);
        assertThat(finished.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(finished.path("resultSummary").path("recomputedDays").asInt()).isEqualTo(1);
        assertThat(redis.hasKey(overviewKey)).isFalse();
        assertThat(redis.hasKey(dailyKey)).isFalse();
        mvc.perform(options("/api/v1/jobs/export")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Access-Control-Expose-Headers"))
                        .contains("Retry-After", "Content-Disposition"));
    }

    @Test
    void invalidExportAndRecomputeLockConflict() throws Exception {
        String token = register();
        mvc.perform(post("/api/v1/jobs/export").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"portCode\":\"USLAX\",\"start\":\"" + WINDOW_START +
                                "\",\"end\":\"" + WINDOW_END + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        String key = DistributedLockService.recomputeKey("USLAX");
        String lockToken = locks.tryLock(key, Duration.ofSeconds(30));
        assertThat(lockToken).isNotNull();
        try {
            mvc.perform(post("/api/v1/jobs/port-call-recompute")
                            .header("Authorization", bearer(token))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"portCode\":\"USLAX\",\"startDate\":\"2024-07-01\",\"endDate\":\"2024-07-01\"}"))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFLICT"));
        } finally { locks.release(key, lockToken); }
    }

    @Test
    void loginMatchesEmailWithoutCaseSensitivity() throws Exception {
        String token = register();
        String username = tokens.parse(token).username();
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"account\":\"" + username.toUpperCase() + "@EXAMPLE.TEST\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.accessToken").isNotEmpty());
    }

    @Test
    void recoversPendingExportUsingTheSameJobId() throws Exception {
        String token = register();
        long userId = tokens.parse(token).userId();
        UUID id = UUID.randomUUID();
        jobs.insert(id, userId, "DATA_EXPORT", "recover-" + id, EXPORT);
        jobService.recoverUnfinished();
        JsonNode finished = awaitTerminal(id.toString(), token);
        assertThat(finished.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(finished.path("jobId").asText()).isEqualTo(id.toString());
        assertThat(finished.path("resultSummary").path("downloadReady").asBoolean()).isTrue();
    }

    @Test
    void recoveredRecomputeWaitsForOrphanedPortLease() throws Exception {
        String token = register();
        long userId = tokens.parse(token).userId();
        UUID id = UUID.randomUUID();
        String params = "{\"portCode\":\"USLAX\",\"startDate\":\"2024-07-01\"," +
                "\"endDate\":\"2024-07-01\"}";
        jobs.insert(id, userId, "PORT_CALL_RECOMPUTE", "recover-" + id, params);
        jobs.update(id, "RUNNING", 40, null, null, null, false);
        String lockKey = DistributedLockService.recomputeKey("USLAX");
        String orphanToken = locks.tryLock(lockKey, Duration.ofSeconds(30));
        assertThat(orphanToken).isNotNull();
        try {
            jobService.recoverUnfinished();
            assertThat(jobs.find(id).get("status")).isEqualTo("RUNNING");
        } finally {
            locks.release(lockKey, orphanToken);
        }
        when(analytics.recompute(eq("USLAX"), eq(java.time.LocalDate.parse("2024-07-01")),
                eq(java.time.LocalDate.parse("2024-07-01")), any()))
                .thenReturn(new AnalyticsRecomputeService.Result(1, 1, 10));
        jobService.recoverUnfinished();
        JsonNode finished = awaitTerminal(id.toString(), token);
        assertThat(finished.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(finished.path("resultSummary").path("recomputedDays").asInt()).isEqualTo(1);
    }

    private String register() throws Exception {
        String username = "job" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        String text = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"email\":\"" + username +
                                "@example.test\",\"password\":\"Password123!\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String token = json.readTree(text).path("data").path("accessToken").asText();
        users.add(tokens.parse(token).userId());
        return token;
    }

    private JsonNode submit(String path, String body, String token, String key, int expected) throws Exception {
        var request = post("/api/v1/jobs" + path).header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) request.header("Idempotency-Key", key);
        return json.readTree(mvc.perform(request).andExpect(status().is(expected))
                .andReturn().getResponse().getContentAsString());
    }

    private JsonNode awaitTerminal(String id, String token) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(25));
        JsonNode last = null;
        while (Instant.now().isBefore(deadline)) {
            last = json.readTree(mvc.perform(get("/api/v1/jobs/{id}", id)
                            .header("Authorization", bearer(token)))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data");
            if ("COMPLETED".equals(last.path("status").asText()) || "FAILED".equals(last.path("status").asText()))
                return last;
            Thread.sleep(50);
        }
        throw new AssertionError("Job did not finish: " + last);
    }

    private static String bearer(String token) { return "Bearer " + token; }
}
