package com.sunday.ais.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import java.util.function.Supplier;

@Service
public class CacheService {
    public static final String EMPTY = "__EMPTY__";
    private static final Logger log = LoggerFactory.getLogger(CacheService.class);
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public CacheService(StringRedisTemplate redis, ObjectMapper objectMapper) {
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> getOrLoad(String key, int baseSeconds, int jitterSeconds,
                                         Supplier<Map<String, Object>> loader,
                                         Predicate<Map<String, Object>> isEmpty,
                                         Supplier<Map<String, Object>> emptyValue) {
        requireCacheKey(key);
        try {
            String cached = redis.opsForValue().get(key);
            if (EMPTY.equals(cached)) return emptyValue.get();
            if (cached != null) {
                try {
                    return objectMapper.readValue(cached, new TypeReference<>() {});
                } catch (JsonProcessingException ex) {
                    log.warn("Invalid cache JSON for {}; querying DB", key, ex);
                }
            }
        } catch (DataAccessException ex) {
            log.warn("Redis cache read failed for {}; querying DB", key, ex);
        }

        Map<String, Object> value = loader.get();
        try {
            if (isEmpty.test(value)) {
                redis.opsForValue().set(key, EMPTY, Duration.ofSeconds(60));
            } else {
                int jitter = ThreadLocalRandom.current().nextInt(jitterSeconds + 1);
                redis.opsForValue().set(key, objectMapper.writeValueAsString(value),
                        Duration.ofSeconds(baseSeconds + jitter));
            }
        } catch (DataAccessException | JsonProcessingException ex) {
            log.warn("Redis cache write failed for {}; returning DB result", key, ex);
        }
        return value;
    }

    public void evictAnalyticsForPort(String portCode) {
        if (portCode == null || !portCode.matches("[A-Z0-9]+")) {
            throw new IllegalArgumentException("Invalid port code");
        }
        try {
            Set<String> keys = new HashSet<>();
            scanInto("atlastransit:cache:analytics:overview:*", keys);
            scanInto("atlastransit:cache:analytics:daily:" + portCode + ":*", keys);
            scanInto("atlastransit:cache:analytics:sea-land:overview:*", keys);
            scanInto("atlastransit:cache:analytics:sea-land:port:" + portCode + ":*", keys);
            if (!keys.isEmpty()) redis.delete(keys);
        } catch (DataAccessException ex) {
            log.warn("Redis analytics cache eviction failed for {}", portCode, ex);
        }
    }

    public void evictLandForPort(String portCode) {
        if (portCode == null || !portCode.matches("[A-Z0-9]+")) {
            throw new IllegalArgumentException("Invalid port code");
        }
        try {
            Set<String> keys = new HashSet<>();
            keys.add("atlastransit:cache:land:network:" + portCode);
            scanInto("atlastransit:cache:land:playback:" + portCode + ":*", keys);
            scanInto("atlastransit:cache:land:corridor:*", keys);
            scanInto("atlastransit:cache:land:hub:*", keys);
            if (!keys.isEmpty()) redis.delete(keys);
        } catch (DataAccessException ex) {
            log.warn("Redis land cache eviction failed for {}", portCode, ex);
        }
        evictAnalyticsForPort(portCode);
    }

    private void scanInto(String pattern, Set<String> keys) {
        try (Cursor<String> cursor = redis.scan(ScanOptions.scanOptions().match(pattern).count(500).build())) {
            cursor.forEachRemaining(keys::add);
        }
    }

    private static void requireCacheKey(String key) {
        if (key == null || !key.startsWith("atlastransit:cache:")) {
            throw new IllegalArgumentException("Cache key must use atlastransit:cache: prefix");
        }
    }
}
