package com.sunday.ais.land;

import com.sunday.ais.common.ApiResponse;
import com.sunday.ais.ratelimit.RateLimit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class LandController {
    private final LandService service;

    public LandController(LandService service) {
        this.service = service;
    }

    @GetMapping("/ports/{portCode}/land/network")
    @RateLimit
    public ApiResponse<Map<String, Object>> network(@PathVariable String portCode) {
        return ApiResponse.ok(service.network(portCode));
    }

    @GetMapping("/ports/{portCode}/land/playback")
    @RateLimit
    public ApiResponse<Map<String, Object>> playback(
            @PathVariable String portCode,
            @RequestParam String start,
            @RequestParam String end,
            @RequestParam(defaultValue = "300") int bucketSeconds,
            @RequestParam(required = false) String modes) {
        return ApiResponse.ok(service.playback(portCode, start, end, bucketSeconds, modes));
    }

    @GetMapping("/land/corridors/{corridorCode}/profile")
    @RateLimit
    public ApiResponse<Map<String, Object>> corridorProfile(
            @PathVariable String corridorCode,
            @RequestParam String start,
            @RequestParam String end) {
        return ApiResponse.ok(service.corridorProfile(corridorCode, start, end));
    }

    @GetMapping("/land/hubs/{hubCode}/profile")
    @RateLimit
    public ApiResponse<Map<String, Object>> hubProfile(
            @PathVariable String hubCode,
            @RequestParam String start,
            @RequestParam String end) {
        return ApiResponse.ok(service.hubProfile(hubCode, start, end));
    }
}
