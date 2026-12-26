package com.sunday.ais.analytics;

import com.sunday.ais.analytics.engine.PortCallDetectorService.DailyScan;
import com.sunday.ais.analytics.engine.PortCallDetectorService.DetectedCall;
import com.sunday.ais.analytics.engine.PortCallDetectorService.VesselProfile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

@Service
public class AnalyticsRecomputeWriter {
    private final AnalyticsMapper mapper;
    private final PortDailyMetricsService metrics;

    public AnalyticsRecomputeWriter(AnalyticsMapper mapper, PortDailyMetricsService metrics) {
        this.mapper = mapper;
        this.metrics = metrics;
    }

    @Transactional
    public void replace(String portCode, LocalDate first, LocalDate last,
                        List<DetectedCall> calls, Map<Long, VesselProfile> profiles,
                        List<DailyScan> scans, Map<LocalDate, Set<Long>> anchored,
                        Map<LocalDate, Set<Long>> berthed, BooleanSupplier leaseValid) {
        AnalyticsRecomputeService.checkLease(leaseValid);
        mapper.deleteOverlappingPortCalls(portCode,
                first.atStartOfDay().atOffset(ZoneOffset.UTC),
                last.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC));
        for (DetectedCall detected : calls) {
            VesselProfile profile = profiles.get(detected.mmsi());
            mapper.upsertPortCall(portCode, detected.mmsi(),
                    profile == null || profile.category() == null ? "OTHER" : profile.category(),
                    detected.call(), profile == null ? null : profile.draft());
        }
        for (DailyScan scan : scans) {
            AnalyticsRecomputeService.checkLease(leaseValid);
            metrics.recompute(portCode, new DailyScan(scan.date(), scan.active(),
                    anchored.getOrDefault(scan.date(), Set.of()).size(),
                    berthed.getOrDefault(scan.date(), Set.of()).size(),
                    scan.typeBreakdown(), scan.points(), scan.calls()));
        }
        AnalyticsRecomputeService.checkLease(leaseValid);
    }
}
