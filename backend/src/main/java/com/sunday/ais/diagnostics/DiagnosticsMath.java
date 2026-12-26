package com.sunday.ais.diagnostics;

import com.sunday.ais.land.LandTrafficMath;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure mathematical core for the Operations Research Diagnostics Center:
 *  - Granger-style autoregressive causal lift (ΔR² + F-stat) & lag correlation
 *  - Normalized attribution contribution decomposition
 *  - Robust Z-score anomaly episode detection & merging
 *  - BPR delay curve + spare-capacity spillover What-If fault simulation
 */
public final class DiagnosticsMath {
    private DiagnosticsMath() {}

    public record TimePoint(Instant ts, double value, double secondaryValue) {}

    public record AnomalyEpisode(
            String startTime,
            String endTime,
            double durationHours,
            String severity,
            int confidencePct,
            double peakValue,
            double baselineValue,
            double deviationPct
    ) {}

    public record CorridorBaseline(
            String code,
            String nameZh,
            String mode,
            String roadRef,
            double freeFlowSpeedKph,
            int capacityVehPerHr,
            double avgSpeedKph,
            int avgVolumeVehPerHr,
            double avgCongestionIndex
    ) {}

    public record HubBaseline(
            String code,
            String nameZh,
            String hubType,
            String mode,
            int capacityTeuPerHr,
            double avgQueueWaitMin,
            int avgThroughputTeuPerHr,
            double avgUtilizationPct,
            double avgCongestionIndex
    ) {}

    /**
     * Evaluates whether lagged series x helps predict y beyond y's own lag-1 autoregression.
     */
    public static Map<String, Object> grangerCausalEdge(String fromId, String toId,
                                                        String fromLabel, String toLabel,
                                                        List<Double> x, List<Double> y,
                                                        int maxLagDays) {
        int n = Math.min(x.size(), y.size());
        int bestLag = 0;
        double bestR = 0.0;
        double bestDeltaR2 = 0.0;
        double bestF = 0.0;
        int bestSample = 0;
        boolean found = false;

        for (int lag = 0; lag <= maxLagDays; lag++) {
            int startIdx = Math.max(1, lag);
            int count = n - startIdx;
            if (count < 8) continue;

            // Compute lag correlation on aligned pairs (x[t - lag], y[t])
            List<Double> xs = new ArrayList<>(count);
            List<Double> ys = new ArrayList<>(count);
            List<Double> yPrev = new ArrayList<>(count);
            for (int t = startIdx; t < n; t++) {
                xs.add(x.get(t - lag));
                ys.add(y.get(t));
                yPrev.add(y.get(t - 1));
            }
            double r = pearson(xs, ys);
            double r2Restricted = olsR2One(yPrev, ys);
            double r2Full = olsR2Two(yPrev, xs, ys);
            double deltaR2 = Math.max(0.0, r2Full - r2Restricted);
            int dfDenom = Math.max(1, count - 3);
            double fStat = (1.0 - r2Full) > 1e-9 ? (deltaR2 / 1.0) / ((1.0 - r2Full) / dfDenom) : 0.0;

            double score = Math.abs(r) * 0.55 + Math.sqrt(deltaR2) * 0.45;
            double bestScore = Math.abs(bestR) * 0.55 + Math.sqrt(bestDeltaR2) * 0.45;
            if (!found || score > bestScore) {
                found = true;
                bestLag = lag;
                bestR = r;
                bestDeltaR2 = deltaR2;
                bestF = fStat;
                bestSample = count;
            }
        }

        String strength = classifyStrength(Math.abs(bestR), bestDeltaR2, bestF);
        Map<String, Object> edge = new LinkedHashMap<>();
        edge.put("from", fromId);
        edge.put("to", toId);
        edge.put("fromLabel", fromLabel);
        edge.put("toLabel", toLabel);
        edge.put("bestLagDays", bestLag);
        edge.put("correlation", round3(bestR));
        edge.put("grangerLiftR2", round3(bestDeltaR2));
        edge.put("fStat", round2(bestF));
        edge.put("sampleSize", bestSample);
        edge.put("strength", strength);
        return edge;
    }

    public static String classifyStrength(double absR, double deltaR2, double fStat) {
        if ((absR >= 0.45 && (deltaR2 >= 0.08 || fStat >= 4.0)) || absR >= 0.65) {
            return "STRONG";
        }
        if (absR >= 0.25 || deltaR2 >= 0.04 || fStat >= 2.2) {
            return "MODERATE";
        }
        return "WEAK";
    }

    /**
     * Normalizes positive driver weights into integer-rounded percentages summing strictly to 100.0%.
     */
    public static List<Map<String, Object>> attributionShares(List<Map<String, Object>> rawDrivers) {
        double totalWeight = 0.0;
        List<Double> weights = new ArrayList<>();
        for (Map<String, Object> d : rawDrivers) {
            double w = Math.max(0.05, ((Number) d.getOrDefault("rawWeight", 0.0)).doubleValue());
            weights.add(w);
            totalWeight += w;
        }
        List<Map<String, Object>> out = new ArrayList<>();
        double running = 0.0;
        for (int i = 0; i < rawDrivers.size(); i++) {
            Map<String, Object> item = new LinkedHashMap<>(rawDrivers.get(i));
            double pct;
            if (i == rawDrivers.size() - 1) {
                pct = LandTrafficMath.round1(Math.max(0.0, 100.0 - running));
            } else {
                pct = LandTrafficMath.round1(weights.get(i) / totalWeight * 100.0);
                running += pct;
            }
            item.remove("rawWeight");
            item.put("contributionPct", pct);
            out.add(item);
        }
        return out;
    }

    /**
     * Detects contiguous anomaly episodes using robust median/MAD Z-score (falling back to mean/std).
     *
     * @param detectLow if true, flags values significantly BELOW baseline (e.g. speed drop);
     *                  if false, flags values significantly ABOVE baseline (e.g. queue/congestion spike).
     */
    public static List<AnomalyEpisode> detectAnomalyEpisodes(
            List<TimePoint> points,
            double zThreshold,
            boolean detectLow,
            double minRelativeDeviationPct,
            double minAbsoluteDelta
    ) {
        if (points.size() < 12) return List.of();
        List<Double> vals = points.stream().map(TimePoint::value).toList();
        double median = median(vals);
        double mad = mad(vals, median);
        double scale = mad * 1.4826;
        double baseline = median;
        if (scale <= 1e-6) {
            baseline = mean(vals);
            scale = std(vals, baseline);
        }
        if (scale <= 1e-6 || baseline <= 1e-6) return List.of();

        List<AnomalyEpisode> episodes = new ArrayList<>();
        int startIdx = -1;
        int peakIdx = -1;
        double peakZ = 0.0;

        for (int i = 0; i < points.size(); i++) {
            TimePoint pt = points.get(i);
            double signedDelta = detectLow ? (baseline - pt.value()) : (pt.value() - baseline);
            double z = signedDelta / scale;
            double relPct = (signedDelta / Math.max(1e-6, baseline)) * 100.0;
            boolean isAnom = z >= zThreshold && relPct >= minRelativeDeviationPct && signedDelta >= minAbsoluteDelta;

            if (isAnom) {
                if (startIdx == -1) {
                    startIdx = i;
                    peakIdx = i;
                    peakZ = z;
                } else if (z > peakZ) {
                    peakIdx = i;
                    peakZ = z;
                }
            } else if (startIdx != -1) {
                episodes.add(buildEpisode(points, startIdx, i - 1, peakIdx, peakZ, baseline, detectLow));
                startIdx = -1;
                peakIdx = -1;
                peakZ = 0.0;
            }
        }
        if (startIdx != -1) {
            episodes.add(buildEpisode(points, startIdx, points.size() - 1, peakIdx, peakZ, baseline, detectLow));
        }

        episodes.sort(Comparator.comparingInt(AnomalyEpisode::confidencePct).reversed()
                .thenComparing(Comparator.comparingDouble(AnomalyEpisode::durationHours).reversed()));
        return episodes;
    }

    private static AnomalyEpisode buildEpisode(List<TimePoint> points, int s, int e,
                                               int peakIdx, double peakZ,
                                               double baseline, boolean detectLow) {
        Instant start = points.get(s).ts();
        Instant end = points.get(e).ts().plus(Duration.ofHours(1));
        double durationHours = Math.max(1.0, Duration.between(start, end).toMinutes() / 60.0);
        double peakVal = points.get(peakIdx).value();
        double rawDev = detectLow
                ? ((peakVal - baseline) / Math.max(1e-6, baseline)) * 100.0
                : ((peakVal - baseline) / Math.max(1e-6, baseline)) * 100.0;
        String severity = peakZ >= 4.0 || Math.abs(rawDev) >= 55.0
                ? "CRITICAL"
                : (peakZ >= 3.0 || Math.abs(rawDev) >= 35.0 ? "HIGH" : "MEDIUM");
        int confidence = (int) Math.round(clamp(58.0 + peakZ * 10.5 + Math.min(8.0, durationHours * 1.2), 62.0, 98.0));

        return new AnomalyEpisode(
                start.toString(),
                end.toString(),
                LandTrafficMath.round1(durationHours),
                severity,
                confidence,
                LandTrafficMath.round1(peakVal),
                LandTrafficMath.round1(baseline),
                LandTrafficMath.round1(rawDev)
        );
    }

    /**
     * What-If fault simulation using the Bureau of Public Roads (BPR) delay curve:
     *   t = t0 * (1 + 0.15 * (V/C)^4)
     * Spillover distributes 75% of displaced flow across compatible sibling facilities
     * weighted by spare capacity, and holds 25% upstream as gate queues & anchorage backlog.
     */
    public static Map<String, Object> simulateFault(
            String portCode,
            String targetType,
            String targetCode,
            int capacityDropPct,
            int durationHours,
            List<CorridorBaseline> corridors,
            List<HubBaseline> hubs
    ) {
        double dropRatio = clamp(capacityDropPct / 100.0, 0.1, 1.0);
        double durationFactor = clamp(Math.sqrt(durationHours / 6.0), 0.55, 2.4);

        List<Map<String, Object>> corridorImpacts = new ArrayList<>();
        List<Map<String, Object>> hubImpacts = new ArrayList<>();
        double addedGateQueueMin = 0.0;
        double addedAnchorageVessels = 0.0;
        double displacedTotal = 0.0;
        String targetName = targetCode;
        String impactCorridorCode = null;
        String impactHubCode = null;

        if ("CORRIDOR".equals(targetType)) {
            CorridorBaseline target = corridors.stream()
                    .filter(c -> c.code().equals(targetCode))
                    .findFirst().orElse(null);
            if (target == null) {
                throw new IllegalArgumentException("Target corridor not found: " + targetCode);
            }
            targetName = target.nameZh();
            impactCorridorCode = target.code();

            double remainingCap = Math.max(target.capacityVehPerHr() * (1.0 - dropRatio), target.capacityVehPerHr() * 0.08);
            double displaced = dropRatio >= 0.99
                    ? target.avgVolumeVehPerHr()
                    : Math.max(0.0, target.avgVolumeVehPerHr() - remainingCap * 0.92);
            displacedTotal = displaced;
            double diverted = displaced * 0.75;
            double upstreamBacklog = displaced * 0.25;

            List<CorridorBaseline> siblings = corridors.stream()
                    .filter(c -> !c.code().equals(targetCode))
                    .toList();
            double totalSpareWeight = 0.0;
            Map<String, Double> weights = new LinkedHashMap<>();
            for (CorridorBaseline sib : siblings) {
                double spare = Math.max(120.0, sib.capacityVehPerHr() - sib.avgVolumeVehPerHr());
                double modeAffinity = sib.mode().equals(target.mode()) ? 1.45 : 0.65;
                double w = spare * modeAffinity;
                weights.put(sib.code(), w);
                totalSpareWeight += w;
            }

            double worstAfterCi = 0.0;
            for (CorridorBaseline c : corridors) {
                int beforeVol = c.avgVolumeVehPerHr();
                double beforeSpeed = c.avgSpeedKph();
                double beforeCi = c.avgCongestionIndex();
                double afterVol;
                double afterSpeed;
                double afterCi;

                if (c.code().equals(targetCode)) {
                    afterVol = dropRatio >= 0.99 ? 0 : Math.min(beforeVol, remainingCap);
                    double effCap = Math.max(1.0, target.capacityVehPerHr() * Math.max(0.05, 1.0 - dropRatio));
                    afterSpeed = dropRatio >= 0.99 ? 0.0 : bprSpeed(c.freeFlowSpeedKph(), afterVol, effCap);
                    afterCi = dropRatio >= 0.99 ? 100.0
                            : LandTrafficMath.corridorCongestionIndex(afterSpeed, c.freeFlowSpeedKph(),
                            (int) Math.round(afterVol), (int) Math.max(1, Math.round(effCap)));
                } else {
                    double share = totalSpareWeight > 0 ? weights.get(c.code()) / totalSpareWeight : 0.0;
                    afterVol = beforeVol + diverted * share;
                    afterSpeed = bprSpeed(c.freeFlowSpeedKph(), afterVol, Math.max(1.0, c.capacityVehPerHr()));
                    afterCi = LandTrafficMath.corridorCongestionIndex(
                            afterSpeed, c.freeFlowSpeedKph(), (int) Math.round(afterVol), c.capacityVehPerHr());
                    afterCi = Math.max(beforeCi, afterCi);
                    if (afterCi > worstAfterCi) {
                        worstAfterCi = afterCi;
                        impactCorridorCode = c.code();
                    }
                }
                corridorImpacts.add(buildCorridorImpact(c, afterVol, afterSpeed, afterCi, c.code().equals(targetCode)));
            }

            double upstreamRatio = target.capacityVehPerHr() > 0 ? upstreamBacklog / target.capacityVehPerHr() : 0.0;
            addedGateQueueMin = LandTrafficMath.round1(clamp(upstreamRatio * 48.0 * durationFactor + dropRatio * 8.0 * durationFactor, 2.0, 95.0));
            addedAnchorageVessels = LandTrafficMath.round1(clamp(addedGateQueueMin / 11.5, 0.5, 18.0));

            for (HubBaseline h : hubs) {
                double modeFactor = h.mode().equals("MULTIMODAL") ? 1.0
                        : ((target.mode().equals("RAIL") && h.mode().equals("RAIL"))
                        || (target.mode().equals("HIGHWAY") && h.mode().equals("ROAD"))) ? 1.15 : 0.45;
                double deltaQ = addedGateQueueMin * modeFactor * 0.72;
                double afterQ = LandTrafficMath.round1(Math.min(180.0, h.avgQueueWaitMin() + deltaQ));
                double afterUtil = LandTrafficMath.round1(Math.min(100.0, h.avgUtilizationPct() + deltaQ * 0.55));
                double afterCi = LandTrafficMath.hubCongestionIndex(afterQ, afterUtil);
                if (impactHubCode == null || deltaQ > 0.0) {
                    if (impactHubCode == null) impactHubCode = h.code();
                }
                hubImpacts.add(buildHubImpact(h, afterQ, afterUtil, afterCi, false));
            }
        } else {
            HubBaseline target = hubs.stream()
                    .filter(h -> h.code().equals(targetCode))
                    .findFirst().orElse(null);
            if (target == null) {
                throw new IllegalArgumentException("Target hub not found: " + targetCode);
            }
            targetName = target.nameZh();
            impactHubCode = target.code();

            double displacedTeu = target.avgThroughputTeuPerHr() * dropRatio;
            displacedTotal = displacedTeu;
            double divertedTeu = displacedTeu * 0.72;
            List<HubBaseline> siblings = hubs.stream().filter(h -> !h.code().equals(targetCode)).toList();
            double totalSpare = siblings.stream()
                    .mapToDouble(h -> Math.max(20.0, h.capacityTeuPerHr() - h.avgThroughputTeuPerHr()))
                    .sum();

            for (HubBaseline h : hubs) {
                if (h.code().equals(targetCode)) {
                    double afterQ = dropRatio >= 0.99
                            ? LandTrafficMath.round1(Math.min(180.0, h.avgQueueWaitMin() + 58.0 * durationFactor))
                            : LandTrafficMath.round1(Math.min(180.0, h.avgQueueWaitMin() * (1.0 + dropRatio * 1.4 * durationFactor)));
                    double afterUtil = dropRatio >= 0.99 ? 100.0
                            : LandTrafficMath.round1(Math.min(100.0, h.avgUtilizationPct() + dropRatio * 34.0));
                    double afterCi = LandTrafficMath.hubCongestionIndex(afterQ, afterUtil);
                    hubImpacts.add(buildHubImpact(h, afterQ, afterUtil, afterCi, true));
                    addedGateQueueMin = Math.max(addedGateQueueMin, LandTrafficMath.round1(afterQ - h.avgQueueWaitMin()));
                } else {
                    double spare = Math.max(20.0, h.capacityTeuPerHr() - h.avgThroughputTeuPerHr());
                    double share = totalSpare > 0 ? spare / totalSpare : 0.0;
                    double extraTeu = divertedTeu * share;
                    double deltaUtil = h.capacityTeuPerHr() > 0 ? (extraTeu / h.capacityTeuPerHr()) * 100.0 : 0.0;
                    double afterUtil = LandTrafficMath.round1(Math.min(100.0, h.avgUtilizationPct() + deltaUtil));
                    double afterQ = LandTrafficMath.round1(Math.min(180.0, h.avgQueueWaitMin() + deltaUtil * 0.45 * durationFactor));
                    double afterCi = LandTrafficMath.hubCongestionIndex(afterQ, afterUtil);
                    hubImpacts.add(buildHubImpact(h, afterQ, afterUtil, afterCi, false));
                }
            }
            addedAnchorageVessels = LandTrafficMath.round1(clamp((displacedTeu * 0.28 * durationHours) / 140.0 + addedGateQueueMin / 14.0, 0.8, 22.0));

            for (CorridorBaseline c : corridors) {
                double modeMatch = target.mode().equals("MULTIMODAL") ? 0.65
                        : ((target.mode().equals("RAIL") && c.mode().equals("RAIL"))
                        || (target.mode().equals("ROAD") && c.mode().equals("HIGHWAY"))) ? 0.95 : 0.25;
                double deltaVol = displacedTeu * 0.35 * modeMatch;
                double afterVol = c.avgVolumeVehPerHr() + deltaVol;
                double afterSpeed = bprSpeed(c.freeFlowSpeedKph(), afterVol, Math.max(1.0, c.capacityVehPerHr()));
                double afterCi = LandTrafficMath.corridorCongestionIndex(
                        afterSpeed, c.freeFlowSpeedKph(), (int) Math.round(afterVol), c.capacityVehPerHr());
                if (impactCorridorCode == null && modeMatch >= 0.65) {
                    impactCorridorCode = c.code();
                }
                corridorImpacts.add(buildCorridorImpact(c, afterVol, afterSpeed, afterCi, false));
            }
        }

        double maxCorridorDelta = corridorImpacts.stream()
                .mapToDouble(m -> ((Number) m.get("deltaCongestion")).doubleValue())
                .max().orElse(0.0);
        double recoveryHours = LandTrafficMath.round1(clamp(durationHours * (0.45 + dropRatio * 0.75) + addedGateQueueMin / 28.0, 1.5, 48.0));
        double resilienceScore = LandTrafficMath.round1(clamp(
                100.0 - (dropRatio * 24.0 + Math.min(34.0, maxCorridorDelta * 0.65) + Math.min(26.0, addedGateQueueMin * 0.55)),
                12.0, 96.0));

        List<String> recommendations = buildRecommendations(targetType, targetName, capacityDropPct, durationHours, addedGateQueueMin, addedAnchorageVessels, impactCorridorCode);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("portCode", portCode);
        result.put("targetType", targetType);
        result.put("targetCode", targetCode);
        result.put("targetName", targetName);
        result.put("capacityDropPct", capacityDropPct);
        result.put("durationHours", durationHours);
        result.put("displacedDemand", Math.round(displacedTotal));
        result.put("addedGateQueueMin", addedGateQueueMin);
        result.put("addedAnchorageVessels", addedAnchorageVessels);
        result.put("estimatedRecoveryHours", recoveryHours);
        result.put("resilienceScore", resilienceScore);
        result.put("focusCorridorCode", impactCorridorCode);
        result.put("focusHubCode", impactHubCode);
        result.put("corridorImpacts", corridorImpacts);
        result.put("hubImpacts", hubImpacts);
        result.put("recommendations", recommendations);
        return result;
    }

    private static Map<String, Object> buildCorridorImpact(CorridorBaseline c, double afterVol,
                                                           double afterSpeed, double afterCi,
                                                           boolean isTarget) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("corridorCode", c.code());
        row.put("nameZh", c.nameZh());
        row.put("mode", c.mode());
        row.put("isTarget", isTarget);
        row.put("beforeSpeedKph", LandTrafficMath.round1(c.avgSpeedKph()));
        row.put("afterSpeedKph", LandTrafficMath.round1(afterSpeed));
        row.put("beforeVolumeVehPerHr", c.avgVolumeVehPerHr());
        row.put("afterVolumeVehPerHr", (int) Math.round(afterVol));
        row.put("beforeCongestion", LandTrafficMath.round1(c.avgCongestionIndex()));
        row.put("afterCongestion", LandTrafficMath.round1(afterCi));
        row.put("deltaCongestion", LandTrafficMath.round1(afterCi - c.avgCongestionIndex()));
        row.put("afterStatus", LandTrafficMath.trafficStatus(afterCi));
        return row;
    }

    private static Map<String, Object> buildHubImpact(HubBaseline h, double afterQ,
                                                      double afterUtil, double afterCi,
                                                      boolean isTarget) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("hubCode", h.code());
        row.put("nameZh", h.nameZh());
        row.put("hubType", h.hubType());
        row.put("isTarget", isTarget);
        row.put("beforeQueueMin", LandTrafficMath.round1(h.avgQueueWaitMin()));
        row.put("afterQueueMin", afterQ);
        row.put("deltaQueueMin", LandTrafficMath.round1(afterQ - h.avgQueueWaitMin()));
        row.put("beforeUtilizationPct", LandTrafficMath.round1(h.avgUtilizationPct()));
        row.put("afterUtilizationPct", afterUtil);
        row.put("afterCongestion", afterCi);
        row.put("afterStatus", LandTrafficMath.trafficStatus(afterCi));
        return row;
    }

    private static List<String> buildRecommendations(String targetType, String targetName,
                                                     int dropPct, int durationHours,
                                                     double addedGateQ, double addedShips,
                                                     String altCorridor) {
        List<String> recs = new ArrayList<>();
        if ("CORRIDOR".equals(targetType)) {
            recs.add("将受阻通道 " + targetName + "（降容 " + dropPct + "%）的约 20%~30% 集疏运量错峰分流至低负荷替代走廊"
                    + (altCorridor != null ? "（优先核查 " + altCorridor + "）" : "") + "。");
            recs.add("未来 " + durationHours + " 小时建议启动预约提箱限流，预计可将新增闸口排队压降在 +"
                    + LandTrafficMath.round1(addedGateQ * 0.55) + " 分钟以内。");
        } else {
            recs.add("立即开启相邻码头闸口/铁路场站应急互备，吸收 " + targetName + " 外溢约 " + Math.min(72, dropPct) + "% 吞吐需求。");
            recs.add("联动港务调度放缓支线船进港节奏，消化潜在新增锚泊待泊压力（约 +" + addedShips + " 艘）。");
        }
        recs.add("启用铁公多式联运夜班班列作为缓冲，缩短系统从峰值拥堵回落至常态的恢复窗口。");
        return recs;
    }

    /** Standard Bureau of Public Roads (BPR) speed-flow curve. */
    public static double bprSpeed(double freeFlowSpeed, double volume, double capacity) {
        if (freeFlowSpeed <= 0 || capacity <= 0) return 0.0;
        double vc = clamp(volume / capacity, 0.0, 1.8);
        double factor = 1.0 + 0.15 * Math.pow(vc, 4.0);
        return Math.max(4.0, freeFlowSpeed / factor);
    }

    private static double olsR2One(List<Double> x, List<Double> y) {
        double r = pearson(x, y);
        return clamp(r * r, 0.0, 1.0);
    }

    /** Multiple regression R² for y = b0 + b1*x1 + b2*x2. */
    private static double olsR2Two(List<Double> x1, List<Double> x2, List<Double> y) {
        int n = y.size();
        if (n < 4) return 0.0;
        double mx1 = mean(x1), mx2 = mean(x2), my = mean(y);
        double s11 = 0, s22 = 0, s12 = 0, s1y = 0, s2y = 0, syy = 0;
        for (int i = 0; i < n; i++) {
            double d1 = x1.get(i) - mx1;
            double d2 = x2.get(i) - mx2;
            double dy = y.get(i) - my;
            s11 += d1 * d1;
            s22 += d2 * d2;
            s12 += d1 * d2;
            s1y += d1 * dy;
            s2y += d2 * dy;
            syy += dy * dy;
        }
        if (syy <= 1e-12) return 0.0;
        double det = s11 * s22 - s12 * s12;
        if (Math.abs(det) <= 1e-12) {
            return Math.max(olsR2One(x1, y), olsR2One(x2, y));
        }
        double b1 = (s22 * s1y - s12 * s2y) / det;
        double b2 = (s11 * s2y - s12 * s1y) / det;
        double ssReg = b1 * s1y + b2 * s2y;
        return clamp(ssReg / syy, 0.0, 1.0);
    }

    private static double pearson(List<Double> x, List<Double> y) {
        int n = Math.min(x.size(), y.size());
        if (n < 3) return 0.0;
        double mx = mean(x), my = mean(y);
        double num = 0, dx2 = 0, dy2 = 0;
        for (int i = 0; i < n; i++) {
            double dx = x.get(i) - mx;
            double dy = y.get(i) - my;
            num += dx * dy;
            dx2 += dx * dx;
            dy2 += dy * dy;
        }
        double denom = Math.sqrt(dx2 * dy2);
        return denom <= 1e-12 ? 0.0 : clamp(num / denom, -1.0, 1.0);
    }

    private static double mean(List<Double> values) {
        if (values.isEmpty()) return 0.0;
        double sum = 0.0;
        for (double v : values) sum += v;
        return sum / values.size();
    }

    private static double std(List<Double> values, double mean) {
        if (values.size() < 2) return 0.0;
        double sum = 0.0;
        for (double v : values) {
            double d = v - mean;
            sum += d * d;
        }
        return Math.sqrt(sum / values.size());
    }

    private static double median(List<Double> values) {
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int n = sorted.size();
        if (n == 0) return 0.0;
        return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
    }

    private static double mad(List<Double> values, double med) {
        List<Double> devs = new ArrayList<>(values.size());
        for (double v : values) devs.add(Math.abs(v - med));
        return median(devs);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
