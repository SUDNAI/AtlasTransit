package com.sunday.ais.vessel;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import com.sunday.ais.common.QueryValidation;
import com.sunday.ais.common.UtcTime;
import com.sunday.ais.port.PortService;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class VesselService {
    private final VesselMapper mapper;
    private final PortService portService;
    private final ObjectMapper objectMapper;

    public VesselService(VesselMapper mapper, PortService portService, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.portService = portService;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> search(String q, String portCode, String category, int page, int size) {
        QueryValidation.page(page, size);
        portCode = QueryValidation.optional(portCode);
        category = QueryValidation.category(category);
        if (portCode != null) {
            portService.requirePort(portCode);
        }
        String term = q == null || q.isBlank() ? null : q.trim();
        String namePattern = term == null ? null : "%" + term + "%";
        String mmsiPattern = term != null && term.matches("[0-9]+") ? term + "%" : null;
        long total = mapper.countVessels(term, namePattern, mmsiPattern, portCode, category);
        long offset = ((long) page - 1) * size;
        List<Map<String, Object>> items = new ArrayList<>();
        if (offset < total) {
            for (Map<String, Object> row : mapper.searchVessels(
                    term, namePattern, mmsiPattern, portCode, category, size, offset)) {
                items.add(vesselView(row, false));
            }
        }
        return Map.of("items", items, "page", page, "size", size,
                "total", total, "totalPages", (total + size - 1) / size);
    }

    public Map<String, Object> vessel(long mmsi) {
        return vesselView(requireVessel(mmsi), true);
    }

    public Map<String, Object> track(long mmsi, String startText, String endText,
                                     String portCode, double zoom) {
        Map<String, Object> vessel = requireVessel(mmsi);
        portCode = QueryValidation.optional(portCode);
        if (portCode != null) {
            portService.requirePort(portCode);
        }
        Instant start = UtcTime.parse(startText, "start");
        Instant end = UtcTime.parse(endText, "end");
        UtcTime.validateWindow(start, end, Duration.ofDays(14));
        double tolerance = toleranceForZoom(zoom);
        OffsetDateTime databaseStart = UtcTime.databaseValue(start);
        OffsetDateTime databaseEnd = UtcTime.databaseValue(end);

        Map<String, Object> trackRow = mapper.selectTrack(
                mmsi, databaseStart, databaseEnd, portCode, tolerance);
        long rawPointCount = ((Number) trackRow.get("raw_point_count")).longValue();
        int simplifiedPointCount = ((Number) trackRow.get("simplified_point_count")).intValue();
        Object geometry = Map.of("type", "LineString", "coordinates", List.of());
        if (trackRow.get("geometry_json") != null) {
            try {
                geometry = objectMapper.readTree((String) trackRow.get("geometry_json"));
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException("Invalid track geometry from PostGIS", ex);
            }
        }

        List<Map<String, Object>> telemetry = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectTelemetry(
                mmsi, databaseStart, databaseEnd, portCode)) {
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("ts", UtcTime.fromDatabase(row.get("base_date_time")));
            point.put("sog", row.get("sog"));
            point.put("cog", row.get("cog"));
            point.put("heading", row.get("heading"));
            point.put("navStatus", row.get("nav_status"));
            telemetry.add(point);
        }

        List<Map<String, Object>> portCalls = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectPortCalls(
                mmsi, databaseStart, databaseEnd, portCode)) {
            Map<String, Object> call = new LinkedHashMap<>();
            call.put("id", row.get("id"));
            call.put("portCode", row.get("port_code"));
            call.put("enteredAt", UtcTime.fromDatabase(row.get("entered_at")));
            call.put("exitedAt", UtcTime.fromDatabase(row.get("exited_at")));
            call.put("anchorageWaitMin", row.get("anchorage_wait_min"));
            call.put("berthStayMin", row.get("berth_stay_min"));
            call.put("stayType", row.get("stay_type"));
            portCalls.add(call);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("mmsi", mmsi);
        data.put("vesselName", vessel.get("vessel_name"));
        data.put("vesselCategory", vessel.get("vessel_category"));
        data.put("rawPointCount", rawPointCount);
        data.put("simplifiedPointCount", simplifiedPointCount);
        data.put("toleranceDegrees", tolerance);
        data.put("trackGeoJson", Map.of("type", "Feature", "geometry", geometry,
                "properties", Map.of("mmsi", mmsi)));
        data.put("telemetry", telemetry);
        data.put("portCalls", portCalls);
        return data;
    }

    public static double toleranceForZoom(double zoom) {
        if (!Double.isFinite(zoom) || zoom < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "zoom must be a finite nonnegative number");
        }
        if (zoom <= 8) {
            return 0.005;
        }
        if (zoom <= 11) {
            return 0.001;
        }
        if (zoom <= 13) {
            return 0.0002;
        }
        return 0;
    }

    private Map<String, Object> requireVessel(long mmsi) {
        Map<String, Object> row = mapper.selectVessel(mmsi);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Vessel not found: " + mmsi);
        }
        return row;
    }

    private Map<String, Object> vesselView(Map<String, Object> row, boolean detail) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("mmsi", row.get("mmsi"));
        view.put("vesselName", row.get("vessel_name"));
        view.put("imo", row.get("imo"));
        view.put("callSign", row.get("call_sign"));
        view.put("vesselType", row.get("vessel_type"));
        view.put("vesselCategory", row.get("vessel_category"));
        view.put("length", row.get("length"));
        view.put("width", row.get("width"));
        view.put("draft", row.get("draft"));
        view.put("lastSeenAt", UtcTime.fromDatabase(row.get("last_seen_at")));
        if (detail) {
            view.put("transceiver", row.get("transceiver"));
            view.put("cargo", row.get("cargo"));
        }
        return view;
    }
}
