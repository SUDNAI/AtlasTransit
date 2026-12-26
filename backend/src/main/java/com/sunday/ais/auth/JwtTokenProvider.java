package com.sunday.ais.auth;

import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Component
public class JwtTokenProvider {
    private final SecretKey key;
    private final long ttlSeconds;

    public JwtTokenProvider(@Value("${atlastransit.jwt.secret}") String secret,
                            @Value("${atlastransit.jwt.ttl-seconds:7200}") long ttlSeconds) {
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32 || ttlSeconds < 1) {
            throw new IllegalArgumentException("JWT secret must have at least 32 bytes and TTL must be positive");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.ttlSeconds = ttlSeconds;
    }

    public String issue(long userId, String username, String role) {
        Instant now = Instant.now();
        return Jwts.builder().subject(username).claim("userId", userId)
                .claim("username", username).claim("role", role)
                .id(UUID.randomUUID().toString()).issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttlSeconds)))
                .signWith(key, Jwts.SIG.HS256).compact();
    }

    public Principal parse(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).build()
                    .parseSignedClaims(token).getPayload();
            Number id = claims.get("userId", Number.class);
            String username = claims.get("username", String.class);
            String role = claims.get("role", String.class);
            if (id == null || id.longValue() < 1 || username == null || role == null
                    || claims.getId() == null || claims.getExpiration() == null) {
                throw new IllegalArgumentException("Missing JWT claim");
            }
            return new Principal(id.longValue(), username, role, claims.getId(),
                    claims.getExpiration().toInstant());
        } catch (JwtException | IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Invalid or expired access token");
        }
    }

    public long ttlSeconds() { return ttlSeconds; }

    public record Principal(long userId, String username, String role, String jti, Instant expiresAt) {}
}
