package com.sunday.ais.lock;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class DistributedLockService {
    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> releaseScript;
    private final DefaultRedisScript<Long> renewScript;

    public DistributedLockService(StringRedisTemplate redis,
                                  @Qualifier("releaseLockScript") DefaultRedisScript<Long> releaseScript,
                                  @Qualifier("renewLockScript") DefaultRedisScript<Long> renewScript) {
        this.redis = redis;
        this.releaseScript = releaseScript;
        this.renewScript = renewScript;
    }

    public String tryLock(String key, Duration ttl) {
        requireLockKey(key);
        if (ttl == null || ttl.getSeconds() < 1) {
            throw new IllegalArgumentException("Lock TTL must be at least one second");
        }
        String token = UUID.randomUUID().toString();
        Boolean acquired = redis.opsForValue().setIfAbsent(key, token, ttl.getSeconds(), TimeUnit.SECONDS);
        return Boolean.TRUE.equals(acquired) ? token : null;
    }

    public boolean release(String key, String token) {
        requireLockKey(key);
        if (token == null || token.isBlank()) throw new IllegalArgumentException("Lock token is required");
        Long released = redis.execute(releaseScript, List.of(key), token);
        return Long.valueOf(1).equals(released);
    }

    public boolean renew(String key, String token, Duration ttl) {
        requireLockKey(key);
        if (token == null || token.isBlank() || ttl == null || ttl.getSeconds() < 1)
            throw new IllegalArgumentException("Valid token and TTL are required");
        Long renewed = redis.execute(renewScript, List.of(key), token, Long.toString(ttl.getSeconds()));
        return Long.valueOf(1).equals(renewed);
    }

    public static String recomputeKey(String portCode) {
        if (portCode == null || !portCode.matches("[A-Z0-9]+"))
            throw new IllegalArgumentException("Invalid port code");
        return "atlastransit:lock:recompute:" + portCode;
    }

    public static String landRecomputeKey(String portCode) {
        if (portCode == null || !portCode.matches("[A-Z0-9]+"))
            throw new IllegalArgumentException("Invalid port code");
        return "atlastransit:lock:land-recompute:" + portCode;
    }

    public static String jobKey(long userId, String idempotencyKey) {
        if (userId < 1 || idempotencyKey == null || idempotencyKey.isBlank())
            throw new IllegalArgumentException("Invalid job lock identity");
        return "atlastransit:lock:job:" + userId + ":" + idempotencyKey;
    }

    private static void requireLockKey(String key) {
        if (key == null || !key.startsWith("atlastransit:lock:"))
            throw new IllegalArgumentException("Lock key must use atlastransit:lock: prefix");
    }
}
