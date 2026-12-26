package com.sunday.ais.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CacheServiceFallbackTests {
    @Test
    void redisOutageFallsBackToLoader() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("offline"));
        CacheService cache = new CacheService(redis, new ObjectMapper());
        AtomicInteger loads = new AtomicInteger();

        Map<String, Object> result = cache.getOrLoad("atlastransit:cache:analytics:overview:test",
                1800, 300, () -> {
                    loads.incrementAndGet();
                    return Map.of("ports", 3);
                }, value -> false, Map::of);

        assertThat(result).containsEntry("ports", 3);
        assertThat(loads.get()).isEqualTo(1);
    }
}
