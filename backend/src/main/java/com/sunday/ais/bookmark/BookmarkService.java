package com.sunday.ais.bookmark;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import com.sunday.ais.common.UtcTime;
import com.sunday.ais.port.PortService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class BookmarkService {
    private static final Set<String> TYPES = Set.of("VESSEL", "PLAYBACK_VIEW");
    private final BookmarkMapper mapper;
    private final PortService ports;
    private final ObjectMapper json;

    public BookmarkService(BookmarkMapper mapper, PortService ports, ObjectMapper json) {
        this.mapper = mapper;
        this.ports = ports;
        this.json = json;
    }

    public List<Map<String, Object>> list(long userId) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> row : mapper.list(userId)) result.add(view(row));
        return result;
    }

    @Transactional
    public Map<String, Object> create(long userId, String type, String portCode,
                                      Long mmsi, String title, JsonNode payload) {
        if (!TYPES.contains(type)) invalid("bookmarkType must be VESSEL or PLAYBACK_VIEW");
        if (portCode == null || portCode.isBlank()) invalid("portCode is required");
        ports.requirePort(portCode);
        if (title == null || title.isBlank() || title.length() > 128
                || (mmsi != null && mmsi < 1)) invalid("Invalid title or mmsi");
        String payloadText;
        try { payloadText = payload == null ? "{}" : json.writeValueAsString(payload); }
        catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
        long id = mapper.insert(userId, type, portCode, mmsi, title.trim(), payloadText);
        return view(mapper.find(id));
    }

    @Transactional
    public void delete(long userId, long id) {
        Long owner = mapper.owner(id);
        if (owner == null) throw new BusinessException(ErrorCode.NOT_FOUND, "Bookmark not found");
        if (owner != userId) throw new BusinessException(ErrorCode.FORBIDDEN, "Not your bookmark");
        if (mapper.delete(id, userId) == 0) throw new BusinessException(ErrorCode.NOT_FOUND, "Bookmark not found");
    }

    private Map<String, Object> view(Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", row.get("id"));
        result.put("bookmarkType", row.get("bookmark_type"));
        result.put("portCode", row.get("port_code"));
        result.put("mmsi", row.get("mmsi"));
        result.put("title", row.get("title"));
        try { result.put("payload", json.readTree((String) row.get("payload_json"))); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("Invalid bookmark payload", ex); }
        result.put("createdAt", UtcTime.fromDatabase(row.get("created_at")));
        return result;
    }

    private static void invalid(String message) {
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, message);
    }
}
