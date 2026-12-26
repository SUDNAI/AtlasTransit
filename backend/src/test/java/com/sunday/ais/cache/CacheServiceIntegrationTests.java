package com.sunday.ais.cache;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class CacheServiceIntegrationTests {
    @Autowired private CacheService cache;
    @Autowired private StringRedisTemplate redis;
    private final String suffix = UUID.randomUUID().toString();

    @AfterEach
    void clean() {
        redis.delete(List.of(
                "atlastransit:cache:analytics:daily:USLAX:" + suffix,
                "atlastransit:cache:analytics:daily:USNYC:" + suffix,
                "atlastransit:cache:analytics:overview:" + suffix));
    }

    @Test
    void hitAvoidsReloadAndEvictionRemovesOnlyAffectedKeys() {
        String daily = "atlastransit:cache:analytics:daily:USLAX:" + suffix;
        String other = "atlastransit:cache:analytics:daily:USNYC:" + suffix;
        String overview = "atlastransit:cache:analytics:overview:" + suffix;
        AtomicInteger loads = new AtomicInteger();
        var loader = (java.util.function.Supplier<Map<String, Object>>) () -> {
            loads.incrementAndGet();
            return Map.of("series", List.of(Map.of("activeVessels", 3)));
        };
        assertThat(cache.getOrLoad(daily, 1800, 300, loader, value -> false, Map::of))
                .containsKey("series");
        cache.getOrLoad(daily, 1800, 300, loader, value -> false, Map::of);
        assertThat(loads.get()).isEqualTo(1);
        assertThat(redis.getExpire(daily)).isBetween(1799L, 2100L);
        redis.opsForValue().set(other, "{}", Duration.ofMinutes(10));
        redis.opsForValue().set(overview, "{}", Duration.ofMinutes(10));
        cache.evictAnalyticsForPort("USLAX");
        assertThat(redis.hasKey(daily)).isFalse();
        assertThat(redis.hasKey(overview)).isFalse();
        assertThat(redis.hasKey(other)).isTrue();
        cache.getOrLoad(daily, 1800, 300, loader, value -> false, Map::of);
        assertThat(loads.get()).isEqualTo(2);
    }

    @Test
    void emptyPlaceholderPreventsPenetration() {
        String key = "atlastransit:cache:analytics:daily:USLAX:" + suffix;
        AtomicInteger loads = new AtomicInteger();
        var loader = (java.util.function.Supplier<Map<String, Object>>) () -> {
            loads.incrementAndGet();
            return Map.of("portCode", "USLAX", "series", List.of());
        };
        var empty = (java.util.function.Supplier<Map<String, Object>>) () ->
                Map.of("portCode", "USLAX", "series", List.of());
        cache.getOrLoad(key, 1800, 300, loader,
                value -> ((List<?>) value.get("series")).isEmpty(), empty);
        assertThat(cache.getOrLoad(key, 1800, 300, loader,
                value -> ((List<?>) value.get("series")).isEmpty(), empty))
                .containsEntry("portCode", "USLAX");
        assertThat(loads.get()).isEqualTo(1);
        assertThat(redis.opsForValue().get(key)).isEqualTo(CacheService.EMPTY);
        assertThat(redis.getExpire(key)).isBetween(1L, 60L);
    }
}
