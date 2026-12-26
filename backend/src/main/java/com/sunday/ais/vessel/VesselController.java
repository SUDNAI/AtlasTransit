package com.sunday.ais.vessel;

import com.sunday.ais.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/vessels")
public class VesselController {
    private final VesselService service;

    public VesselController(VesselService service) {
        this.service = service;
    }

    @GetMapping("/search")
    public ApiResponse<Map<String, Object>> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String portCode,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.search(q, portCode, category, page, size));
    }

    @GetMapping("/{mmsi}")
    public ApiResponse<Map<String, Object>> vessel(@PathVariable long mmsi) {
        return ApiResponse.ok(service.vessel(mmsi));
    }

    @GetMapping("/{mmsi}/track")
    public ApiResponse<Map<String, Object>> track(
            @PathVariable long mmsi,
            @RequestParam String start,
            @RequestParam String end,
            @RequestParam(required = false) String portCode,
            @RequestParam(defaultValue = "11.0") double zoom) {
        return ApiResponse.ok(service.track(mmsi, start, end, portCode, zoom));
    }
}
