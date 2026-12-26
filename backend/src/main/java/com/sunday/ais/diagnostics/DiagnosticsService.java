package com.sunday.ais.diagnostics;

import com.sunday.ais.cache.CacheService;
import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import com.sunday.ais.common.UtcTime;
import com.sunday.ais.land.LandTrafficMath;
import com.sunday.ais.port.PortService;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class DiagnosticsService {
    private static final Set<String> VALID_TARGET_TYPES = Set.of("CORRIDOR", "HUB");

    private final DiagnosticsMapper mapper;
    private final PortService portService;
    private final CacheService cache;

    public DiagnosticsService(DiagnosticsMapper mapper, PortService portService, CacheService cache) {
        this.mapper = mapper;
        this.portService = portService;
        this.cache = cache;
    }

    public Map<String, Object> causal(String portCode, String startDateText, String endDateText) {
        portService.requirePort(portCode);
        LocalDate[] window = parseDateWindow(startDateText, endDateText);
        String key = "atlastransit:cache:diag:causal:" + portCode + ":" + window[0] + ":" + window[1];
        return cache.getOrLoad(key, 1800, 300,
                () -> loadCausal(portCode, window[0], window[1]),
                value -> ((Number) value.get("sampleDays")).intValue() == 0,
                () -> Map.of(
                        "portCode", portCode,
                        "startDate", window[0].toString(),
                        "endDate", window[1].toString(),
                        "sampleDays", 0,
                        "nodes", List.of(),
                        "edges", List.of(),
                        "attribution", List.of(),
                        "peakEpisodes", List.of(),
                        "summary", Map.of()));
    }

    private Map<String, Object> loadCausal(String portCode, LocalDate start, LocalDate end) {
        List<Map<String, Object>> rows = mapper.selectCausalDailySeries(portCode, start, end);
        List<Double> arrivals = new ArrayList<>();
        List<Double> anchored = new ArrayList<>();
        List<Double> anchorWait = new ArrayList<>();
        List<Double> berthed = new ArrayList<>();
        List<Double> gateQueue = new ArrayList<>();
        List<Double> corridorCi = new ArrayList<>();
        List<Double> seaCi = new ArrayList<>();

        for (Map<String, Object> r : rows) {
            arrivals.add(num(r.get("arrivals")));
            anchored.add(num(r.get("anchored_vessels")));
            anchorWait.add(num(r.get("avg_anchorage_wait_min")));
            berthed.add(num(r.get("berthed_vessels")));
            gateQueue.add(num(r.get("avg_gate_queue_min")));
            corridorCi.add(num(r.get("land_congestion_index")));
            seaCi.add(num(r.get("sea_congestion_index")));
        }

        List<Map<String, Object>> edges = List.of(
                DiagnosticsMath.grangerCausalEdge("ARRIVALS", "ANCHORAGE", "到港波峰", "锚地排队", arrivals, anchorWait, 3),
                DiagnosticsMath.grangerCausalEdge("ANCHORAGE", "BERTH", "锚地积压", "靠泊作业", anchored, berthed, 3),
                DiagnosticsMath.grangerCausalEdge("BERTH", "GATE", "靠泊作业", "闸口排队", berthed, gateQueue, 4),
                DiagnosticsMath.grangerCausalEdge("GATE", "CORRIDOR", "闸口排队", "干线走廊", gateQueue, corridorCi, 3)
        );
        Map<String, Object> seaToLand = DiagnosticsMath.grangerCausalEdge(
                "SEA", "LAND", "海上综合拥堵", "陆路综合拥堵", seaCi, corridorCi, 5);
        Map<String, Object> reverseCheck = DiagnosticsMath.grangerCausalEdge(
                "LAND", "SEA", "陆路综合拥堵", "海上综合拥堵", corridorCi, seaCi, 5);

        List<Map<String, Object>> nodes = List.of(
                node("ARRIVALS", "到港波峰", "日均到港", avg(arrivals), "艘/日", 0),
                node("ANCHORAGE", "锚地排队", "平均等泊", avg(anchorWait), "min", 1),
                node("BERTH", "靠泊作业", "日均在泊", avg(berthed), "艘", 2),
                node("GATE", "闸口排队", "闸口均等", avg(gateQueue), "min", 3),
                node("CORRIDOR", "干线走廊", "陆路拥堵", avg(corridorCi), "分", 4)
        );

        double wArr = Math.max(0.12, Math.abs(num(edges.get(0).get("correlation"))) + num(edges.get(0).get("grangerLiftR2")));
        double wAnc = Math.max(0.15, Math.abs(num(edges.get(1).get("correlation"))) + num(edges.get(1).get("grangerLiftR2")));
        double wGate = Math.max(0.18, Math.abs(num(edges.get(2).get("correlation"))) + num(edges.get(2).get("grangerLiftR2")));
        double wCorr = Math.max(0.15, Math.abs(num(edges.get(3).get("correlation"))) + num(edges.get(3).get("grangerLiftR2")));

        List<Map<String, Object>> attribution = DiagnosticsMath.attributionShares(List.of(
                driver("ARRIVALS", "集中到港脉冲", "海上输入", wArr, "到港艘次集中到达后推升锚地等待时长"),
                driver("ANCHORAGE", "锚地—泊位衔接", "海上缓冲", wAnc, "锚地积压船舶向靠泊区波峰传导"),
                driver("GATE", "闸口提箱瓶颈", "海陆接口", wGate, "靠泊卸船波峰叠合集卡到闸引发排队"),
                driver("CORRIDOR", "外围干线拥堵", "陆路疏运", wCorr, "闸口放行洪峰向高速/铁路走廊扩散")
        ));
        attribution.sort((a, b) -> Double.compare(num(b.get("contributionPct")), num(a.get("contributionPct"))));

        // Top 4 sea-land peak propagation episodes with 3h replay deep-link window
        List<Map<String, Object>> peakEpisodes = new ArrayList<>();
        rows.stream()
                .sorted(Comparator.comparingDouble((Map<String, Object> r) ->
                        num(r.get("sea_congestion_index")) * 0.52 + num(r.get("land_congestion_index")) * 0.48).reversed())
                .limit(4)
                .forEach(r -> {
                    String dateStr = dateStr(r.get("metric_date"));
                    double sCi = num(r.get("sea_congestion_index"));
                    double lCi = num(r.get("land_congestion_index"));
                    double gQ = num(r.get("avg_gate_queue_min"));
                    Map<String, Object> ep = new LinkedHashMap<>();
                    ep.put("date", dateStr);
                    ep.put("replayStart", dateStr + "T12:00:00Z");
                    ep.put("replayEnd", dateStr + "T15:00:00Z");
                    ep.put("seaCongestionIndex", LandTrafficMath.round1(sCi));
                    ep.put("landCongestionIndex", LandTrafficMath.round1(lCi));
                    ep.put("avgGateQueueMin", LandTrafficMath.round1(gQ));
                    ep.put("arrivals", ((Number) r.get("arrivals")).intValue());
                    ep.put("reason", buildPeakReason(sCi, lCi, gQ));
                    peakEpisodes.add(ep);
                });

        Map<String, Object> primaryDriver = attribution.get(0);
        boolean reverseSignificant = !"WEAK".equals(reverseCheck.get("strength"))
                && num(reverseCheck.get("grangerLiftR2")) >= num(seaToLand.get("grangerLiftR2")) * 0.85;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("primaryDriverId", primaryDriver.get("stageId"));
        summary.put("primaryDriverLabel", primaryDriver.get("label"));
        summary.put("primaryDriverPct", primaryDriver.get("contributionPct"));
        summary.put("seaToLand", seaToLand);
        summary.put("reverseFeedback", reverseCheck);
        summary.put("reverseSignificant", reverseSignificant);
        summary.put("headline", "主导传导环节为「" + primaryDriver.get("label") + "」（贡献 "
                + primaryDriver.get("contributionPct") + "%），海→陆最佳滞后 +"
                + seaToLand.get("bestLagDays") + " 天（r = " + seaToLand.get("correlation")
                + "，ΔR² = " + seaToLand.get("grangerLiftR2") + "）。");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("portCode", portCode);
        result.put("startDate", start.toString());
        result.put("endDate", end.toString());
        result.put("sampleDays", rows.size());
        result.put("nodes", nodes);
        result.put("edges", edges);
        result.put("attribution", attribution);
        result.put("peakEpisodes", peakEpisodes);
        result.put("summary", summary);
        return result;
    }

    public Map<String, Object> bottlenecks(String portCode, String startDateText, String endDateText) {
        portService.requirePort(portCode);
        LocalDate[] window = parseDateWindow(startDateText, endDateText);
        String key = "atlastransit:cache:diag:bottlenecks:" + portCode + ":" + window[0] + ":" + window[1];
        return cache.getOrLoad(key, 1800, 300,
                () -> loadBottlenecks(portCode, window[0], window[1]),
                value -> ((List<?>) value.get("corridors")).isEmpty() && ((List<?>) value.get("hubs")).isEmpty(),
                () -> Map.of(
                        "portCode", portCode,
                        "startDate", window[0].toString(),
                        "endDate", window[1].toString(),
                        "funnel", List.of(),
                        "weeklyHeatmap", List.of(),
                        "corridors", List.of(),
                        "hubs", List.of(),
                        "longStayVessels", List.of(),
                        "constraintSummary", Map.of()));
    }

    private Map<String, Object> loadBottlenecks(String portCode, LocalDate start, LocalDate end) {
        OffsetDateTime dbStart = start.atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime dbEnd = end.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);

        List<Map<String, Object>> dailyRows = mapper.selectCausalDailySeries(portCode, start, end);
        List<Map<String, Object>> heatRows = mapper.selectWeeklyHourlyHeatmap(portCode, dbStart, dbEnd);
        List<Map<String, Object>> corrRows = mapper.selectCorridorSaturation(portCode, dbStart, dbEnd);
        List<Map<String, Object>> hubRows = mapper.selectHubSaturation(portCode, dbStart, dbEnd);
        List<Map<String, Object>> longStayRows = mapper.selectLongStayPortCalls(portCode, dbStart, dbEnd, 10);

        double avgAnchorWait = dailyRows.stream().mapToDouble(r -> num(r.get("avg_anchorage_wait_min"))).average().orElse(0);
        double avgSeaCi = dailyRows.stream().mapToDouble(r -> num(r.get("sea_congestion_index"))).average().orElse(0);
        double avgBerthStay = dailyRows.stream().mapToDouble(r -> num(r.get("avg_berth_stay_min"))).average().orElse(0);
        double avgGateQueue = hubRows.stream().mapToDouble(r -> num(r.get("avg_queue_wait_min"))).average().orElse(0);
        double avgHubUtil = hubRows.stream().mapToDouble(r -> num(r.get("avg_utilization_pct"))).average().orElse(0);
        double avgCorrCi = corrRows.stream().mapToDouble(r -> num(r.get("avg_congestion_index"))).average().orElse(0);
        double railShare = dailyRows.stream().mapToDouble(r -> num(r.get("rail_mode_share_pct"))).average().orElse(25);

        List<Map<String, Object>> funnel = new ArrayList<>();
        funnel.add(funnelStage("ANCHORAGE", "锚地待泊", avgSeaCi, LandTrafficMath.round1(avgAnchorWait), "min",
                Math.min(100.0, LandTrafficMath.round1(avgAnchorWait / 2.4)), "进港等待缓冲区"));
        funnel.add(funnelStage("BERTH", "泊位作业", Math.min(100.0, avgBerthStay / 14.0), LandTrafficMath.round1(avgBerthStay / 60.0), "h",
                Math.min(100.0, LandTrafficMath.round1(avgBerthStay / 18.0)), "码头装卸核心区"));
        funnel.add(funnelStage("GATE", "闸口 / 场站", Math.min(100.0, avgHubUtil), LandTrafficMath.round1(avgGateQueue), "min",
                LandTrafficMath.round1(avgHubUtil), "海陆集疏运咽喉"));
        funnel.add(funnelStage("CORRIDOR", "外围干线", avgCorrCi, LandTrafficMath.round1(avgCorrCi), "分",
                Math.min(100.0, LandTrafficMath.round1(avgCorrCi * 1.15)), "高速与铁路外输走廊"));

        Map<String, Object> primaryConstraint = funnel.stream()
                .max(Comparator.comparingDouble(f -> num(f.get("pressureScore"))))
                .orElse(funnel.get(0));
        primaryConstraint.put("isPrimaryConstraint", true);

        List<List<Object>> weeklyHeatmap = new ArrayList<>(heatRows.size());
        for (Map<String, Object> h : heatRows) {
            weeklyHeatmap.add(List.of(
                    ((Number) h.get("day_idx")).intValue(),
                    ((Number) h.get("hour_of_day")).intValue(),
                    LandTrafficMath.round1(num(h.get("avg_congestion")))
            ));
        }

        List<Map<String, Object>> corridors = new ArrayList<>();
        for (Map<String, Object> c : corrRows) {
            int totalH = ((Number) c.get("total_hours")).intValue();
            int satH = ((Number) c.get("saturated_hours")).intValue();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("corridorCode", c.get("corridor_code"));
            item.put("nameZh", c.get("name_zh"));
            item.put("mode", c.get("mode"));
            item.put("roadRef", c.get("road_ref"));
            item.put("avgSpeedKph", LandTrafficMath.round1(num(c.get("avg_speed_kph"))));
            item.put("freeFlowSpeedKph", LandTrafficMath.round1(num(c.get("free_flow_speed_kph"))));
            item.put("avgVolumeVehPerHr", ((Number) c.get("avg_volume_veh_per_hr")).intValue());
            item.put("capacityVehPerHr", ((Number) c.get("capacity_veh_per_hr")).intValue());
            item.put("avgCongestionIndex", LandTrafficMath.round1(num(c.get("avg_congestion_index"))));
            item.put("peakCongestionIndex", LandTrafficMath.round1(num(c.get("peak_congestion_index"))));
            item.put("saturatedHours", satH);
            item.put("saturationPct", totalH > 0 ? LandTrafficMath.round1((satH * 100.0) / totalH) : 0.0);
            item.put("status", LandTrafficMath.trafficStatus(num(c.get("avg_congestion_index"))));
            corridors.add(item);
        }

        List<Map<String, Object>> hubs = new ArrayList<>();
        for (Map<String, Object> h : hubRows) {
            int totalH = ((Number) h.get("total_hours")).intValue();
            int satH = ((Number) h.get("saturated_hours")).intValue();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("hubCode", h.get("hub_code"));
            item.put("nameZh", h.get("name_zh"));
            item.put("hubType", h.get("hub_type"));
            item.put("mode", h.get("mode"));
            item.put("avgQueueWaitMin", LandTrafficMath.round1(num(h.get("avg_queue_wait_min"))));
            item.put("peakQueueWaitMin", LandTrafficMath.round1(num(h.get("peak_queue_wait_min"))));
            item.put("avgThroughputTeuPerHr", ((Number) h.get("avg_throughput_teu_per_hr")).intValue());
            item.put("capacityTeuPerHr", ((Number) h.get("capacity_teu_per_hr")).intValue());
            item.put("avgUtilizationPct", LandTrafficMath.round1(num(h.get("avg_utilization_pct"))));
            item.put("avgCongestionIndex", LandTrafficMath.round1(num(h.get("avg_congestion_index"))));
            item.put("saturatedHours", satH);
            item.put("saturationPct", totalH > 0 ? LandTrafficMath.round1((satH * 100.0) / totalH) : 0.0);
            item.put("status", LandTrafficMath.trafficStatus(num(h.get("avg_congestion_index"))));
            hubs.add(item);
        }

        List<Map<String, Object>> longStayVessels = new ArrayList<>();
        for (Map<String, Object> v : longStayRows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", v.get("id"));
            item.put("mmsi", ((Number) v.get("mmsi")).longValue());
            item.put("vesselName", v.get("vessel_name"));
            item.put("vesselCategory", v.get("vessel_category"));
            item.put("enteredAt", UtcTime.fromDatabase(v.get("entered_at")));
            item.put("exitedAt", UtcTime.fromDatabase(v.get("exited_at")));
            item.put("anchorageWaitMin", LandTrafficMath.round1(num(v.get("anchorage_wait_min"))));
            item.put("berthStayMin", LandTrafficMath.round1(num(v.get("berth_stay_min"))));
            item.put("totalStayMin", LandTrafficMath.round1(num(v.get("total_stay_min"))));
            item.put("stayType", v.get("stay_type"));
            longStayVessels.add(item);
        }

        double reliefPct = LandTrafficMath.round1(Math.min(28.0, 9.5 + (100.0 - railShare) * 0.14));
        Map<String, Object> constraintSummary = new LinkedHashMap<>();
        constraintSummary.put("primaryStageId", primaryConstraint.get("stageId"));
        constraintSummary.put("primaryStageLabel", primaryConstraint.get("label"));
        constraintSummary.put("pressureScore", primaryConstraint.get("pressureScore"));
        constraintSummary.put("railModeSharePct", LandTrafficMath.round1(railShare));
        constraintSummary.put("shiftReliefPct", reliefPct);
        constraintSummary.put("recommendation", "依据约束理论（TOC），全链路首要卡点位于「" + primaryConstraint.get("label")
                + "」。若将 15% 公路集卡负荷转由铁路夜班班列分担，预计可缓解约 " + reliefPct + "% 闸口与干线峰值压力。");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("portCode", portCode);
        result.put("startDate", start.toString());
        result.put("endDate", end.toString());
        result.put("funnel", funnel);
        result.put("weeklyHeatmap", weeklyHeatmap);
        result.put("corridors", corridors);
        result.put("hubs", hubs);
        result.put("longStayVessels", longStayVessels);
        result.put("constraintSummary", constraintSummary);
        return result;
    }

    public Map<String, Object> incidents(String portCode, String startDateText, String endDateText) {
        portService.requirePort(portCode);
        LocalDate[] window = parseDateWindow(startDateText, endDateText);
        String key = "atlastransit:cache:diag:incidents:" + portCode + ":" + window[0] + ":" + window[1];
        return cache.getOrLoad(key, 900, 120,
                () -> loadIncidents(portCode, window[0], window[1]),
                value -> false,
                () -> Map.of(
                        "portCode", portCode,
                        "startDate", window[0].toString(),
                        "endDate", window[1].toString(),
                        "counts", Map.of("total", 0, "LAND_SPEED_DROP", 0, "GATE_DEGRADATION", 0, "MARITIME_ANOMALY", 0),
                        "incidents", List.of()));
    }

    private Map<String, Object> loadIncidents(String portCode, LocalDate start, LocalDate end) {
        OffsetDateTime dbStart = start.atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime dbEnd = end.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);

        List<Map<String, Object>> detected = new ArrayList<>();

        // 1. Corridor speed-drop anomalies (grouped per corridor)
        Map<String, List<DiagnosticsMath.TimePoint>> corrSeries = new LinkedHashMap<>();
        Map<String, Map<String, String>> corrMeta = new LinkedHashMap<>();
        for (Map<String, Object> row : mapper.selectCorridorHourlySeries(portCode, dbStart, dbEnd)) {
            String code = (String) row.get("corridor_code");
            corrMeta.computeIfAbsent(code, k -> Map.of(
                    "nameZh", String.valueOf(row.get("name_zh")),
                    "mode", String.valueOf(row.get("mode"))));
            corrSeries.computeIfAbsent(code, k -> new ArrayList<>()).add(new DiagnosticsMath.TimePoint(
                    UtcTime.fromDatabase(row.get("bucket_hour")),
                    num(row.get("avg_speed_kph")),
                    num(row.get("congestion_index"))));
        }
        for (var entry : corrSeries.entrySet()) {
            String code = entry.getKey();
            var meta = corrMeta.get(code);
            List<DiagnosticsMath.AnomalyEpisode> eps = DiagnosticsMath.detectAnomalyEpisodes(
                    entry.getValue(), 2.3, true, 22.0, 9.0);
            for (var ep : eps.stream().limit(3).toList()) {
                Map<String, Object> inc = new LinkedHashMap<>();
                inc.put("id", "CORR-" + code + "-" + ep.startTime().substring(0, 13));
                inc.put("type", "LAND_SPEED_DROP");
                inc.put("typeLabel", "路阻突降");
                inc.put("facilityKind", "CORRIDOR");
                inc.put("facilityCode", code);
                inc.put("facilityName", meta.get("nameZh"));
                inc.put("startTime", ep.startTime());
                inc.put("endTime", ep.endTime());
                inc.put("replayStart", ep.startTime());
                inc.put("replayEnd", clampReplayEnd(ep.startTime(), ep.endTime()));
                inc.put("durationHours", ep.durationHours());
                inc.put("severity", ep.severity());
                inc.put("confidencePct", ep.confidencePct());
                inc.put("metricLabel", "均速跌至 " + ep.peakValue() + " km/h（基线 " + ep.baselineValue() + " km/h）");
                inc.put("deviationPct", ep.deviationPct());
                inc.put("clue", ("RAIL".equals(meta.get("mode")) ? "疑为编组线作业受阻或道口限速，" : "疑为事故占道或集卡集中出港波峰，")
                        + "较常规时段降速 " + Math.abs(ep.deviationPct()) + "%。");
                detected.add(inc);
            }
        }

        // 2. Hub/gate queue degradation spikes
        Map<String, List<DiagnosticsMath.TimePoint>> hubSeries = new LinkedHashMap<>();
        Map<String, Map<String, String>> hubMeta = new LinkedHashMap<>();
        for (Map<String, Object> row : mapper.selectHubHourlySeries(portCode, dbStart, dbEnd)) {
            String code = (String) row.get("hub_code");
            hubMeta.computeIfAbsent(code, k -> Map.of(
                    "nameZh", String.valueOf(row.get("name_zh")),
                    "hubType", String.valueOf(row.get("hub_type"))));
            hubSeries.computeIfAbsent(code, k -> new ArrayList<>()).add(new DiagnosticsMath.TimePoint(
                    UtcTime.fromDatabase(row.get("bucket_hour")),
                    num(row.get("queue_wait_min")),
                    num(row.get("utilization_pct"))));
        }
        for (var entry : hubSeries.entrySet()) {
            String code = entry.getKey();
            var meta = hubMeta.get(code);
            List<DiagnosticsMath.AnomalyEpisode> eps = DiagnosticsMath.detectAnomalyEpisodes(
                    entry.getValue(), 2.3, false, 30.0, 6.0);
            for (var ep : eps.stream().limit(3).toList()) {
                Map<String, Object> inc = new LinkedHashMap<>();
                inc.put("id", "HUB-" + code + "-" + ep.startTime().substring(0, 13));
                inc.put("type", "GATE_DEGRADATION");
                inc.put("typeLabel", "闸口/场站退化");
                inc.put("facilityKind", "HUB");
                inc.put("facilityCode", code);
                inc.put("facilityName", meta.get("nameZh"));
                inc.put("startTime", ep.startTime());
                inc.put("endTime", ep.endTime());
                inc.put("replayStart", ep.startTime());
                inc.put("replayEnd", clampReplayEnd(ep.startTime(), ep.endTime()));
                inc.put("durationHours", ep.durationHours());
                inc.put("severity", ep.severity());
                inc.put("confidencePct", ep.confidencePct());
                inc.put("metricLabel", "排队飙升至 " + ep.peakValue() + " min（基线 " + ep.baselineValue() + " min）");
                inc.put("deviationPct", ep.deviationPct());
                inc.put("clue", "疑为查验/吊装通道能力骤降或集中还提箱，排队较基线拉长 " + ep.deviationPct() + "%。");
                detected.add(inc);
            }
        }

        // 3. Maritime daily congestion / anchorage wait anomalies
        List<DiagnosticsMath.TimePoint> seaPts = new ArrayList<>();
        for (Map<String, Object> r : mapper.selectCausalDailySeries(portCode, start, end)) {
            String dStr = dateStr(r.get("metric_date"));
            seaPts.add(new DiagnosticsMath.TimePoint(
                    Instant.parse(dStr + "T12:00:00Z"),
                    num(r.get("sea_congestion_index")),
                    num(r.get("avg_anchorage_wait_min"))));
        }
        for (var ep : DiagnosticsMath.detectAnomalyEpisodes(seaPts, 1.75, false, 18.0, 5.0).stream().limit(4).toList()) {
            String dStart = ep.startTime().substring(0, 10);
            Map<String, Object> inc = new LinkedHashMap<>();
            inc.put("id", "SEA-" + portCode + "-" + dStart);
            inc.put("type", "MARITIME_ANOMALY");
            inc.put("typeLabel", "海上异常脉冲");
            inc.put("facilityKind", "PORT");
            inc.put("facilityCode", portCode);
            inc.put("facilityName", portCode + " 港区锚地与航道");
            inc.put("startTime", dStart + "T12:00:00Z");
            inc.put("endTime", dStart + "T15:00:00Z");
            inc.put("replayStart", dStart + "T12:00:00Z");
            inc.put("replayEnd", dStart + "T15:00:00Z");
            inc.put("durationHours", Math.max(3.0, ep.durationHours()));
            inc.put("severity", ep.severity());
            inc.put("confidencePct", ep.confidencePct());
            inc.put("metricLabel", "海运拥堵冲至 " + ep.peakValue() + " 分（基线 " + ep.baselineValue() + " 分）");
            inc.put("deviationPct", ep.deviationPct());
            inc.put("clue", "疑为船舶集中抵港、气象降速或泊位周转受限，触发锚地高密度待泊。");
            detected.add(inc);
        }

        detected.sort(Comparator
                .comparingInt((Map<String, Object> m) -> severityRank(String.valueOf(m.get("severity")))).reversed()
                .thenComparingInt(m -> ((Number) m.get("confidencePct")).intValue()).reversed()
                .thenComparing(m -> String.valueOf(m.get("startTime")), Comparator.reverseOrder()));

        List<Map<String, Object>> top = detected.stream().limit(18).toList();
        int speedCount = (int) top.stream().filter(m -> "LAND_SPEED_DROP".equals(m.get("type"))).count();
        int gateCount = (int) top.stream().filter(m -> "GATE_DEGRADATION".equals(m.get("type"))).count();
        int seaCount = (int) top.stream().filter(m -> "MARITIME_ANOMALY".equals(m.get("type"))).count();

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("total", top.size());
        counts.put("LAND_SPEED_DROP", speedCount);
        counts.put("GATE_DEGRADATION", gateCount);
        counts.put("MARITIME_ANOMALY", seaCount);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("portCode", portCode);
        result.put("startDate", start.toString());
        result.put("endDate", end.toString());
        result.put("counts", counts);
        result.put("incidents", top);
        return result;
    }

    public Map<String, Object> simulateFault(FaultSimulationRequest req) {
        if (req == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Request body is required");
        }
        String portCode = req.portCode() == null ? "" : req.portCode().trim().toUpperCase();
        portService.requirePort(portCode);
        String targetType = req.targetType() == null ? "" : req.targetType().trim().toUpperCase();
        if (!VALID_TARGET_TYPES.contains(targetType)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "targetType must be CORRIDOR or HUB");
        }
        String targetCode = req.targetCode() == null ? "" : req.targetCode().trim();
        if (targetCode.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "targetCode is required");
        }
        int dropPct = req.capacityDropPct() == null ? 60 : req.capacityDropPct();
        if (dropPct < 10 || dropPct > 100) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "capacityDropPct must be between 10 and 100");
        }
        int durationHours = req.durationHours() == null ? 6 : req.durationHours();
        if (durationHours < 1 || durationHours > 48) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "durationHours must be between 1 and 48");
        }

        LocalDate[] window = (req.startDate() != null && req.endDate() != null)
                ? parseDateWindow(req.startDate(), req.endDate())
                : new LocalDate[]{LocalDate.of(2024, 7, 1), LocalDate.of(2024, 7, 31)};
        OffsetDateTime dbStart = window[0].atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime dbEnd = window[1].plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);

        List<DiagnosticsMath.CorridorBaseline> corridors = mapper.selectPortBaselineCorridors(portCode, dbStart, dbEnd)
                .stream()
                .map(r -> new DiagnosticsMath.CorridorBaseline(
                        String.valueOf(r.get("corridor_code")),
                        String.valueOf(r.get("name_zh")),
                        String.valueOf(r.get("mode")),
                        r.get("road_ref") == null ? null : String.valueOf(r.get("road_ref")),
                        num(r.get("free_flow_speed_kph")),
                        ((Number) r.get("capacity_veh_per_hr")).intValue(),
                        num(r.get("avg_speed_kph")),
                        ((Number) r.get("avg_volume_veh_per_hr")).intValue(),
                        num(r.get("avg_congestion_index"))))
                .toList();

        List<DiagnosticsMath.HubBaseline> hubs = mapper.selectPortBaselineHubs(portCode, dbStart, dbEnd)
                .stream()
                .map(r -> new DiagnosticsMath.HubBaseline(
                        String.valueOf(r.get("hub_code")),
                        String.valueOf(r.get("name_zh")),
                        String.valueOf(r.get("hub_type")),
                        String.valueOf(r.get("mode")),
                        ((Number) r.get("capacity_teu_per_hr")).intValue(),
                        num(r.get("avg_queue_wait_min")),
                        ((Number) r.get("avg_throughput_teu_per_hr")).intValue(),
                        num(r.get("avg_utilization_pct")),
                        num(r.get("avg_congestion_index"))))
                .toList();

        try {
            return DiagnosticsMath.simulateFault(portCode, targetType, targetCode, dropPct, durationHours, corridors, hubs);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.NOT_FOUND, ex.getMessage());
        }
    }

    public record FaultSimulationRequest(
            String portCode,
            String targetType,
            String targetCode,
            Integer capacityDropPct,
            Integer durationHours,
            String startDate,
            String endDate
    ) {}

    private static Map<String, Object> node(String id, String label, String metricLabel, double value, String unit, int stage) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("label", label);
        m.put("metricLabel", metricLabel);
        m.put("avgValue", LandTrafficMath.round1(value));
        m.put("unit", unit);
        m.put("stage", stage);
        return m;
    }

    private static Map<String, Object> driver(String stageId, String label, String domain, double rawWeight, String description) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("stageId", stageId);
        m.put("label", label);
        m.put("domain", domain);
        m.put("rawWeight", rawWeight);
        m.put("description", description);
        return m;
    }

    private static Map<String, Object> funnelStage(String stageId, String label, double pressureScore,
                                                   double avgValue, String unit, double utilizationPct,
                                                   String description) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("stageId", stageId);
        m.put("label", label);
        m.put("pressureScore", LandTrafficMath.round1(pressureScore));
        m.put("avgValue", avgValue);
        m.put("unit", unit);
        m.put("utilizationPct", LandTrafficMath.round1(utilizationPct));
        m.put("description", description);
        m.put("isPrimaryConstraint", false);
        return m;
    }

    private static String buildPeakReason(double seaCi, double landCi, double gateQ) {
        if (seaCi >= landCi + 10) {
            return "海上高密度抵港与锚地积压主导，正沿泊位→闸口向下游传导";
        }
        if (landCi >= seaCi + 8) {
            return "陆路疏运走廊高负荷反压闸口（平均排队 " + LandTrafficMath.round1(gateQ) + " min）";
        }
        return "海陆双向高位叠加共振，闸口排队升至 " + LandTrafficMath.round1(gateQ) + " min";
    }

    private static String clampReplayEnd(String startIso, String endIso) {
        Instant s = Instant.parse(startIso);
        Instant e = Instant.parse(endIso);
        Instant minEnd = s.plus(3, ChronoUnit.HOURS);
        Instant maxEnd = s.plus(6, ChronoUnit.HOURS);
        if (e.isBefore(minEnd)) return minEnd.toString();
        if (e.isAfter(maxEnd)) return maxEnd.toString();
        return e.toString();
    }

    private static int severityRank(String s) {
        return switch (s) {
            case "CRITICAL" -> 3;
            case "HIGH" -> 2;
            default -> 1;
        };
    }

    private static LocalDate[] parseDateWindow(String startText, String endText) {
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
                    "startDate and endDate must be YYYY-MM-DD dates");
        }
    }

    private static double num(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0.0;
    }

    private static double avg(List<Double> values) {
        if (values.isEmpty()) return 0.0;
        double sum = 0.0;
        for (double v : values) sum += v;
        return sum / values.size();
    }

    private static String dateStr(Object val) {
        if (val instanceof Date d) return d.toLocalDate().toString();
        return val == null ? "" : val.toString();
    }
}
