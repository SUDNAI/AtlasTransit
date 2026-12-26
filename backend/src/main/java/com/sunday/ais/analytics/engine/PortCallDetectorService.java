package com.sunday.ais.analytics.engine;

import com.sunday.ais.analytics.AnalyticsMapper;
import com.sunday.ais.common.UtcTime;
import org.apache.ibatis.cursor.Cursor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class PortCallDetectorService {
    public record VesselProfile(String category, Float draft) {}
    public record DailyScan(LocalDate date, int active, int anchored, int berthed,
                            Map<String, Integer> typeBreakdown, long points, long calls) {}
    public record DetectedCall(long mmsi, PortCallStateMachine.PortCall call) {}
    public record ScanResult(DailyScan daily, List<DetectedCall> calls) {}

    private final AnalyticsMapper mapper;

    public PortCallDetectorService(AnalyticsMapper mapper) {
        this.mapper = mapper;
    }

    public Map<Long, VesselProfile> profiles() {
        Map<Long, VesselProfile> profiles = new HashMap<>();
        for (Map<String, Object> row : mapper.selectVesselProfiles()) {
            profiles.put(((Number) row.get("mmsi")).longValue(), new VesselProfile(
                    (String) row.get("vessel_category"),
                    row.get("draft") == null ? null : ((Number) row.get("draft")).floatValue()));
        }
        return profiles;
    }

    @Transactional(readOnly = true)
    public ScanResult processDay(String portCode, LocalDate date,
                                Map<Long, PortCallStateMachine> machines,
                                Map<Long, VesselProfile> profiles,
                                Map<LocalDate, Set<Long>> confirmedAnchored,
                                Map<LocalDate, Set<Long>> confirmedBerthed) {
        Set<Long> active = new HashSet<>();
        Map<String, Integer> breakdown = new HashMap<>();
        List<DetectedCall> calls = new ArrayList<>();
        long count = 0;
        try (Cursor<Map<String, Object>> rows = mapper.scanPositions(portCode,
                date.atStartOfDay().atOffset(ZoneOffset.UTC),
                date.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC))) {
            for (Map<String, Object> row : rows) {
                long mmsi = ((Number) row.get("mmsi")).longValue();
                String zone = (String) row.get("zone_type");
                Float sog = row.get("sog") == null ? null : ((Number) row.get("sog")).floatValue();
                if (active.add(mmsi)) {
                    VesselProfile profile = profiles.get(mmsi);
                    String category = profile == null || profile.category() == null
                            ? "OTHER" : profile.category();
                    breakdown.merge(category, 1, Integer::sum);
                }
                PortCallStateMachine machine = machines.computeIfAbsent(mmsi,
                        ignored -> new PortCallStateMachine());
                for (PortCallStateMachine.PortCall call : machine.accept(new PortCallStateMachine.Point(
                        UtcTime.fromDatabase(row.get("base_date_time")), zone, sog))) {
                    calls.add(new DetectedCall(mmsi, call));
                }
                recordStays(machine, mmsi, confirmedAnchored, confirmedBerthed);
                count++;
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Could not close AIS cursor", ex);
        }
        return new ScanResult(new DailyScan(date, active.size(), 0, 0,
                Map.copyOf(breakdown), count, calls.size()), List.copyOf(calls));
    }

    public List<DetectedCall> finish(Map<Long, PortCallStateMachine> machines,
                       Map<LocalDate, Set<Long>> confirmedAnchored,
                       Map<LocalDate, Set<Long>> confirmedBerthed) {
        List<DetectedCall> calls = new ArrayList<>();
        for (Map.Entry<Long, PortCallStateMachine> entry : machines.entrySet()) {
            for (PortCallStateMachine.PortCall call : entry.getValue().finish()) {
                calls.add(new DetectedCall(entry.getKey(), call));
            }
            recordStays(entry.getValue(), entry.getKey(), confirmedAnchored, confirmedBerthed);
        }
        machines.clear();
        return calls;
    }

    private void recordStays(PortCallStateMachine machine, long mmsi,
                             Map<LocalDate, Set<Long>> anchored,
                             Map<LocalDate, Set<Long>> berthed) {
        for (PortCallStateMachine.ConfirmedStay stay : machine.drainConfirmedStays()) {
            Map<LocalDate, Set<Long>> target = "ANCHORED".equals(stay.kind()) ? anchored : berthed;
            LocalDate end = stay.end().atZone(ZoneOffset.UTC).toLocalDate();
            for (LocalDate day = stay.start().atZone(ZoneOffset.UTC).toLocalDate();
                 !day.isAfter(end); day = day.plusDays(1)) {
                target.computeIfAbsent(day, ignored -> new HashSet<>()).add(mmsi);
            }
        }
    }

}
