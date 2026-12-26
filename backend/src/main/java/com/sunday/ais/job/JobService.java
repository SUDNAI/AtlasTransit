package com.sunday.ais.job;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import com.sunday.ais.common.QueryValidation;
import com.sunday.ais.common.UtcTime;
import com.sunday.ais.geofence.GeofenceService;
import com.sunday.ais.lock.DistributedLockService;
import com.sunday.ais.port.PortService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

@Service
public class JobService {
    private static final Logger log = LoggerFactory.getLogger(JobService.class);
    private static final Duration RECOMPUTE_LEASE = Duration.ofSeconds(60);
    private final AsyncJobMapper mapper;
    private final PortService ports;
    private final GeofenceService geofences;
    private final DistributedLockService locks;
    private final JobProgressService progress;
    private final JobWorker worker;
    private final JobFiles files;
    private final ExecutorService executor;
    private final ScheduledExecutorService maintenance;
    private final Set<UUID> active = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final ObjectMapper json;

    public JobService(AsyncJobMapper mapper, PortService ports, GeofenceService geofences,
                      DistributedLockService locks, JobProgressService progress,
                      JobWorker worker, JobFiles files,
                      @Qualifier("jobExecutor") ExecutorService jobExecutor,
                      @Qualifier("jobMaintenanceExecutor") ScheduledExecutorService maintenance,
                      ObjectMapper json) {
        this.mapper = mapper;
        this.ports = ports;
        this.geofences = geofences;
        this.locks = locks;
        this.progress = progress;
        this.worker = worker;
        this.files = files;
        this.executor = jobExecutor;
        this.maintenance = maintenance;
        this.json = json;
    }

    public record ScanSpec(String portCode, Instant start, Instant end,
                           String geometryJson, List<String> categories) {}
    public record ExportSpec(String portCode, String dataset, String format,
                             Instant start, Instant end, List<String> categories, Long mmsi) {}
    public record RecomputeSpec(String portCode, LocalDate first, LocalDate last) {}
    public record Submission(boolean existing, Map<String, Object> data) {}
    public record Download(Path path, String mediaType, String filename) {}

    public Submission submitScan(long userId, String key, JobRequests.Scan request) {
        if (request == null) invalid("Request body is required");
        Submission duplicate = earlyDuplicate(userId, key);
        if (duplicate != null) return duplicate;
        ports.requirePort(request.portCode());
        Instant[] window = window(request.start(), request.end(), Duration.ofDays(31));
        if ((request.geofenceId() == null) == (request.geometry() == null))
            invalid("Exactly one of geofenceId and geometry is required");
        JsonNode geometry = request.geofenceId() != null
                ? geofences.ownedGeometry(userId, request.geofenceId(), request.portCode()) : request.geometry();
        String geometryJson = geofences.validatePolygon(geometry).geometryJson();
        List<String> categories = categories(request.categories());
        ScanSpec spec = new ScanSpec(request.portCode(), window[0], window[1], geometryJson, categories);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("portCode", spec.portCode());
        params.put("geofenceId", request.geofenceId());
        params.put("geometry", geometry);
        params.put("start", spec.start());
        params.put("end", spec.end());
        params.put("categories", categories);
        return submit(userId, key, "GEOFENCE_SCAN", params, null,
                (id, leaseValid) -> worker.runScan(id, spec));
    }

    public Submission submitExport(long userId, String key, JobRequests.Export request) {
        if (request == null) invalid("Request body is required");
        Submission duplicate = earlyDuplicate(userId, key);
        if (duplicate != null) return duplicate;
        ports.requirePort(request.portCode());
        if (!("POSITIONS".equals(request.dataset())
                || "PORT_CALLS".equals(request.dataset())
                || "LAND_CORRIDOR_METRICS".equals(request.dataset())
                || "LAND_HUB_METRICS".equals(request.dataset()))
                || !("CSV".equals(request.format()) || "GEOJSON".equals(request.format())))
            invalid("Invalid dataset or format");
        if (request.mmsi() != null && request.mmsi() < 1) invalid("mmsi must be positive");
        Instant[] window = window(request.start(), request.end(), null);
        List<String> categories = categories(request.categories());
        ExportSpec spec = new ExportSpec(request.portCode(), request.dataset(), request.format(),
                window[0], window[1], categories, request.mmsi());
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("portCode", spec.portCode());
        params.put("dataset", spec.dataset());
        params.put("format", spec.format());
        params.put("start", spec.start());
        params.put("end", spec.end());
        params.put("categories", categories);
        params.put("mmsi", spec.mmsi());
        return submit(userId, key, "DATA_EXPORT", params, null,
                (id, leaseValid) -> worker.runExport(id, spec));
    }

    public Submission submitRecompute(long userId, String key, JobRequests.Recompute request) {
        if (request == null) invalid("Request body is required");
        Submission duplicate = earlyDuplicate(userId, key);
        if (duplicate != null) return duplicate;
        ports.requirePort(request.portCode());
        LocalDate first;
        LocalDate last;
        try {
            first = LocalDate.parse(request.startDate());
            last = LocalDate.parse(request.endDate());
        } catch (java.time.DateTimeException | NullPointerException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Dates must be YYYY-MM-DD");
        }
        if (last.isBefore(first))
            invalid("Invalid recompute date range");
        RecomputeSpec spec = new RecomputeSpec(request.portCode(), first, last);
        Map<String, Object> params = Map.of("portCode", spec.portCode(),
                "startDate", first, "endDate", last);
        return submit(userId, key, "PORT_CALL_RECOMPUTE", params, spec.portCode(),
                (id, leaseValid) -> worker.runRecompute(id, spec, leaseValid));
    }

    public Submission submitLandRecompute(long userId, String key, JobRequests.Recompute request) {
        if (request == null) invalid("Request body is required");
        Submission duplicate = earlyDuplicate(userId, key);
        if (duplicate != null) return duplicate;
        ports.requirePort(request.portCode());
        LocalDate first;
        LocalDate last;
        try {
            first = LocalDate.parse(request.startDate());
            last = LocalDate.parse(request.endDate());
        } catch (java.time.DateTimeException | NullPointerException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Dates must be YYYY-MM-DD");
        }
        if (last.isBefore(first))
            invalid("Invalid recompute date range");
        RecomputeSpec spec = new RecomputeSpec(request.portCode(), first, last);
        Map<String, Object> params = Map.of("portCode", spec.portCode(),
                "startDate", first, "endDate", last);
        return submit(userId, key, "LAND_RECOMPUTE", params, spec.portCode(),
                (id, leaseValid) -> worker.runLandRecompute(id, spec, leaseValid));
    }

    private Submission submit(long userId, String headerKey, String type,
                              Map<String, Object> params, String recomputePort,
                              JobTask task) {
        String paramsJson = serialize(params);
        String key = idempotencyKey(userId, type, paramsJson, headerKey);
        Map<String, Object> existing = mapper.findByIdempotency(userId, key);
        if (existing != null) return new Submission(true, view(existing));
        String jobLockKey = DistributedLockService.jobKey(userId, key);
        String jobToken = locks.tryLock(jobLockKey, Duration.ofSeconds(30));
        if (jobToken == null) {
            existing = mapper.findByIdempotency(userId, key);
            if (existing != null) return new Submission(true, view(existing));
            throw new BusinessException(ErrorCode.CONFLICT, "Idempotent submission is in progress");
        }
        String recomputeKey = recomputePort == null ? null :
                ("LAND_RECOMPUTE".equals(type)
                        ? DistributedLockService.landRecomputeKey(recomputePort)
                        : DistributedLockService.recomputeKey(recomputePort));
        String recomputeToken = null;
        boolean handedOff = false;
        try {
            existing = mapper.findByIdempotency(userId, key);
            if (existing != null) return new Submission(true, view(existing));
            if (recomputeKey != null) {
                // A recompute can exceed the 30-second submission lock; keep this port lock for the run.
                recomputeToken = locks.tryLock(recomputeKey, RECOMPUTE_LEASE);
                if (recomputeToken == null)
                    throw new BusinessException(ErrorCode.CONFLICT, "Port recompute already running");
            }
            UUID id = UUID.randomUUID();
            try {
                mapper.insert(id, userId, type, key, paramsJson);
            } catch (DuplicateKeyException ex) {
                return new Submission(true, view(mapper.findByIdempotency(userId, key)));
            }
            active.add(id);
            progress.pending(id);
            dispatch(id, recomputeKey, recomputeToken, task);
            handedOff = true;
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("jobId", id);
            summary.put("jobType", type);
            summary.put("status", "PENDING");
            summary.put("progressPct", 0);
            summary.put("createdAt", UtcTime.fromDatabase(mapper.find(id).get("created_at")));
            return new Submission(false, summary);
        } finally {
            if (!handedOff && recomputeKey != null && recomputeToken != null)
                locks.release(recomputeKey, recomputeToken);
            locks.release(jobLockKey, jobToken);
        }
    }

    @FunctionalInterface
    private interface JobTask {
        void run(UUID id, BooleanSupplier leaseValid);
    }

    private void dispatch(UUID id, String recomputeKey, String recomputeToken, JobTask task) {
        AtomicBoolean leaseValid = new AtomicBoolean(true);
        ScheduledFuture<?> renewal;
        try {
            renewal = recomputeKey == null ? null : maintenance.scheduleAtFixedRate(() -> {
                try {
                    if (!locks.renew(recomputeKey, recomputeToken, RECOMPUTE_LEASE)) leaseValid.set(false);
                } catch (RuntimeException ex) {
                    leaseValid.set(false);
                    log.error("Could not renew recompute lock for {}", id, ex);
                }
            }, 10, 10, TimeUnit.SECONDS);
        } catch (RuntimeException ex) {
            active.remove(id);
            progress.update(id, "FAILED", 0, "Task could not start", null, null,
                    "Lock renewal could not start: " + ex.getClass().getSimpleName());
            throw ex;
        }
        active.add(id);
        try {
            executor.execute(() -> {
                try { task.run(id, leaseValid::get); }
                finally {
                    active.remove(id);
                    if (renewal != null) renewal.cancel(false);
                    if (recomputeKey != null) locks.release(recomputeKey, recomputeToken);
                }
            });
        } catch (RuntimeException ex) {
            active.remove(id);
            if (renewal != null) renewal.cancel(false);
            progress.update(id, "FAILED", 0, "Task could not start", null, null,
                    "Task executor rejected submission: " + ex.getClass().getSimpleName());
            throw ex;
        }
    }

    public void recoverUnfinished() {
        for (Map<String, Object> row : mapper.unfinished()) {
            UUID id = (UUID) row.get("job_id");
            if (active.contains(id)) continue;
            String type = (String) row.get("job_type");
            String recomputeKey = null;
            String recomputeToken = null;
            try {
                JsonNode params = json.readTree((String) row.get("params_json"));
                JobTask task;
                if ("GEOFENCE_SCAN".equals(type)) {
                    ScanSpec spec = new ScanSpec(params.path("portCode").asText(),
                            Instant.parse(params.path("start").asText()),
                            Instant.parse(params.path("end").asText()),
                            json.writeValueAsString(params.path("geometry")),
                            storedCategories(params));
                    task = (jobId, leaseValid) -> worker.runScan(jobId, spec);
                } else if ("DATA_EXPORT".equals(type)) {
                    ExportSpec spec = new ExportSpec(params.path("portCode").asText(),
                            params.path("dataset").asText(), params.path("format").asText(),
                            Instant.parse(params.path("start").asText()),
                            Instant.parse(params.path("end").asText()),
                            storedCategories(params),
                            params.hasNonNull("mmsi") ? params.path("mmsi").asLong() : null);
                    task = (jobId, leaseValid) -> worker.runExport(jobId, spec);
                } else if ("PORT_CALL_RECOMPUTE".equals(type)) {
                    RecomputeSpec spec = new RecomputeSpec(params.path("portCode").asText(),
                            LocalDate.parse(params.path("startDate").asText()),
                            LocalDate.parse(params.path("endDate").asText()));
                    recomputeKey = DistributedLockService.recomputeKey(spec.portCode());
                    recomputeToken = locks.tryLock(recomputeKey, RECOMPUTE_LEASE);
                    if (recomputeToken == null) continue;
                    task = (jobId, leaseValid) -> worker.runRecompute(jobId, spec, leaseValid);
                } else if ("LAND_RECOMPUTE".equals(type)) {
                    RecomputeSpec spec = new RecomputeSpec(params.path("portCode").asText(),
                            LocalDate.parse(params.path("startDate").asText()),
                            LocalDate.parse(params.path("endDate").asText()));
                    recomputeKey = DistributedLockService.landRecomputeKey(spec.portCode());
                    recomputeToken = locks.tryLock(recomputeKey, RECOMPUTE_LEASE);
                    if (recomputeToken == null) continue;
                    task = (jobId, leaseValid) -> worker.runLandRecompute(jobId, spec, leaseValid);
                } else {
                    throw new IllegalArgumentException("Unknown job type: " + type);
                }
                progress.update(id, "PENDING", 0, "Recovered after server restart", null, null, null);
                dispatch(id, recomputeKey, recomputeToken, task);
            } catch (Exception ex) {
                if (recomputeKey != null && recomputeToken != null) locks.release(recomputeKey, recomputeToken);
                log.error("Could not recover async job {}", id, ex);
                progress.update(id, "FAILED", 0, "Recovery failed", null, null,
                        "Could not recover job: " + ex.getClass().getSimpleName());
            }
        }
    }

    private List<String> storedCategories(JsonNode params) {
        return params.hasNonNull("categories")
                ? json.convertValue(params.path("categories"),
                    new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {})
                : List.of();
    }

    public Map<String, Object> detail(long userId, UUID id) {
        return view(requireOwner(userId, id));
    }

    public Map<String, Object> list(long userId, int page, int size) {
        QueryValidation.page(page, size);
        long total = mapper.count(userId);
        long offset = ((long) page - 1) * size;
        List<Map<String, Object>> items = new ArrayList<>();
        if (offset < total) {
            for (Map<String, Object> row : mapper.list(userId, size, offset)) items.add(view(row));
        }
        return Map.of("items", items, "page", page, "size", size,
                "total", total, "totalPages", (total + size - 1) / size);
    }

    public org.springframework.web.servlet.mvc.method.annotation.SseEmitter events(long userId, UUID id) {
        requireOwner(userId, id);
        return progress.subscribe(id, () -> detail(userId, id));
    }

    public Download download(long userId, UUID id) {
        Map<String, Object> row = requireOwner(userId, id);
        Path path = files.checked((String) row.get("artifact_path"));
        if (path == null) throw new BusinessException(ErrorCode.NOT_FOUND, "Artifact not ready");
        String ext = path.getFileName().toString().substring(path.getFileName().toString().lastIndexOf('.') + 1);
        String media = switch (ext) {
            case "csv" -> "text/csv";
            case "geojson" -> "application/geo+json";
            default -> "application/json";
        };
        return new Download(path, media, "atlastransit-" + id + "." + ext);
    }

    private Map<String, Object> requireOwner(long userId, UUID id) {
        Map<String, Object> row = mapper.find(id);
        if (row == null) throw new BusinessException(ErrorCode.NOT_FOUND, "Job not found");
        if (((Number) row.get("user_id")).longValue() != userId)
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not your job");
        return row;
    }

    private Map<String, Object> view(Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jobId", row.get("job_id"));
        result.put("jobType", row.get("job_type"));
        result.put("status", row.get("status"));
        result.put("progressPct", row.get("progress_pct"));
        result.put("params", parseJson((String) row.get("params_json")));
        result.put("resultSummary", parseJson((String) row.get("result_summary_json")));
        result.put("errorMessage", row.get("error_message"));
        result.put("createdAt", UtcTime.fromDatabase(row.get("created_at")));
        result.put("finishedAt", UtcTime.fromDatabase(row.get("finished_at")));
        return result;
    }

    private Object parseJson(String text) {
        if (text == null) return null;
        try { return json.readTree(text); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("Invalid job JSON", ex); }
    }

    private String serialize(Object value) {
        try { return json.writeValueAsString(canonical(json.valueToTree(value))); }
        catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    private Submission earlyDuplicate(long userId, String headerKey) {
        if (headerKey == null) return null;
        validateHeaderKey(headerKey);
        Map<String, Object> existing = mapper.findByIdempotency(userId, headerKey);
        return existing == null ? null : new Submission(true, view(existing));
    }

    private static Object canonical(JsonNode node) {
        if (node.isObject()) {
            Map<String, Object> sorted = new TreeMap<>();
            node.fields().forEachRemaining(field -> sorted.put(field.getKey(), canonical(field.getValue())));
            return sorted;
        }
        if (node.isArray()) {
            List<Object> values = new ArrayList<>();
            node.forEach(child -> values.add(canonical(child)));
            return values;
        }
        return node;
    }

    private static String idempotencyKey(long userId, String type, String params, String header) {
        if (header != null) {
            validateHeaderKey(header);
            return header;
        }
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest((userId + "|" + type + "|" + params).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    private static void validateHeaderKey(String header) {
        if (header.isBlank() || header.length() > 128 || header.chars().anyMatch(Character::isWhitespace))
            invalid("Invalid Idempotency-Key");
    }

    private static List<String> categories(List<String> requested) {
        if (requested == null) return List.of();
        List<String> result = new ArrayList<>();
        for (String value : requested) {
            if (value == null || value.isBlank()) invalid("Invalid category");
            result.add(QueryValidation.category(value));
        }
        return result.stream().distinct().sorted().toList();
    }

    private static Instant[] window(String startText, String endText, Duration maximum) {
        Instant start = UtcTime.parse(startText, "start");
        Instant end = UtcTime.parse(endText, "end");
        if (!end.isAfter(start) || (maximum != null && Duration.between(start, end).compareTo(maximum) > 0))
            invalid("Invalid time window");
        return new Instant[]{start, end};
    }

    private static void invalid(String message) {
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, message);
    }
}
