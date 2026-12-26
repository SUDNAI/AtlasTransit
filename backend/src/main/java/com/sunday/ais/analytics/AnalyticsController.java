package com.sunday.ais.analytics;

import com.sunday.ais.common.ApiResponse;
import com.sunday.ais.land.LandService;
import com.sunday.ais.ratelimit.RateLimit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/analytics")
public class AnalyticsController {
    private final AnalyticsService service;
    private final LandService landService;

    public AnalyticsController(AnalyticsService service, LandService landService) {
        this.service = service;
        this.landService = landService;
    }

    @GetMapping("/overview")
    @RateLimit
    public ApiResponse<Map<String, Object>> overview(@RequestParam String start,
                                                      @RequestParam String end) {
        return ApiResponse.ok(service.overview(start, end));
    }

    @GetMapping("/ports/{portCode}/daily")
    @RateLimit
    public ApiResponse<Map<String, Object>> daily(@PathVariable String portCode,
                                                   @RequestParam String start,
                                                   @RequestParam String end) {
        return ApiResponse.ok(service.daily(portCode, start, end));
    }

    @GetMapping("/ports/{portCode}/port-calls")
    @RateLimit
    public ApiResponse<Map<String, Object>> portCalls(
            @PathVariable String portCode,
            @RequestParam String start,
            @RequestParam String end,
            @RequestParam(required = false) String stayType,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "enteredAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.portCalls(portCode, start, end, stayType,
                category, sortBy, sortDir, page, size));
    }

    @GetMapping("/sea-land/overview")
    @RateLimit
    public ApiResponse<Map<String, Object>> seaLandOverview(@RequestParam String start,
                                                             @RequestParam String end) {
        return ApiResponse.ok(landService.seaLandOverview(start, end));
    }

    @GetMapping("/ports/{portCode}/sea-land")
    @RateLimit
    public ApiResponse<Map<String, Object>> portSeaLand(@PathVariable String portCode,
                                                         @RequestParam String start,
                                                         @RequestParam String end) {
        return ApiResponse.ok(landService.portSeaLandAnalytics(portCode, start, end));
    }
}
