package com.sunday.ais.playback;

import com.sunday.ais.common.ApiResponse;
import com.sunday.ais.ratelimit.RateLimit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/ports/{portCode}/playback")
public class PlaybackController {
    private final PlaybackService service;

    public PlaybackController(PlaybackService service) {
        this.service = service;
    }

    @GetMapping
    @RateLimit
    public ApiResponse<Map<String, Object>> playback(
            @PathVariable String portCode,
            @RequestParam String start,
            @RequestParam String end,
            @RequestParam(defaultValue = "300") int bucketSeconds,
            @RequestParam(required = false) String categories,
            @RequestParam(required = false) Double minSog,
            @RequestParam(required = false) Double maxSog) {
        return ApiResponse.ok(service.playback(portCode, start, end,
                bucketSeconds, categories, minSog, maxSog));
    }
}
