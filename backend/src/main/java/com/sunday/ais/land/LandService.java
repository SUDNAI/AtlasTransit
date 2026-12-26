package com.sunday.ais.land;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.cache.CacheService;
import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import com.sunday.ais.common.UtcTime;
import com.sunday.ais.port.PortService;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Date;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

@Service
public class LandService {
    public static final List<String> CORRIDOR_SCHEMA = List.of(
            "corridorCode", "avgSpeedKph", "volumeVehPerHr", "congestionIndex", "status");
    public static final List<String> HUB_SCHEMA = List.of(
            "hubCode", "queueWaitMin", "throughputTeuPerHr", "utilizationPct", "congestionIndex", "status");
    private static final List<Integer> BUCKET_SECONDS = List.of(60, 300, 600, 900);
    private static final Set<String> VALID_MODES = Set.of("HIGHWAY", "RAIL");

    private final LandMapper mapper;
    private final PortService portService;
    private final CacheService cache;
    private final ObjectMapper objectMapper;

    public LandService(LandMapper mapper, PortService portService,
                       CacheService cache, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.portService = portService;
        this.cache = cache;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> network(String portCode) {
        portService.requirePort(portCode);
        String key = "atlastransit:cache:land:network:" + portCode;
        return cache.getOrLoad(key, 1800, 300,
                () -> loadNetwork(portCode),
                value -> ((List<?>) ((Map<?, ?>) value.get("corridors")).get("features")).isEmpty(),
                () -> Map.of(
                        "portCode", portCode,
                        "hinterlandBounds", Map.of(),
                        "corridors", Map.of("type", "FeatureCollection", "features", List.of()),
                        "hubs", Map.of("type", "FeatureCollection", "features", List.of())));
    }

    private Map<String, Object> loadNetwork(String portCode) {
        List<Map<String, Object>> corridorFeatures = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectCorridors(portCode)) {
            Map<String, Object> props = mapCorridorMeta(row);
            corridorFeatures.add(Map.of(
                    "type", "Feature",
                    "id", row.get("corridor_code"),
                    "geometry", parseGeometry((String) row.get("geometry_json")),
                    "properties", props));
        }
        List<Map<String, Object>> hubFeatures = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectHubs(portCode)) {
            Map<String, Object> props = mapHubMeta(row);
            hubFeatures.add(Map.of(
                    "type", "Feature",
                    "id", row.get("hub_code"),
                    "geometry", parseGeometry((String) row.get("geometry_json")),
                    "properties", props));
        }
        Map<String, Object> env = mapper.selectHinterlandBounds(portCode);
        Map<String, Object> bounds = new LinkedHashMap<>();
        if (env != null && env.get("west") != null) {
            bounds.put("west", env.get("west"));
            bounds.put("south", env.get("south"));
            bounds.put("east", env.get("east"));
            bounds.put("north", env.get("north"));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("portCode", portCode);
        data.put("hinterlandBounds", bounds);
        data.put("corridors", Map.of("type", "FeatureCollection", "features", corridorFeatures));
        data.put("hubs", Map.of("type", "FeatureCollection", "features", hubFeatures));
        return data;
    }

    public Map<String, Object> playback(String portCode, String startText, String endText,
                                        int bucketSeconds, String modesText) {
        portService.requirePort(portCode);
        Instant start = UtcTime.parse(startText, "start");
        Instant end = UtcTime.parse(endText, "end");
        UtcTime.validateWindow(start, end, Duration.ofHours(24));
        if (!BUCKET_SECONDS.contains(bucketSeconds)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "bucketSeconds must be 60, 300, 600 or 900");
        }
        List<String> modes = parseModes(modesText);
        if (end.isAfter(Instant.now())) {
            return loadPlayback(portCode, start, end, bucketSeconds, modes);
        }
        String key = "atlastransit:cache:land:playback:" + portCode + ":" + start.toEpochMilli()
                + ":" + end.toEpochMilli() + ":" + bucketSeconds + ":" + hashModes(modes);
        return cache.getOrLoad(key, 900, 120,
                () -> loadPlayback(portCode, start, end, bucketSeconds, modes),
                value -> ((List<?>) value.get("frames")).isEmpty(),
                () -> emptyPlayback(portCode, start, end, bucketSeconds));
    }

    private Map<String, Object> loadPlayback(String portCode, Instant start, Instant end,
                                             int bucketSeconds, List<String> modes) {
        var dbStart = UtcTime.databaseValue(start);
        var dbEnd = UtcTime.databaseValue(end);
        TreeMap<Instant, List<List<Object>>> corridorsByTs = new TreeMap<>();
        TreeMap<Instant, List<List<Object>>> hubsByTs = new TreeMap<>();

        for (Map<String, Object> row : mapper.selectCorridorPlaybackFrames(
                portCode, dbStart, dbEnd, bucketSeconds, modes)) {
            Instant ts = UtcTime.fromDatabase(row.get("bucket_ts"));
            double ci = ((Number) row.get("congestion_index")).doubleValue();
            corridorsByTs.computeIfAbsent(ts, k -> new ArrayList<>()).add(Arrays.asList(
                    row.get("corridor_code"),
                    row.get("avg_speed_kph"),
                    row.get("volume_veh_per_hr"),
                    ci,
                    LandTrafficMath.trafficStatus(ci)));
            hubsByTs.computeIfAbsent(ts, k -> new ArrayList<>());
        }
        for (Map<String, Object> row : mapper.selectHubPlaybackFrames(portCode, dbStart, dbEnd, bucketSeconds)) {
            Instant ts = UtcTime.fromDatabase(row.get("bucket_ts"));
            double ci = ((Number) row.get("congestion_index")).doubleValue();
            hubsByTs.computeIfAbsent(ts, k -> new ArrayList<>()).add(Arrays.asList(
                    row.get("hub_code"),
                    row.get("queue_wait_min"),
                    row.get("throughput_teu_per_hr"),
                    row.get("utilization_pct"),
                    ci,
                    LandTrafficMath.trafficStatus(ci)));
            corridorsByTs.computeIfAbsent(ts, k -> new ArrayList<>());
        }

        List<Map<String, Object>> frames = new ArrayList<>();
        for (Instant ts : corridorsByTs.keySet()) {
            Map<String, Object> frame = new LinkedHashMap<>();
            frame.put("ts", ts);
            frame.put("corridors", corridorsByTs.getOrDefault(ts, List.of()));
            frame.put("hubs", hubsByTs.getOrDefault(ts, List.of()));
            frames.add(frame);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("portCode", portCode);
        data.put("start", start);
        data.put("end", end);
        data.put("bucketSeconds", bucketSeconds);
        data.put("corridorSchema", CORRIDOR_SCHEMA);
        data.put("hubSchema", HUB_SCHEMA);
        data.put("frames", frames);
        return data;
    }

    private Map<String, Object> emptyPlayback(String portCode, Instant start, Instant end, int bucketSeconds) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("portCode", portCode);
        data.put("start", start);
        data.put("end", end);
        data.put("bucketSeconds", bucketSeconds);
        data.put("corridorSchema", CORRIDOR_SCHEMA);
        data.put("hubSchema", HUB_SCHEMA);
        data.put("frames", List.of());
        return data;
    }

    public Map<String, Object> corridorProfile(String corridorCode, String startText, String endText) {
        Map<String, Object> meta = mapper.selectCorridorByCode(corridorCode);
        if (meta == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Corridor not found: " + corridorCode);
        }
        Instant start = UtcTime.parse(startText, "start");
        Instant end = UtcTime.parse(endText, "end");
        UtcTime.validateWindow(start, end, Duration.ofDays(14));
        String key = "atlastransit:cache:land:corridor:" + corridorCode + ":" + start.toEpochMilli() + ":" + end.toEpochMilli();
        return cache.getOrLoad(key, 900, 120,
                () -> loadCorridorProfile(meta, corridorCode, start, end),
                value -> ((List<?>) value.get("series")).isEmpty(),
                () -> Map.of("corridor", mapCorridorMeta(meta), "summary", Map.of(),
                        "peakPeriods", List.of(), "series", List.of()));
    }

    private Map<String, Object> loadCorridorProfile(Map<String, Object> meta, String corridorCode,
                                                    Instant start, Instant end) {
        List<Map<String, Object>> rows = mapper.selectCorridorProfileSeries(
                corridorCode, UtcTime.databaseValue(start), UtcTime.databaseValue(end));
        List<Map<String, Object>> series = new ArrayList<>();
        double speedSum = 0, ciSum = 0, maxCi = -1;
        long volSum = 0;
        String peakTs = null;
        for (Map<String, Object> row : rows) {
            Instant ts = UtcTime.fromDatabase(row.get("bucket_time"));
            double speed = ((Number) row.get("avg_speed_kph")).doubleValue();
            int volume = ((Number) row.get("volume_veh_per_hr")).intValue();
            double ci = ((Number) row.get("congestion_index")).doubleValue();
            speedSum += speed;
            volSum += volume;
            ciSum += ci;
            if (ci > maxCi) {
                maxCi = ci;
                peakTs = ts.toString();
            }
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("ts", ts);
            point.put("avgSpeedKph", speed);
            point.put("volumeVehPerHr", volume);
            point.put("truckSharePct", row.get("truck_share_pct"));
            point.put("congestionIndex", ci);
            point.put("status", row.get("status"));
            point.put("sourceType", row.get("source_type"));
            series.add(point);
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        if (!rows.isEmpty()) {
            int n = rows.size();
            summary.put("avgSpeedKph", LandTrafficMath.round1(speedSum / n));
            summary.put("avgVolumeVehPerHr", Math.round((double) volSum / n));
            summary.put("avgCongestionIndex", LandTrafficMath.round1(ciSum / n));
            summary.put("peakCongestionIndex", LandTrafficMath.round1(maxCi));
            summary.put("peakTimestamp", peakTs);
            summary.put("sampleCount", n);
        }
        List<Map<String, Object>> peaks = series.stream()
                .sorted((a, b) -> Double.compare(
                        ((Number) b.get("congestionIndex")).doubleValue(),
                        ((Number) a.get("congestionIndex")).doubleValue()))
                .limit(5)
                .toList();
        return Map.of(
                "corridor", mapCorridorMeta(meta),
                "summary", summary,
                "peakPeriods", peaks,
                "series", series);
    }

    public Map<String, Object> hubProfile(String hubCode, String startText, String endText) {
        Map<String, Object> meta = mapper.selectHubByCode(hubCode);
        if (meta == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Hub not found: " + hubCode);
        }
        Instant start = UtcTime.parse(startText, "start");
        Instant end = UtcTime.parse(endText, "end");
        UtcTime.validateWindow(start, end, Duration.ofDays(14));
        String key = "atlastransit:cache:land:hub:" + hubCode + ":" + start.toEpochMilli() + ":" + end.toEpochMilli();
        return cache.getOrLoad(key, 900, 120,
                () -> loadHubProfile(meta, hubCode, start, end),
                value -> ((List<?>) value.get("series")).isEmpty(),
                () -> Map.of("hub", mapHubMeta(meta), "linkedMaritime", Map.of(),
                        "summary", Map.of(), "series", List.of()));
    }

    private Map<String, Object> loadHubProfile(Map<String, Object> meta, String hubCode,
                                               Instant start, Instant end) {
        var dbStart = UtcTime.databaseValue(start);
        var dbEnd = UtcTime.databaseValue(end);
        List<Map<String, Object>> rows = mapper.selectHubProfileSeries(hubCode, dbStart, dbEnd);
        List<Map<String, Object>> series = new ArrayList<>();
        double queueSum = 0, maxQueue = -1, utilSum = 0, ciSum = 0;
        long throughputSum = 0;
        String peakTs = null;
        for (Map<String, Object> row : rows) {
            Instant ts = UtcTime.fromDatabase(row.get("bucket_time"));
            double q = ((Number) row.get("queue_wait_min")).doubleValue();
            int thr = ((Number) row.get("throughput_teu_per_hr")).intValue();
            double util = ((Number) row.get("utilization_pct")).doubleValue();
            double ci = ((Number) row.get("congestion_index")).doubleValue();
            queueSum += q;
            throughputSum += thr;
            utilSum += util;
            ciSum += ci;
            if (q > maxQueue) {
                maxQueue = q;
                peakTs = ts.toString();
            }
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("ts", ts);
            point.put("queueWaitMin", q);
            point.put("throughputTeuPerHr", thr);
            point.put("utilizationPct", util);
            point.put("congestionIndex", ci);
            point.put("status", row.get("status"));
            point.put("sourceType", row.get("source_type"));
            series.add(point);
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        if (!rows.isEmpty()) {
            int n = rows.size();
            summary.put("avgQueueWaitMin", LandTrafficMath.round1(queueSum / n));
            summary.put("peakQueueWaitMin", LandTrafficMath.round1(maxQueue));
            summary.put("avgThroughputTeuPerHr", Math.round((double) throughputSum / n));
            summary.put("avgUtilizationPct", LandTrafficMath.round1(utilSum / n));
            summary.put("avgCongestionIndex", LandTrafficMath.round1(ciSum / n));
            summary.put("peakTimestamp", peakTs);
            summary.put("sampleCount", n);
        }
        Map<String, Object> seaRow = mapper.selectLinkedMaritimeSummary(
                (String) meta.get("port_code"), dbStart, dbEnd);
        Map<String, Object> linkedMaritime = new LinkedHashMap<>();
        if (seaRow != null) {
            linkedMaritime.put("linkedZoneCode", meta.get("linked_zone_code"));
            linkedMaritime.put("portCallCount", seaRow.get("port_call_count"));
            linkedMaritime.put("avgBerthStayMin", seaRow.get("avg_berth_stay_min"));
            linkedMaritime.put("avgAnchorageWaitMin", seaRow.get("avg_anchorage_wait_min"));
        }
        return Map.of(
                "hub", mapHubMeta(meta),
                "linkedMaritime", linkedMaritime,
                "summary", summary,
                "series", series);
    }

    public Map<String, Object> seaLandOverview(String startText, String endText) {
        LocalDate[] window = dateWindow(startText, endText);
        String key = "atlastransit:cache:analytics:sea-land:overview:" + window[0] + ":" + window[1];
        return cache.getOrLoad(key, 1800, 300,
                () -> loadSeaLandOverview(window),
                value -> ((List<?>) value.get("ports")).isEmpty(),
                () -> Map.of("startDate", window[0], "endDate", window[1], "ports", List.of()));
    }

    private Map<String, Object> loadSeaLandOverview(LocalDate[] window) {
        List<Map<String, Object>> ports = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectSeaLandOverview(window[0], window[1])) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("portCode", row.get("port_code"));
            item.put("nameZh", row.get("name_zh"));
            item.put("seaCongestionIndex", row.get("sea_congestion_index"));
            item.put("avgAnchorageWaitMin", row.get("avg_anchorage_wait_min"));
            item.put("avgBerthedVessels", row.get("avg_berthed_vessels"));
            item.put("landCongestionIndex", row.get("land_congestion_index"));
            item.put("highwayCongestionIndex", row.get("highway_congestion_index"));
            item.put("railUtilizationPct", row.get("rail_utilization_pct"));
            item.put("avgGateQueueMin", row.get("avg_gate_queue_min"));
            item.put("peakGateQueueMin", row.get("peak_gate_queue_min"));
            item.put("railModeSharePct", row.get("rail_mode_share_pct"));
            item.put("seaLandLagHours", row.get("sea_land_lag_hours"));
            ports.add(item);
        }
        return Map.of("startDate", window[0], "endDate", window[1], "ports", ports);
    }

    public Map<String, Object> portSeaLandAnalytics(String portCode, String startText, String endText) {
        portService.requirePort(portCode);
        LocalDate[] window = dateWindow(startText, endText);
        String key = "atlastransit:cache:analytics:sea-land:port:" + portCode + ":" + window[0] + ":" + window[1];
        return cache.getOrLoad(key, 1800, 300,
                () -> loadPortSeaLandAnalytics(portCode, window),
                value -> ((List<?>) value.get("series")).isEmpty(),
                () -> Map.of("portCode", portCode, "startDate", window[0], "endDate", window[1],
                        "series", List.of(), "lagCorrelation", Map.of(),
                        "modeSplit", Map.of(), "topCorridors", List.of(), "topHubs", List.of()));
    }

    private Map<String, Object> loadPortSeaLandAnalytics(String portCode, LocalDate[] window) {
        List<Map<String, Object>> rows = mapper.selectPortSeaLandDaily(portCode, window[0], window[1]);
        List<Map<String, Object>> series = new ArrayList<>();
        List<Double> seaSeries = new ArrayList<>();
        List<Double> landSeries = new ArrayList<>();
        double railShareSum = 0.0;
        for (Map<String, Object> row : rows) {
            double seaCi = ((Number) row.get("sea_congestion_index")).doubleValue();
            double landCi = ((Number) row.get("land_congestion_index")).doubleValue();
            double railShare = ((Number) row.get("rail_mode_share_pct")).doubleValue();
            seaSeries.add(seaCi);
            landSeries.add(landCi);
            railShareSum += railShare;

            Map<String, Object> point = new LinkedHashMap<>();
            point.put("metricDate", dateOrNull(row.get("metric_date")));
            point.put("seaCongestionIndex", seaCi);
            point.put("berthedVessels", row.get("berthed_vessels"));
            point.put("landCongestionIndex", landCi);
            point.put("highwayCongestionIndex", row.get("highway_congestion_index"));
            point.put("railUtilizationPct", row.get("rail_utilization_pct"));
            point.put("avgGateQueueMin", row.get("avg_gate_queue_min"));
            point.put("peakGateQueueMin", row.get("peak_gate_queue_min"));
            point.put("railModeSharePct", railShare);
            point.put("totalFreightVolume", row.get("total_freight_volume"));
            series.add(point);
        }

        double avgRailShare = rows.isEmpty() ? 0.0 : LandTrafficMath.round1(railShareSum / rows.size());
        Map<String, Object> modeSplit = Map.of(
                "railSharePct", avgRailShare,
                "roadSharePct", LandTrafficMath.round1(Math.max(0.0, 100.0 - avgRailShare)));

        Instant startTs = window[0].atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant endTs = window[1].plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        var dbStart = UtcTime.databaseValue(startTs);
        var dbEnd = UtcTime.databaseValue(endTs);

        List<Map<String, Object>> topCorridors = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectTopBottleneckCorridors(portCode, dbStart, dbEnd, 6)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("corridorCode", row.get("corridor_code"));
            item.put("nameEn", row.get("name_en"));
            item.put("nameZh", row.get("name_zh"));
            item.put("mode", row.get("mode"));
            item.put("roadRef", row.get("road_ref"));
            item.put("freeFlowSpeedKph", row.get("free_flow_speed_kph"));
            item.put("avgSpeedKph", row.get("avg_speed_kph"));
            item.put("avgVolumeVehPerHr", row.get("avg_volume_veh_per_hr"));
            item.put("avgCongestionIndex", row.get("avg_congestion_index"));
            item.put("peakCongestionIndex", row.get("peak_congestion_index"));
            item.put("status", LandTrafficMath.trafficStatus(((Number) row.get("avg_congestion_index")).doubleValue()));
            topCorridors.add(item);
        }

        List<Map<String, Object>> topHubs = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectTopBottleneckHubs(portCode, dbStart, dbEnd, 4)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("hubCode", row.get("hub_code"));
            item.put("nameEn", row.get("name_en"));
            item.put("nameZh", row.get("name_zh"));
            item.put("hubType", row.get("hub_type"));
            item.put("mode", row.get("mode"));
            item.put("capacityTeuPerHr", row.get("capacity_teu_per_hr"));
            item.put("avgQueueWaitMin", row.get("avg_queue_wait_min"));
            item.put("peakQueueWaitMin", row.get("peak_queue_wait_min"));
            item.put("avgUtilizationPct", row.get("avg_utilization_pct"));
            item.put("avgCongestionIndex", row.get("avg_congestion_index"));
            item.put("status", LandTrafficMath.trafficStatus(((Number) row.get("avg_congestion_index")).doubleValue()));
            topHubs.add(item);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("portCode", portCode);
        data.put("startDate", window[0]);
        data.put("endDate", window[1]);
        data.put("lagCorrelation", LandTrafficMath.bestLagCorrelation(seaSeries, landSeries, 2));
        data.put("modeSplit", modeSplit);
        data.put("series", series);
        data.put("topCorridors", topCorridors);
        data.put("topHubs", topHubs);
        return data;
    }

    private Map<String, Object> mapCorridorMeta(Map<String, Object> row) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("corridorCode", row.get("corridor_code"));
        props.put("portCode", row.get("port_code"));
        props.put("nameEn", row.get("name_en"));
        props.put("nameZh", row.get("name_zh"));
        props.put("mode", row.get("mode"));
        props.put("roadRef", row.get("road_ref"));
        props.put("direction", row.get("direction"));
        props.put("freeFlowSpeedKph", row.get("free_flow_speed_kph"));
        props.put("capacityVehPerHr", row.get("capacity_veh_per_hr"));
        props.put("lengthKm", row.get("length_km"));
        props.put("geometrySource", row.get("geometry_source"));
        return props;
    }

    private Map<String, Object> mapHubMeta(Map<String, Object> row) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("hubCode", row.get("hub_code"));
        props.put("portCode", row.get("port_code"));
        props.put("linkedZoneCode", row.get("linked_zone_code"));
        props.put("nameEn", row.get("name_en"));
        props.put("nameZh", row.get("name_zh"));
        props.put("hubType", row.get("hub_type"));
        props.put("mode", row.get("mode"));
        props.put("capacityTeuPerHr", row.get("capacity_teu_per_hr"));
        props.put("lon", row.get("lon"));
        props.put("lat", row.get("lat"));
        return props;
    }

    private Object parseGeometry(String geoJson) {
        try {
            return objectMapper.readTree(geoJson);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Invalid land geometry from PostGIS", ex);
        }
    }

    private static List<String> parseModes(String modesText) {
        if (modesText == null || modesText.isBlank()) {
            return List.of();
        }
        List<String> modes = new ArrayList<>();
        for (String part : modesText.split(",")) {
            String normalized = part.trim().toUpperCase(Locale.ROOT);
            if (!VALID_MODES.contains(normalized)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "modes must contain only HIGHWAY or RAIL");
            }
            if (!modes.contains(normalized)) {
                modes.add(normalized);
            }
        }
        modes.sort(String::compareTo);
        return modes;
    }

    private static String hashModes(List<String> modes) {
        try {
            String canonical = String.join(",", modes);
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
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
}
