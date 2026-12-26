package com.sunday.ais.ratelimit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "atlastransit.ratelimit.visitor-limit=2")
@AutoConfigureMockMvc
class RateLimitIntegrationTests {
    @Autowired private MockMvc mvc;
    @Autowired private StringRedisTemplate redis;

    @Test
    void luaWindowReturns429AndRetryAfter() throws Exception {
        String ip = "198.51.100." + (10 + Math.abs(UUID.randomUUID().hashCode() % 200));
        String key = "atlastransit:ratelimit:visitor:" + ip;
        redis.delete(key);
        try {
            var request = get("/api/v1/analytics/overview")
                    .param("start", "2024-07-01").param("end", "2024-07-01")
                    .with(req -> { req.setRemoteAddr(ip); return req; });
            mvc.perform(request).andExpect(status().isOk())
                    .andExpect(header().string("X-RateLimit-Limit", "2"))
                    .andExpect(header().string("X-RateLimit-Remaining", "1"));
            mvc.perform(get("/api/v1/analytics/overview")
                            .param("start", "2024-07-01").param("end", "2024-07-01")
                            .with(req -> { req.setRemoteAddr(ip); return req; }))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-RateLimit-Remaining", "0"));
            var response = mvc.perform(get("/api/v1/analytics/overview")
                            .param("start", "2024-07-01").param("end", "2024-07-01")
                            .with(req -> { req.setRemoteAddr(ip); return req; }))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().string("X-RateLimit-Limit", "2"))
                    .andExpect(header().string("X-RateLimit-Remaining", "0"))
                    .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                    .andReturn().getResponse();
            assertThat(Integer.parseInt(response.getHeader("Retry-After"))).isPositive();
            assertThat(redis.opsForZSet().size(key)).isEqualTo(2L);
        } finally {
            redis.delete(key);
        }
    }
}
