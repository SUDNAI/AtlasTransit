package com.sunday.ais.job;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

public final class JobRequests {
    private JobRequests() {}
    public record Scan(String portCode, Long geofenceId, JsonNode geometry,
                       String start, String end, List<String> categories) {}
    public record Export(String portCode, String dataset, String format,
                         String start, String end, List<String> categories, Long mmsi) {}
    public record Recompute(String portCode, String startDate, String endDate) {}
}
