package com.sunday.ais.lock;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class DistributedLockServiceIntegrationTests {
    @Autowired private DistributedLockService locks;
    @Autowired private StringRedisTemplate redis;

    @Test
    void lockIsExclusiveAndWrongTokenCannotReleaseIt() {
        String key = "atlastransit:lock:recompute:TEST" + UUID.randomUUID().toString().replace("-", "");
        try {
            String token = locks.tryLock(key, Duration.ofSeconds(30));
            assertThat(token).isNotBlank();
            assertThat(redis.getExpire(key)).isBetween(1L, 30L);
            assertThat(locks.tryLock(key, Duration.ofSeconds(30))).isNull();
            assertThat(locks.renew(key, UUID.randomUUID().toString(), Duration.ofSeconds(60))).isFalse();
            assertThat(locks.renew(key, token, Duration.ofSeconds(60))).isTrue();
            assertThat(redis.getExpire(key)).isBetween(30L, 60L);
            assertThat(locks.release(key, UUID.randomUUID().toString())).isFalse();
            assertThat(redis.opsForValue().get(key)).isEqualTo(token);
            assertThat(locks.release(key, token)).isTrue();
            assertThat(locks.release(key, token)).isFalse();
            assertThat(locks.tryLock(key, Duration.ofSeconds(30))).isNotBlank();
        } finally {
            redis.delete(key);
        }
    }
}
