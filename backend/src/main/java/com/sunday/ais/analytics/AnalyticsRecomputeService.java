package com.sunday.ais.analytics;

import com.sunday.ais.analytics.engine.PortCallDetectorService;
import com.sunday.ais.analytics.engine.PortCallDetectorService.DailyScan;
import com.sunday.ais.analytics.engine.PortCallDetectorService.DetectedCall;
import com.sunday.ais.analytics.engine.PortCallStateMachine;
import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import com.sunday.ais.common.UtcTime;
import com.sunday.ais.port.PortService;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

@Service
public class AnalyticsRecomputeService {
    private final PortService ports;
    private final AnalyticsMapper mapper;
    private final PortCallDetectorService detector;
    private final AnalyticsRecomputeWriter writer;

    public AnalyticsRecomputeService(PortService ports, AnalyticsMapper mapper,
                                     PortCallDetectorService detector, AnalyticsRecomputeWriter writer) {
        this.ports = ports;
        this.mapper = mapper;
        this.detector = detector;
        this.writer = writer;
    }

    public Result recompute(String portCode, LocalDate first, LocalDate last) {
        return recompute(portCode, first, last, () -> true);
    }

    public Result recompute(String portCode, LocalDate first, LocalDate last, BooleanSupplier leaseValid) {
        ports.requirePort(portCode);
        if (first == null || last == null || last.isBefore(first))
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid recompute date range");
        if (leaseValid == null) throw new IllegalArgumentException("leaseValid is required");
        Map<String, Object> range = mapper.selectPositionRange(portCode);
        if (range == null || range.get("first_time") == null || range.get("last_time") == null)
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "No AIS positions for port");
        LocalDate dataFirst = UtcTime.fromDatabase(range.get("first_time")).atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate dataLast = UtcTime.fromDatabase(range.get("last_time")).atZone(ZoneOffset.UTC).toLocalDate();
        if (first.isBefore(dataFirst) || last.isAfter(dataLast))
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Recompute range is outside loaded AIS dates");

        Instant start = first.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant end = last.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        var profiles = detector.profiles();
        Map<Long, PortCallStateMachine> machines = new HashMap<>();
        Map<LocalDate, Set<Long>> anchored = new HashMap<>();
        Map<LocalDate, Set<Long>> berthed = new HashMap<>();
        List<DailyScan> scans = new ArrayList<>();
        List<DetectedCall> selectedCalls = new ArrayList<>();
        long points = 0;
        for (LocalDate day = dataFirst; !day.isAfter(dataLast); day = day.plusDays(1)) {
            checkLease(leaseValid);
            var result = detector.processDay(portCode, day, machines, profiles, anchored, berthed);
            if (!day.isBefore(first) && !day.isAfter(last)) {
                scans.add(result.daily());
                points += result.daily().points();
            }
            addOverlapping(selectedCalls, result.calls(), start, end);
        }
        addOverlapping(selectedCalls, detector.finish(machines, anchored, berthed), start, end);
        checkLease(leaseValid);
        writer.replace(portCode, first, last, selectedCalls, profiles, scans,
                anchored, berthed, leaseValid);
        return new Result(selectedCalls.size(), scans.size(), points);
    }

    private static void addOverlapping(List<DetectedCall> selected, List<DetectedCall> candidates,
                                       Instant start, Instant end) {
        for (DetectedCall candidate : candidates) {
            var call = candidate.call();
            if (call.enteredAt().isBefore(end) && !call.exitedAt().isBefore(start))
                selected.add(candidate);
        }
    }

    static void checkLease(BooleanSupplier leaseValid) {
        if (!leaseValid.getAsBoolean()) throw new IllegalStateException("Recompute lock was lost");
    }

    public record Result(long recomputedPortCalls, int recomputedDays, long scannedPoints) {}
}
