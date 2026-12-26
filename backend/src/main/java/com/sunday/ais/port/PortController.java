package com.sunday.ais.port;

import com.sunday.ais.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/ports")
public class PortController {
    private final PortService service;

    public PortController(PortService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> listPorts() {
        return ApiResponse.ok(service.listPorts());
    }

    @GetMapping("/{portCode}/zones")
    public ApiResponse<Map<String, Object>> zones(@PathVariable String portCode) {
        return ApiResponse.ok(service.zones(portCode));
    }
}
