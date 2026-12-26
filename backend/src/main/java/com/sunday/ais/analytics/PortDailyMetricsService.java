package com.sunday.ais.analytics;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.analytics.engine.PortCallDetectorService.DailyScan;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.util.Map;

@Service
public class PortDailyMetricsService {
    private final AnalyticsMapper mapper;
    private final ObjectMapper objectMapper;

    public PortDailyMetricsService(AnalyticsMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void recompute(String portCode, DailyScan scan) {
        var start = scan.date().atStartOfDay().atOffset(ZoneOffset.UTC);
        var end = scan.date().plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);
        Map<String, Object> stats = mapper.selectCallDailyStats(portCode, start, end);
        int arrivals = ((Number) stats.get("arrivals")).intValue();
        int departures = ((Number) stats.get("departures")).intValue();
        double avgWait = ((Number) stats.get("avg_wait")).doubleValue();
        double index = CongestionIndex.calculate(avgWait, mapper.selectBaselineWait(portCode),
                scan.anchored(), scan.active());
        try {
            mapper.upsertDailyMetrics(portCode, scan.date(), scan.active(), scan.anchored(),
                    scan.berthed(), arrivals, departures, avgWait, index,
                    objectMapper.writeValueAsString(scan.typeBreakdown()));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Cannot serialize vessel type breakdown", ex);
        }
    }
}
