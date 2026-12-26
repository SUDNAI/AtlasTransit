package com.sunday.ais.diagnostics;

import com.sunday.ais.common.ApiResponse;
import com.sunday.ais.ratelimit.RateLimit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/diagnostics")
public class DiagnosticsController {
    private final DiagnosticsService service;

    public DiagnosticsController(DiagnosticsService service) {
        this.service = service;
    }

    @GetMapping("/causal")
    @RateLimit
    public ApiResponse<Map<String, Object>> causal(
            @RequestParam String portCode,
            @RequestParam String startDate,
            @RequestParam String endDate) {
        return ApiResponse.ok(service.causal(portCode, startDate, endDate));
    }

    @GetMapping("/bottlenecks")
    @RateLimit
    public ApiResponse<Map<String, Object>> bottlenecks(
            @RequestParam String portCode,
            @RequestParam String startDate,
            @RequestParam String endDate) {
        return ApiResponse.ok(service.bottlenecks(portCode, startDate, endDate));
    }

    @GetMapping("/incidents")
    @RateLimit
    public ApiResponse<Map<String, Object>> incidents(
            @RequestParam String portCode,
            @RequestParam String startDate,
            @RequestParam String endDate) {
        return ApiResponse.ok(service.incidents(portCode, startDate, endDate));
    }

    @PostMapping("/fault-simulation")
    @RateLimit
    public ApiResponse<Map<String, Object>> simulateFault(
            @RequestBody DiagnosticsService.FaultSimulationRequest request) {
        return ApiResponse.ok(service.simulateFault(request));
    }
}
