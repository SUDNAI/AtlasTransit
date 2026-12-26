package com.sunday.ais.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class RateLimitService {
    private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);
    private final StringRedisTemplate redis;
    private final DefaultRedisScript<List> script;
    private final int visitorLimit;
    private final int userLimit;
    private final long windowMillis;

    public RateLimitService(StringRedisTemplate redis,
                            @Qualifier("slidingWindowScript") DefaultRedisScript<List> script,
                            @Value("${atlastransit.ratelimit.visitor-limit:60}") int visitorLimit,
                            @Value("${atlastransit.ratelimit.user-limit:10}") int userLimit,
                            @Value("${atlastransit.ratelimit.window-ms:60000}") long windowMillis) {
        if (visitorLimit < 1 || userLimit < 1 || windowMillis < 1) {
            throw new IllegalArgumentException("Rate limits and window must be positive");
        }
        this.redis = redis;
        this.script = script;
        this.visitorLimit = visitorLimit;
        this.userLimit = userLimit;
        this.windowMillis = windowMillis;
    }

    public record Decision(boolean allowed, int limit, long remaining, long retryAfterSeconds) {}

    public Decision check(String scope, String identity) {
        if (!("visitor".equals(scope) || "user".equals(scope))
                || identity == null || identity.isBlank()) {
            throw new IllegalArgumentException("Invalid rate limit scope or identity");
        }
        int limit = "user".equals(scope) ? userLimit : visitorLimit;
        String key = "atlastransit:ratelimit:" + scope + ":" + identity;
        try {
            List<?> result = redis.execute(script, List.of(key),
                    Long.toString(windowMillis), Integer.toString(limit), UUID.randomUUID().toString());
            if (result == null || result.size() != 3) {
                throw new IllegalStateException("Invalid Redis rate limit result");
            }
            return new Decision(((Number) result.get(0)).longValue() == 1,
                    limit, ((Number) result.get(1)).longValue(),
                    ((Number) result.get(2)).longValue());
        } catch (DataAccessException ex) {
            log.warn("Redis rate limiter failed for {}; allowing read-only request", key, ex);
            return new Decision(true, limit, limit, 0);
        }
    }
}
