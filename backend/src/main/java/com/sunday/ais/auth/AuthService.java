package com.sunday.ais.auth;

import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AuthService {
    private final UserMapper users;
    private final PasswordEncoder passwords;
    private final JwtTokenProvider tokens;
    private final StringRedisTemplate redis;

    public AuthService(UserMapper users, PasswordEncoder passwords,
                       JwtTokenProvider tokens, StringRedisTemplate redis) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        this.redis = redis;
    }

    @Transactional
    public Map<String, Object> register(String username, String email, String password) {
        email = email.trim().toLowerCase(java.util.Locale.ROOT);
        if (users.existsUsernameOrEmail(username, email)) {
            throw new BusinessException(ErrorCode.CONFLICT, "Username or email already registered");
        }
        long id;
        try {
            id = users.insertUser(username, email, passwords.encode(password));
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "Username or email already registered");
        }
        return tokenResponse(users.findById(id));
    }

    public Map<String, Object> login(String account, String password) {
        Map<String, Object> row = users.findByAccount(account);
        if (row == null || !passwords.matches(password, (String) row.get("password_hash"))) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Invalid account or password");
        }
        return tokenResponse(row);
    }

    public Map<String, Object> me(long userId) {
        Map<String, Object> row = users.findById(userId);
        if (row == null) throw new BusinessException(ErrorCode.UNAUTHORIZED, "User no longer exists");
        return publicUser(row);
    }

    public void logout(JwtTokenProvider.Principal principal) {
        long remainingMillis = Duration.between(Instant.now(), principal.expiresAt()).toMillis();
        if (remainingMillis > 0) {
            long seconds = Math.max(1, (remainingMillis + 999) / 1000);
            redis.opsForValue().set("atlastransit:auth:blacklist:" + principal.jti(),
                    "1", Duration.ofSeconds(seconds));
        }
    }

    private Map<String, Object> tokenResponse(Map<String, Object> row) {
        long id = ((Number) row.get("id")).longValue();
        String username = (String) row.get("username");
        String role = (String) row.get("role");
        return Map.of("accessToken", tokens.issue(id, username, role),
                "tokenType", "Bearer", "expiresInSeconds", tokens.ttlSeconds(),
                "user", publicUser(row));
    }

    private Map<String, Object> publicUser(Map<String, Object> row) {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("id", row.get("id"));
        user.put("username", row.get("username"));
        user.put("email", row.get("email"));
        user.put("role", row.get("role"));
        return user;
    }
}
