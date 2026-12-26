package com.sunday.ais.auth;

import com.sunday.ais.common.BusinessException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenProviderTests {
    private static final String SECRET = "A-long-local-test-secret-with-at-least-thirty-two-bytes";

    @Test
    void issuesHs256TokenWithRequiredClaims() {
        JwtTokenProvider provider = new JwtTokenProvider(SECRET, 7200);
        String token = provider.issue(42, "analyst", "ANALYST");
        var claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .build().parseSignedClaims(token).getPayload();
        assertThat(claims.get("userId", Number.class).longValue()).isEqualTo(42);
        assertThat(claims.get("username", String.class)).isEqualTo("analyst");
        assertThat(claims.get("role", String.class)).isEqualTo("ANALYST");
        assertThat(claims.getId()).isNotBlank();
        assertThat(claims.getExpiration().toInstant()).isAfter(Instant.now().plusSeconds(7100));
        assertThat(provider.parse(token).userId()).isEqualTo(42);
    }

    @Test
    void rejectsTamperingAndShortSecret() {
        JwtTokenProvider provider = new JwtTokenProvider(SECRET, 7200);
        String token = provider.issue(1, "a", "ANALYST");
        String tampered = token.substring(0, token.length() - 3) + "abc";
        assertThatThrownBy(() -> provider.parse(tampered))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> new JwtTokenProvider("short", 7200))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
