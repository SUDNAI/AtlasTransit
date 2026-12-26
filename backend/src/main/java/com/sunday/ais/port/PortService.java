package com.sunday.ais.port;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import com.sunday.ais.common.UtcTime;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class PortService {
    private final PortMapper mapper;
    private final ObjectMapper objectMapper;

    public PortService(PortMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    public void requirePort(String portCode) {
        if (!mapper.existsPort(portCode)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Port not found: " + portCode);
        }
    }

    public List<Map<String, Object>> listPorts() {
        List<Map<String, Object>> ports = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectPortsWithRange()) {
            Map<String, Object> boundingBox = new LinkedHashMap<>();
            boundingBox.put("west", row.get("bbox_west"));
            boundingBox.put("south", row.get("bbox_south"));
            boundingBox.put("east", row.get("bbox_east"));
            boundingBox.put("north", row.get("bbox_north"));

            Instant first = UtcTime.fromDatabase(row.get("first_seen_at"));
            Instant last = UtcTime.fromDatabase(row.get("last_seen_at"));
            Map<String, Object> availableTimeRange = null;
            if (first != null && last != null) {
                Instant endExclusive = last.atZone(ZoneOffset.UTC).toLocalDate()
                        .plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
                availableTimeRange = Map.of("start", first, "endExclusive", endExclusive);
            }

            Map<String, Object> port = new LinkedHashMap<>();
            port.put("portCode", row.get("port_code"));
            port.put("nameEn", row.get("name_en"));
            port.put("nameZh", row.get("name_zh"));
            port.put("timezone", row.get("timezone"));
            port.put("boundingBox", boundingBox);
            port.put("center", List.of(row.get("center_lon"), row.get("center_lat")));
            port.put("defaultZoom", row.get("default_zoom"));
            port.put("availableTimeRange", availableTimeRange);
            ports.add(port);
        }
        return ports;
    }

    public Map<String, Object> zones(String portCode) {
        requirePort(portCode);
        List<Map<String, Object>> features = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectZones(portCode)) {
            Map<String, Object> properties = new LinkedHashMap<>();
            properties.put("portCode", row.get("port_code"));
            properties.put("zoneCode", row.get("zone_code"));
            properties.put("zoneName", row.get("zone_name"));
            properties.put("zoneType", row.get("zone_type"));
            try {
                features.add(Map.of(
                        "type", "Feature",
                        "id", row.get("zone_code"),
                        "geometry", objectMapper.readTree((String) row.get("geometry_json")),
                        "properties", properties));
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException("Invalid zone geometry from PostGIS", ex);
            }
        }
        return Map.of("type", "FeatureCollection", "features", features);
    }
}
