package com.sunday.ais.auth;

import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtTokenProvider tokens;
    private final StringRedisTemplate redis;
    private final AuthErrorWriter errors;

    public JwtAuthenticationFilter(JwtTokenProvider tokens, StringRedisTemplate redis,
                                   AuthErrorWriter errors) {
        this.tokens = tokens;
        this.redis = redis;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        String token = null;
        if (header != null) {
            if (!header.startsWith("Bearer ") || header.substring(7).isBlank()) {
                errors.write(response, ErrorCode.UNAUTHORIZED, "Invalid Authorization header");
                return;
            }
            token = header.substring(7).trim();
        } else if (request.getRequestURI().matches("/api/v1/jobs/[^/]+/events")) {
            token = request.getParameter("token");
        }
        if (token != null && !token.isBlank()) {
            try {
                JwtTokenProvider.Principal principal = tokens.parse(token);
                if (Boolean.TRUE.equals(redis.hasKey("atlastransit:auth:blacklist:" + principal.jti()))) {
                    throw new BusinessException(ErrorCode.UNAUTHORIZED, "Access token has been logged out");
                }
                var authentication = new UsernamePasswordAuthenticationToken(principal, null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + principal.role())));
                SecurityContextHolder.getContext().setAuthentication(authentication);
                request.setAttribute("authenticatedUserId", principal.userId());
            } catch (BusinessException ex) {
                SecurityContextHolder.clearContext();
                errors.write(response, ErrorCode.UNAUTHORIZED, ex.getMessage());
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
