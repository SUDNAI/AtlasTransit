package com.sunday.ais.job;

import com.sunday.ais.analytics.AnalyticsRecomputeService;
import com.sunday.ais.cache.CacheService;
import com.sunday.ais.common.UtcTime;
import com.sunday.ais.land.LandRecomputeService;
import com.sunday.ais.land.LandTrafficMath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

@Service
public class JobWorker {
    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);
    private final AsyncJobMapper mapper;
    private final JobProgressService progress;
    private final JobFiles files;
    private final JobExportService exports;
    private final AnalyticsRecomputeService analytics;
    private final LandRecomputeService landRecompute;
    private final CacheService cache;

    public JobWorker(AsyncJobMapper mapper, JobProgressService progress, JobFiles files,
                     JobExportService exports, AnalyticsRecomputeService analytics,
                     LandRecomputeService landRecompute, CacheService cache) {
        this.mapper = mapper;
        this.progress = progress;
        this.files = files;
        this.exports = exports;
        this.analytics = analytics;
        this.landRecompute = landRecompute;
        this.cache = cache;
    }

    public void runScan(UUID id, JobService.ScanSpec spec) {
        try {
            progress.update(id, "RUNNING", 10, "Validating scan", null, null, null);
            Map<String, Object> counts = mapper.scanCounts(spec.portCode(),
                    UtcTime.databaseValue(spec.start()), UtcTime.databaseValue(spec.end()),
                    spec.geometryJson(), spec.categories());
            progress.update(id, "RUNNING", 40, "Spatial filter completed", null, null, null);
            List<Map<String, Object>> top = new ArrayList<>();
            for (Map<String, Object> row : mapper.scanTop(spec.portCode(),
                    UtcTime.databaseValue(spec.start()), UtcTime.databaseValue(spec.end()),
                    spec.geometryJson(), spec.categories())) {
                Map<String, Object> vessel = new LinkedHashMap<>();
                vessel.put("mmsi", row.get("mmsi"));
                vessel.put("vesselName", row.get("vessel_name"));
                vessel.put("vesselCategory", row.get("vessel_category"));
                vessel.put("pointCount", row.get("point_count"));
                vessel.put("avgSog", row.get("avg_sog"));
                top.add(vessel);
            }
            progress.update(id, "RUNNING", 70, "Scanning intersecting land corridors & hubs", null, null, null);
            List<Map<String, Object>> landCorridors = new ArrayList<>();
            double corrCiSum = 0.0;
            for (Map<String, Object> row : mapper.scanLandCorridors(spec.portCode(),
                    UtcTime.databaseValue(spec.start()), UtcTime.databaseValue(spec.end()),
                    spec.geometryJson())) {
                double ci = ((Number) row.get("avg_congestion_index")).doubleValue();
                corrCiSum += ci;
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("corridorCode", row.get("corridor_code"));
                item.put("nameZh", row.get("name_zh"));
                item.put("mode", row.get("mode"));
                item.put("avgCongestionIndex", ci);
                item.put("avgSpeedKph", row.get("avg_speed_kph"));
                landCorridors.add(item);
            }
            List<Map<String, Object>> landHubs = new ArrayList<>();
            double maxHubQueue = 0.0;
            for (Map<String, Object> row : mapper.scanLandHubs(spec.portCode(),
                    UtcTime.databaseValue(spec.start()), UtcTime.databaseValue(spec.end()),
                    spec.geometryJson())) {
                double maxQ = ((Number) row.get("max_queue_wait_min")).doubleValue();
                if (maxQ > maxHubQueue) maxHubQueue = maxQ;
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("hubCode", row.get("hub_code"));
                item.put("nameZh", row.get("name_zh"));
                item.put("hubType", row.get("hub_type"));
                item.put("avgQueueWaitMin", row.get("avg_queue_wait_min"));
                item.put("maxQueueWaitMin", maxQ);
                landHubs.add(item);
            }
            Map<String, Object> landImpact = new LinkedHashMap<>();
            landImpact.put("matchedCorridorCount", landCorridors.size());
            landImpact.put("matchedHubCount", landHubs.size());
            landImpact.put("avgCorridorCongestion", landCorridors.isEmpty() ? 0.0
                    : LandTrafficMath.round1(corrCiSum / landCorridors.size()));
            landImpact.put("maxHubQueueMin", LandTrafficMath.round1(maxHubQueue));
            landImpact.put("corridors", landCorridors);
            landImpact.put("hubs", landHubs);

            progress.update(id, "RUNNING", 85, "Aggregation completed", null, null, null);
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("matchedPointCount", counts.get("matched_point_count"));
            summary.put("uniqueVesselCount", counts.get("unique_vessel_count"));
            summary.put("topVessels", top);
            summary.put("landImpact", landImpact);
            summary.put("downloadReady", true);
            Path path = files.writeJson(id, Map.of("jobId", id, "resultSummary", summary));
            progress.update(id, "COMPLETED", 100, "Scan completed", summary, path.toString(), null);
        } catch (Exception ex) { fail(id, ex); }
    }

    public void runExport(UUID id, JobService.ExportSpec spec) {
        try {
            progress.update(id, "RUNNING", 10, "Preparing export", null, null, null);
            progress.update(id, "RUNNING", 40, "Streaming rows", null, null, null);
            JobExportService.Result result = exports.write(id, spec);
            progress.update(id, "RUNNING", 75, "File written", null, null, null);
            Map<String, Object> summary = Map.of("exportedRowCount", result.count(), "downloadReady", true);
            progress.update(id, "COMPLETED", 100, "Export completed", summary,
                    result.file().toString(), null);
        } catch (Exception ex) { fail(id, ex); }
    }

    public void runRecompute(UUID id, JobService.RecomputeSpec spec, BooleanSupplier leaseValid) {
        try {
            progress.update(id, "RUNNING", 10, "Preparing recompute", null, null, null);
            progress.update(id, "RUNNING", 40, "Recomputing port calls", null, null, null);
            AnalyticsRecomputeService.Result result = analytics.recompute(
                    spec.portCode(), spec.first(), spec.last(), leaseValid);
            progress.update(id, "RUNNING", 75, "Clearing analytics cache", null, null, null);
            cache.evictAnalyticsForPort(spec.portCode());
            Map<String, Object> summary = Map.of("recomputedPortCalls", result.recomputedPortCalls(),
                    "recomputedDays", result.recomputedDays());
            progress.update(id, "COMPLETED", 100, "Recompute completed", summary, null, null);
        } catch (Exception ex) { fail(id, ex); }
    }

    public void runLandRecompute(UUID id, JobService.RecomputeSpec spec, BooleanSupplier leaseValid) {
        try {
            progress.update(id, "RUNNING", 10, "Preparing land recompute", null, null, null);
            progress.update(id, "RUNNING", 40, "Recomputing land daily metrics", null, null, null);
            LandRecomputeService.Result result = landRecompute.recompute(
                    spec.portCode(), spec.first(), spec.last(), leaseValid);
            progress.update(id, "RUNNING", 80, "Clearing land and sea-land caches", null, null, null);
            cache.evictLandForPort(spec.portCode());
            Map<String, Object> summary = Map.of(
                    "recomputedDays", result.recomputedDays(),
                    "corridorRowsScanned", result.corridorRowsScanned(),
                    "hubRowsScanned", result.hubRowsScanned());
            progress.update(id, "COMPLETED", 100, "Land recompute completed", summary, null, null);
        } catch (Exception ex) { fail(id, ex); }
    }

    private void fail(UUID id, Exception ex) {
        log.error("Async job {} failed", id, ex);
        String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        Map<String, Object> row = mapper.find(id);
        int completed = row == null ? 0 : ((Number) row.get("progress_pct")).intValue();
        progress.update(id, "FAILED", completed, "Task failed", null, null, message);
    }
}
