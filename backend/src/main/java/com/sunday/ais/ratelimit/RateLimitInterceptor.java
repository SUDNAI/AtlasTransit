package com.sunday.ais.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class RateLimitInterceptor implements HandlerInterceptor {
    private final RateLimitService service;

    public RateLimitInterceptor(RateLimitService service) {
        this.service = service;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                             Object handler) {
        if (!(handler instanceof HandlerMethod method)) return true;
        RateLimit annotation = method.getMethodAnnotation(RateLimit.class);
        if (annotation == null) return true;
        String identity;
        if ("user".equals(annotation.scope())) {
            Object userId = request.getAttribute("authenticatedUserId");
            if (userId == null) throw new IllegalStateException("User rate limit requires authenticatedUserId");
            identity = userId.toString();
        } else {
            identity = request.getRemoteAddr();
        }
        RateLimitService.Decision decision = service.check(annotation.scope(), identity);
        response.setHeader("X-RateLimit-Limit", Integer.toString(decision.limit()));
        response.setHeader("X-RateLimit-Remaining", Long.toString(decision.remaining()));
        if (!decision.allowed()) throw new RateLimitExceededException(decision.retryAfterSeconds());
        return true;
    }
}
