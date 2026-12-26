package com.sunday.ais.geofence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import com.sunday.ais.common.QueryValidation;
import com.sunday.ais.common.UtcTime;
import com.sunday.ais.port.PortService;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class GeofenceService {
    private final GeofenceMapper mapper;
    private final PortService ports;
    private final ObjectMapper json;

    public GeofenceService(GeofenceMapper mapper, PortService ports, ObjectMapper json) {
        this.mapper = mapper;
        this.ports = ports;
        this.json = json;
    }

    public List<Map<String, Object>> list(long userId, String portCode) {
        portCode = QueryValidation.optional(portCode);
        if (portCode != null) ports.requirePort(portCode);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> row : mapper.list(userId, portCode)) result.add(view(row));
        return result;
    }

    @Transactional
    public Map<String, Object> create(long userId, String portCode, String name,
                                      String description, JsonNode geometry) {
        if (portCode == null || portCode.isBlank()) invalid("portCode is required");
        ports.requirePort(portCode);
        if (name == null || name.isBlank() || name.length() > 128
                || (description != null && description.length() > 512)) invalid("Invalid name or description");
        ValidatedPolygon polygon = validatePolygon(geometry);
        long id = mapper.insert(userId, portCode, name.trim(), description,
                polygon.geometryJson(), polygon.areaSqKm());
        return view(mapper.find(id));
    }

    public JsonNode ownedGeometry(long userId, long id, String portCode) {
        Long owner = mapper.owner(id);
        if (owner == null) throw new BusinessException(ErrorCode.NOT_FOUND, "Geofence not found");
        if (owner != userId) throw new BusinessException(ErrorCode.FORBIDDEN, "Not your geofence");
        Map<String, Object> row = mapper.find(id);
        if (!portCode.equals(row.get("port_code"))) invalid("Geofence belongs to another port");
        try { return json.readTree((String) row.get("geometry_json")); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("Invalid stored geometry", ex); }
    }

    public ValidatedPolygon validatePolygon(JsonNode geometry) {
        validateCoordinates(geometry);
        String geometryText;
        try { geometryText = json.writeValueAsString(geometry); }
        catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
        Map<String, Object> checked;
        try { checked = mapper.validateGeometry(geometryText); }
        catch (DataAccessException ex) { throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid Polygon geometry"); }
        if (checked == null || !Boolean.TRUE.equals(checked.get("valid"))
                || ((Number) checked.get("vertices")).intValue() < 4
                || ((Number) checked.get("vertices")).intValue() > 200
                || checked.get("area_sq_km") == null
                || ((Number) checked.get("area_sq_km")).doubleValue() <= 0
                || ((Number) checked.get("area_sq_km")).doubleValue() > 2500) {
            invalid("Polygon must be valid, have 4-200 vertices and area <= 2500 km2");
        }
        return new ValidatedPolygon(geometryText, ((Number) checked.get("area_sq_km")).doubleValue());
    }

    public record ValidatedPolygon(String geometryJson, double areaSqKm) {}

    @Transactional
    public void delete(long userId, long id) {
        Long owner = mapper.owner(id);
        if (owner == null) throw new BusinessException(ErrorCode.NOT_FOUND, "Geofence not found");
        if (owner != userId) throw new BusinessException(ErrorCode.FORBIDDEN, "Not your geofence");
        if (mapper.delete(id, userId) == 0) throw new BusinessException(ErrorCode.NOT_FOUND, "Geofence not found");
    }

    private Map<String, Object> view(Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", row.get("id"));
        result.put("portCode", row.get("port_code"));
        result.put("name", row.get("name"));
        result.put("description", row.get("description"));
        result.put("areaSqKm", row.get("area_sq_km"));
        try { result.put("geometry", json.readTree((String) row.get("geometry_json"))); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("Invalid PostGIS geometry", ex); }
        result.put("createdAt", UtcTime.fromDatabase(row.get("created_at")));
        return result;
    }

    private void validateCoordinates(JsonNode geometry) {
        if (geometry == null || !"Polygon".equals(geometry.path("type").asText())
                || !geometry.path("coordinates").isArray()
                || geometry.path("coordinates").isEmpty()) invalid("geometry must be a GeoJSON Polygon");
        int vertices = 0;
        for (JsonNode ring : geometry.path("coordinates")) {
            if (!ring.isArray() || ring.size() < 4) invalid("Polygon rings must contain at least 4 points");
            vertices += ring.size();
            if (!ring.get(0).equals(ring.get(ring.size() - 1))) invalid("Polygon rings must be closed");
            for (JsonNode point : ring) {
                if (!point.isArray() || point.size() != 2
                        || !point.get(0).isNumber() || !point.get(1).isNumber()
                        || !Double.isFinite(point.get(0).asDouble()) || !Double.isFinite(point.get(1).asDouble())
                        || Math.abs(point.get(0).asDouble()) > 180
                        || Math.abs(point.get(1).asDouble()) > 90) invalid("Invalid WGS84 coordinates");
            }
        }
        if (vertices > 200) invalid("Polygon has more than 200 vertices");
    }

    private static void invalid(String message) {
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, message);
    }
}
