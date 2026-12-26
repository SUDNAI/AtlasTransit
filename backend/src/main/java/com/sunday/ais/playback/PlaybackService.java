package com.sunday.ais.playback;

import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import com.sunday.ais.common.QueryValidation;
import com.sunday.ais.common.UtcTime;
import com.sunday.ais.cache.CacheService;
import com.sunday.ais.port.PortService;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class PlaybackService {
    public static final List<String> POINT_SCHEMA = List.of(
            "mmsi", "lon", "lat", "sog", "cog", "heading", "navStatus");
    private static final List<Integer> BUCKET_SECONDS = List.of(60, 300, 600, 900);

    private final PlaybackMapper mapper;
    private final PortService portService;
    private final CacheService cache;

    public PlaybackService(PlaybackMapper mapper, PortService portService, CacheService cache) {
        this.mapper = mapper;
        this.portService = portService;
        this.cache = cache;
    }

    public Map<String, Object> playback(String portCode, String startText, String endText,
                                        int bucketSeconds, String categoriesText,
                                        Double minSog, Double maxSog) {
        portService.requirePort(portCode);
        Instant start = UtcTime.parse(startText, "start");
        Instant end = UtcTime.parse(endText, "end");
        UtcTime.validateWindow(start, end, Duration.ofHours(24));
        if (!BUCKET_SECONDS.contains(bucketSeconds)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "bucketSeconds must be 60, 300, 600 or 900");
        }
        if ((minSog != null && (!Double.isFinite(minSog) || minSog < 0))
                || (maxSog != null && (!Double.isFinite(maxSog) || maxSog < 0))
                || (minSog != null && maxSog != null && minSog > maxSog)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "minSog and maxSog must be finite nonnegative values with minSog <= maxSog");
        }
        List<String> categories = QueryValidation.categories(categoriesText);
        if (end.isAfter(Instant.now())) {
            return loadPlayback(portCode, start, end, bucketSeconds, categories, minSog, maxSog);
        }
        String key = "atlastransit:cache:playback:" + portCode + ":" + start.toEpochMilli()
                + ":" + end.toEpochMilli() + ":" + bucketSeconds + ":"
                + filterHash(categories, minSog, maxSog);
        return cache.getOrLoad(key, 900, 120,
                () -> loadPlayback(portCode, start, end, bucketSeconds, categories, minSog, maxSog),
                value -> ((List<?>) value.get("frames")).isEmpty(),
                () -> emptyPlayback(portCode, start, end, bucketSeconds));
    }

    private Map<String, Object> loadPlayback(String portCode, Instant start, Instant end,
                                             int bucketSeconds, List<String> categories,
                                             Double minSog, Double maxSog) {
        List<Map<String, Object>> rows = mapper.selectFramePoints(portCode,
                UtcTime.databaseValue(start), UtcTime.databaseValue(end),
                bucketSeconds, categories, minSog, maxSog);

        Map<String, Object> vessels = new LinkedHashMap<>();
        Map<Instant, List<List<Object>>> framePoints = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String mmsi = String.valueOf(row.get("mmsi"));
            vessels.computeIfAbsent(mmsi, ignored -> {
                Map<String, Object> vessel = new LinkedHashMap<>();
                vessel.put("vesselName", row.get("vessel_name"));
                vessel.put("vesselCategory", row.get("vessel_category"));
                vessel.put("length", row.get("length"));
                vessel.put("width", row.get("width"));
                vessel.put("draft", row.get("draft"));
                return vessel;
            });
            Instant bucket = UtcTime.fromDatabase(row.get("bucket_ts"));
            framePoints.computeIfAbsent(bucket, ignored -> new ArrayList<>()).add(
                    Arrays.asList(row.get("mmsi"), row.get("lon"), row.get("lat"),
                            row.get("sog"), row.get("cog"), row.get("heading"),
                            row.get("nav_status")));
        }
        List<Map<String, Object>> frames = new ArrayList<>();
        framePoints.forEach((timestamp, points) ->
                frames.add(Map.of("ts", timestamp, "points", points)));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("portCode", portCode);
        data.put("start", start);
        data.put("end", end);
        data.put("bucketSeconds", bucketSeconds);
        data.put("pointSchema", POINT_SCHEMA);
        data.put("vessels", vessels);
        data.put("frames", frames);
        return data;
    }

    private Map<String, Object> emptyPlayback(String portCode, Instant start, Instant end,
                                              int bucketSeconds) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("portCode", portCode);
        data.put("start", start);
        data.put("end", end);
        data.put("bucketSeconds", bucketSeconds);
        data.put("pointSchema", POINT_SCHEMA);
        data.put("vessels", Map.of());
        data.put("frames", List.of());
        return data;
    }

    private String filterHash(List<String> categories, Double minSog, Double maxSog) {
        try {
            String canonical = String.join(",", categories.stream().sorted().toList())
                    + "|" + minSog + "|" + maxSog;
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
