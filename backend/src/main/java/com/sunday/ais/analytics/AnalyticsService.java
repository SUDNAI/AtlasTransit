package com.sunday.ais.analytics;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import com.sunday.ais.common.QueryValidation;
import com.sunday.ais.common.UtcTime;
import com.sunday.ais.cache.CacheService;
import com.sunday.ais.port.PortService;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class AnalyticsService {
    private static final Set<String> STAY_TYPES = Set.of(
            "ANCHOR_AND_BERTH", "DIRECT_BERTH", "ANCHOR_ONLY");
    private static final Set<String> SORT_FIELDS = Set.of(
            "enteredAt", "anchorageWaitMin", "berthStayMin");
    private final AnalyticsMapper mapper;
    private final PortService portService;
    private final ObjectMapper objectMapper;
    private final CacheService cache;

    public AnalyticsService(AnalyticsMapper mapper, PortService portService,
                            ObjectMapper objectMapper, CacheService cache) {
        this.mapper = mapper;
        this.portService = portService;
        this.objectMapper = objectMapper;
        this.cache = cache;
    }

    public Map<String, Object> overview(String startText, String endText) {
        LocalDate[] window = dateWindow(startText, endText);
        String key = "atlastransit:cache:analytics:overview:" + window[0] + ":" + window[1];
        return cache.getOrLoad(key, 1800, 300,
                () -> loadOverview(window), value -> ((List<?>) value.get("ports")).isEmpty(),
                () -> Map.of("startDate", window[0], "endDate", window[1], "ports", List.of()));
    }

    private Map<String, Object> loadOverview(LocalDate[] window) {
        List<Map<String, Object>> ports = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectOverview(window[0], window[1])) {
            Map<String, Object> port = new LinkedHashMap<>();
            port.put("portCode", row.get("port_code"));
            port.put("nameZh", row.get("name_zh"));
            port.put("totalPortCalls", row.get("total_port_calls"));
            port.put("avgDailyActiveVessels", row.get("avg_daily_active_vessels"));
            port.put("avgAnchoredVessels", row.get("avg_anchored_vessels"));
            port.put("avgAnchorageWaitMin", row.get("avg_anchorage_wait_min"));
            port.put("avgCongestionIndex", row.get("avg_congestion_index"));
            port.put("peakCongestionDate", dateOrNull(row.get("peak_congestion_date")));
            port.put("peakCongestionIndex", row.get("peak_congestion_index"));
            ports.add(port);
        }
        return Map.of("startDate", window[0], "endDate", window[1], "ports", ports);
    }

    public Map<String, Object> daily(String portCode, String startText, String endText) {
        portService.requirePort(portCode);
        LocalDate[] window = dateWindow(startText, endText);
        String key = "atlastransit:cache:analytics:daily:" + portCode + ":" + window[0] + ":" + window[1];
        return cache.getOrLoad(key, 1800, 300,
                () -> loadDaily(portCode, window), value -> ((List<?>) value.get("series")).isEmpty(),
                () -> Map.of("portCode", portCode, "series", List.of()));
    }

    private Map<String, Object> loadDaily(String portCode, LocalDate[] window) {
        List<Map<String, Object>> series = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectDaily(portCode, window[0], window[1])) {
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("metricDate", dateOrNull(row.get("metric_date")));
            point.put("activeVessels", row.get("active_vessels"));
            point.put("anchoredVessels", row.get("anchored_vessels"));
            point.put("berthedVessels", row.get("berthed_vessels"));
            point.put("arrivals", row.get("arrivals"));
            point.put("departures", row.get("departures"));
            point.put("avgAnchorageWaitMin", row.get("avg_anchorage_wait_min"));
            point.put("congestionIndex", row.get("congestion_index"));
            point.put("typeBreakdown", parseBreakdown((String) row.get("type_breakdown")));
            series.add(point);
        }
        return Map.of("portCode", portCode, "series", series);
    }

    public Map<String, Object> portCalls(String portCode, String startText, String endText,
                                         String stayType, String category, String sortBy,
                                         String sortDir, int page, int size) {
        portService.requirePort(portCode);
        Instant start = UtcTime.parse(startText, "start");
        Instant end = UtcTime.parse(endText, "end");
        if (!end.isAfter(start)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "end must be after start");
        }
        QueryValidation.page(page, size);
        stayType = QueryValidation.optional(stayType);
        category = QueryValidation.category(category);
        sortBy = QueryValidation.optional(sortBy);
        sortDir = QueryValidation.optional(sortDir);
        if (stayType != null && !STAY_TYPES.contains(stayType)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid stayType");
        }
        if (sortBy == null) sortBy = "enteredAt";
        if (sortDir == null) sortDir = "desc";
        if (!SORT_FIELDS.contains(sortBy) || !("asc".equals(sortDir) || "desc".equals(sortDir))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid sortBy or sortDir");
        }
        var dbStart = UtcTime.databaseValue(start);
        var dbEnd = UtcTime.databaseValue(end);
        long total = mapper.countPortCalls(portCode, dbStart, dbEnd, stayType, category);
        long offset = ((long) page - 1) * size;
        List<Map<String, Object>> items = new ArrayList<>();
        if (offset < total) {
            for (Map<String, Object> row : mapper.selectPortCalls(portCode, dbStart, dbEnd,
                    stayType, category, sortBy, sortDir, size, offset)) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", row.get("id"));
                item.put("portCode", row.get("port_code"));
                item.put("mmsi", row.get("mmsi"));
                item.put("vesselName", row.get("vessel_name"));
                item.put("vesselCategory", row.get("vessel_category"));
                item.put("enteredAt", UtcTime.fromDatabase(row.get("entered_at")));
                item.put("exitedAt", UtcTime.fromDatabase(row.get("exited_at")));
                item.put("anchorageWaitMin", row.get("anchorage_wait_min"));
                item.put("berthStayMin", row.get("berth_stay_min"));
                item.put("totalStayMin", row.get("total_stay_min"));
                item.put("stayType", row.get("stay_type"));
                item.put("maxDraft", row.get("max_draft"));
                items.add(item);
            }
        }
        return Map.of("items", items, "page", page, "size", size,
                "total", total, "totalPages", (total + size - 1) / size);
    }

    static LocalDate[] dateWindow(String startText, String endText) {
        try {
            LocalDate start = LocalDate.parse(startText);
            LocalDate end = LocalDate.parse(endText);
            if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) >= 366) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "date window must be ordered and at most 366 days inclusive");
            }
            return new LocalDate[]{start, end};
        } catch (java.time.DateTimeException | NullPointerException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "start and end must be YYYY-MM-DD dates");
        }
    }

    private static LocalDate dateOrNull(Object value) {
        if (value == null) return null;
        if (value instanceof LocalDate date) return date;
        if (value instanceof Date date) return date.toLocalDate();
        return LocalDate.parse(value.toString());
    }

    private Map<String, Integer> parseBreakdown(String text) {
        try {
            return objectMapper.readValue(text, new TypeReference<>() {});
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Invalid type_breakdown JSON", ex);
        }
    }
}
