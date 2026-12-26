package com.sunday.ais.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class Task06ApiIntegrationTests {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JwtTokenProvider tokens;

    @Test
    void publicRoutesWorkWhilePrivateRoutesRequireJson401() throws Exception {
        mvc.perform(get("/api/v1/ports")).andExpect(status().isOk());
        mvc.perform(get("/api/ais/manifest")).andExpect(status().isOk());
        mvc.perform(get("/api/download/progress")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/geofences"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/v1/bookmarks"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(options("/api/v1/geofences")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk());
    }

    @Test
    void registerConflictLoginMeAndLogoutBlacklist() throws Exception {
        String username = randomUser();
        String email = username + "@example.test";
        String token = register(username);
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody(username, email)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE username = ?",
                String.class, username);
        assertThat(hash).startsWith("$2").doesNotContain("Password123!");

        String login = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"account\":\"" + email + "\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(7200))
                .andReturn().getResponse().getContentAsString();
        String loginToken = json.readTree(login).path("data").path("accessToken").asText();
        assertThat(loginToken).isNotEqualTo(token);
        var meResponse = mvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + loginToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value(username))
                .andExpect(jsonPath("$.data.email").value(email))
                .andReturn();
        assertThat(meResponse.getRequest().getAttribute("authenticatedUserId"))
                .isEqualTo(tokens.parse(loginToken).userId());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"account\":\"" + username + "\",\"password\":\"wrongpass\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        String blacklistKey = "atlastransit:auth:blacklist:" + tokens.parse(loginToken).jti();
        try {
            mvc.perform(post("/api/v1/auth/logout").header("Authorization", "Bearer " + loginToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.message").value("logged out"));
            assertThat(redis.opsForValue().get(blacklistKey)).isEqualTo("1");
            assertThat(redis.getExpire(blacklistKey)).isPositive();
            mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + loginToken))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        } finally {
            redis.delete(blacklistKey);
        }
    }

    @Test
    void invalidPolygonAndCrossUserGeofenceDeletion() throws Exception {
        String owner = register(randomUser());
        String other = register(randomUser());
        String invalid = """
                {"portCode":"USLAX","name":"open","geometry":{"type":"Polygon",
                "coordinates":[[[-118.26,33.68],[-118.25,33.68],[-118.25,33.69],[-118.26,33.69]]]}}
                """;
        mvc.perform(post("/api/v1/geofences").header("Authorization", "Bearer " + owner)
                        .contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        String crossing = """
                {"portCode":"USLAX","name":"crossing","geometry":{"type":"Polygon",
                "coordinates":[[[-118.26,33.68],[-118.24,33.70],[-118.26,33.70],
                [-118.24,33.68],[-118.26,33.68]]]}}
                """;
        mvc.perform(post("/api/v1/geofences").header("Authorization", "Bearer " + owner)
                        .contentType(MediaType.APPLICATION_JSON).content(crossing))
                .andExpect(status().isBadRequest());
        String valid = """
                {"portCode":"USLAX","name":"test zone","description":"test",
                "geometry":{"type":"Polygon","coordinates":[[[-118.26,33.68],[-118.25,33.68],
                [-118.25,33.69],[-118.26,33.69],[-118.26,33.68]]]}}
                """;
        JsonNode created = json.readTree(mvc.perform(post("/api/v1/geofences")
                        .header("Authorization", "Bearer " + owner)
                        .contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.geometry.type").value("Polygon"))
                .andReturn().getResponse().getContentAsString());
        long id = created.path("data").path("id").asLong();
        assertThat(created.path("data").path("areaSqKm").asDouble()).isPositive();
        mvc.perform(get("/api/v1/geofences").header("Authorization", "Bearer " + other))
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/api/v1/geofences").header("Authorization", "Bearer " + owner)
                        .param("portCode", "USLAX"))
                .andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(delete("/api/v1/geofences/{id}", id)
                        .header("Authorization", "Bearer " + other))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(delete("/api/v1/geofences/{id}", id)
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/v1/geofences/{id}", id)
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isNotFound());
    }

    @Test
    void bookmarksArePrivateAndValidateType() throws Exception {
        String owner = register(randomUser());
        String other = register(randomUser());
        mvc.perform(post("/api/v1/bookmarks").header("Authorization", "Bearer " + owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookmarkType\":\"BAD\",\"portCode\":\"USLAX\",\"title\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        String body = """
                {"bookmarkType":"PLAYBACK_VIEW","portCode":"USLAX","mmsi":241326000,
                "title":"July replay","payload":{"start":"2024-07-01T12:00:00Z","zoom":12.2}}
                """;
        JsonNode created = json.readTree(mvc.perform(post("/api/v1/bookmarks")
                        .header("Authorization", "Bearer " + owner)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.payload.zoom").value(12.2))
                .andReturn().getResponse().getContentAsString());
        long id = created.path("data").path("id").asLong();
        mvc.perform(get("/api/v1/bookmarks").header("Authorization", "Bearer " + other))
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(delete("/api/v1/bookmarks/{id}", id)
                        .header("Authorization", "Bearer " + other))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/bookmarks/{id}", id)
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/v1/bookmarks/{id}", id)
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isNotFound());
    }

    @Test
    void jobEventsAcceptQueryTokenOnlyOnThatRoute() throws Exception {
        String token = register(randomUser());
        mvc.perform(get("/api/v1/jobs/demo/events"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/jobs/demo/events").param("token", token))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/bookmarks").param("token", token))
                .andExpect(status().isUnauthorized());
    }

    private String register(String username) throws Exception {
        String body = registerBody(username, username + "@example.test");
        String response = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value("registered"))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("data").path("accessToken").asText();
    }

    private String registerBody(String username, String email) {
        return "{\"username\":\"" + username + "\",\"email\":\"" + email
                + "\",\"password\":\"Password123!\"}";
    }

    private String randomUser() {
        return "u_" + UUID.randomUUID().toString().substring(0, 12).replace("-", "");
    }
}
