package com.sunday.ais.job;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

@Service
public class JobProgressService {
    private static final Logger log = LoggerFactory.getLogger(JobProgressService.class);
    private final AsyncJobMapper mapper;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final ScheduledExecutorService heartbeats;
    private final Map<UUID, CopyOnWriteArrayList<SseEmitter>> listeners = new ConcurrentHashMap<>();

    public JobProgressService(AsyncJobMapper mapper, StringRedisTemplate redis,
                              ObjectMapper json,
                              @Qualifier("jobHeartbeatExecutor") ScheduledExecutorService jobHeartbeatExecutor) {
        this.mapper = mapper;
        this.redis = redis;
        this.json = json;
        this.heartbeats = jobHeartbeatExecutor;
    }

    public void pending(UUID id) {
        redisProgress(id, "PENDING", 0, "Queued");
    }

    public void update(UUID id, String status, int percent, String message,
                       Map<String, Object> summary, String artifactPath, String errorMessage) {
        boolean terminal = "COMPLETED".equals(status) || "FAILED".equals(status);
        String summaryJson = null;
        if (summary != null) {
            try { summaryJson = json.writeValueAsString(summary); }
            catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
        }
        synchronized (listeners) {
            mapper.update(id, status, percent, summaryJson, artifactPath, errorMessage, terminal);
            redisProgress(id, status, percent, message);
            Map<String, Object> payload;
            if ("COMPLETED".equals(status)) {
                payload = Map.of("jobId", id, "status", status, "progressPct", percent,
                        "resultSummary", summary == null ? Map.of() : summary);
            } else if ("FAILED".equals(status)) {
                payload = Map.of("jobId", id, "status", status, "progressPct", percent,
                        "errorMessage", errorMessage == null ? "Task failed" : errorMessage);
            } else {
                payload = Map.of("jobId", id, "status", status, "progressPct", percent,
                        "message", message);
            }
            String event = terminal ? status.toLowerCase(java.util.Locale.ROOT) : "progress";
            for (SseEmitter emitter : listeners.getOrDefault(id, new CopyOnWriteArrayList<>())) {
                send(emitter, event, payload);
                if (terminal) emitter.complete();
            }
            if (terminal) listeners.remove(id);
        }
    }

    public SseEmitter subscribe(UUID id, Supplier<Map<String, Object>> currentState) {
        SseEmitter emitter = new SseEmitter(0L);
        emitter.onCompletion(() -> remove(id, emitter));
        emitter.onError(ex -> remove(id, emitter));
        ScheduledFuture<?> heartbeat = heartbeats.scheduleAtFixedRate(() -> {
            if (listeners.getOrDefault(id, new CopyOnWriteArrayList<>()).contains(emitter)) {
                send(emitter, "heartbeat", Map.of("ts", Instant.now()));
            }
        }, 5, 5, TimeUnit.SECONDS);
        emitter.onCompletion(() -> heartbeat.cancel(false));
        emitter.onError(ex -> heartbeat.cancel(false));
        synchronized (listeners) {
            Map<String, Object> current = currentState.get();
            String status = (String) current.get("status");
            if ("COMPLETED".equals(status) || "FAILED".equals(status)) {
                Map<String, Object> payload = "COMPLETED".equals(status)
                        ? Map.of("jobId", id, "status", status, "progressPct", current.get("progressPct"),
                            "resultSummary", current.get("resultSummary") == null ? Map.of() : current.get("resultSummary"))
                        : Map.of("jobId", id, "status", status, "progressPct", current.get("progressPct"),
                            "errorMessage", current.get("errorMessage") == null ? "Task failed" : current.get("errorMessage"));
                send(emitter, status.toLowerCase(java.util.Locale.ROOT), payload);
                emitter.complete();
            } else {
                listeners.computeIfAbsent(id, ignored -> new CopyOnWriteArrayList<>()).add(emitter);
                send(emitter, "progress", Map.of("jobId", id, "status", status,
                        "progressPct", current.get("progressPct"), "message", "Current progress"));
            }
        }
        return emitter;
    }

    private void redisProgress(UUID id, String status, int percent, String message) {
        String key = "atlastransit:job:progress:" + id;
        try {
            redis.opsForHash().putAll(key, Map.of("status", status,
                    "progressPct", Integer.toString(percent), "message", message,
                    "updatedAt", Instant.now().toString()));
            redis.expire(key, Duration.ofHours(1));
        } catch (DataAccessException ex) {
            log.warn("Redis progress update failed for {}", id, ex);
        }
    }

    private void send(SseEmitter emitter, String event, Object payload) {
        try { emitter.send(SseEmitter.event().name(event).data(payload, MediaType.APPLICATION_JSON)); }
        catch (IOException | IllegalStateException ex) { emitter.completeWithError(ex); }
    }

    private void remove(UUID id, SseEmitter emitter) {
        List<SseEmitter> group = listeners.get(id);
        if (group != null) group.remove(emitter);
    }
}
