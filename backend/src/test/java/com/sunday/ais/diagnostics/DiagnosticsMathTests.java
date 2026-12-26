package com.sunday.ais.diagnostics;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DiagnosticsMathTests {

    @Test
    void grangerCausalEdgeDetectsLaggedDriver() {
        List<Double> x = new ArrayList<>();
        List<Double> y = new ArrayList<>();
        double prevY = 10.0;
        for (int t = 0; t < 40; t++) {
            double xt = (t % 7 == 0 || t % 7 == 1) ? 45.0 : 12.0 + (t % 3);
            x.add(xt);
            double prevX = t >= 1 ? x.get(t - 1) : 12.0;
            double yt = 0.25 * prevY + 0.75 * prevX + (t % 2);
            y.add(yt);
            prevY = yt;
        }
        Map<String, Object> edge = DiagnosticsMath.grangerCausalEdge(
                "SEA", "LAND", "海上", "陆路", x, y, 3);
        assertThat((Integer) edge.get("bestLagDays")).isEqualTo(1);
        assertThat((Double) edge.get("correlation")).isGreaterThan(0.75);
        assertThat((Double) edge.get("grangerLiftR2")).isGreaterThan(0.15);
        assertThat(edge.get("strength")).isEqualTo("STRONG");
    }

    @Test
    void attributionSharesAlwaysSumTo100() {
        List<Map<String, Object>> shares = DiagnosticsMath.attributionShares(List.of(
                Map.of("stageId", "ARRIVALS", "label", "A", "rawWeight", 0.31),
                Map.of("stageId", "ANCHORAGE", "label", "B", "rawWeight", 0.27),
                Map.of("stageId", "GATE", "label", "C", "rawWeight", 0.49),
                Map.of("stageId", "CORRIDOR", "label", "D", "rawWeight", 0.19)
        ));
        double sum = shares.stream().mapToDouble(m -> ((Number) m.get("contributionPct")).doubleValue()).sum();
        assertThat(Math.round(sum * 10.0) / 10.0).isEqualTo(100.0);
    }

    @Test
    void anomalyDetectionMergesContiguousSpeedDrop() {
        Instant base = Instant.parse("2024-07-01T00:00:00Z");
        List<DiagnosticsMath.TimePoint> pts = new ArrayList<>();
        for (int i = 0; i < 48; i++) {
            double speed = (i >= 20 && i <= 23) ? 28.0 : 88.0 + (i % 3);
            pts.add(new DiagnosticsMath.TimePoint(base.plusSeconds(i * 3600L), speed, 20.0));
        }
        List<DiagnosticsMath.AnomalyEpisode> eps = DiagnosticsMath.detectAnomalyEpisodes(
                pts, 2.3, true, 22.0, 9.0);
        assertThat(eps).hasSize(1);
        assertThat(eps.get(0).durationHours()).isEqualTo(4.0);
        assertThat(eps.get(0).peakValue()).isEqualTo(28.0);
        assertThat(eps.get(0).severity()).isIn("HIGH", "CRITICAL");
    }

    @Test
    void simulateFaultRedistributesCorridorFlowAndRaisesBacklog() {
        var c1 = new DiagnosticsMath.CorridorBaseline("C1", "主干高速", "HIGHWAY", "I-710", 95, 2200, 74, 1500, 32);
        var c2 = new DiagnosticsMath.CorridorBaseline("C2", "备选高速", "HIGHWAY", "I-110", 95, 2000, 82, 950, 22);
        var h1 = new DiagnosticsMath.HubBaseline("H1", "南港闸口", "PORT_GATE", "ROAD", 400, 14, 210, 56, 34);

        Map<String, Object> sim = DiagnosticsMath.simulateFault(
                "USLAX", "CORRIDOR", "C1", 100, 6, List.of(c1, c2), List.of(h1));
        assertThat((Double) sim.get("addedGateQueueMin")).isGreaterThan(5.0);
        assertThat((Double) sim.get("addedAnchorageVessels")).isGreaterThan(0.5);
        assertThat((Double) sim.get("resilienceScore")).isBetween(12.0, 96.0);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> corrs = (List<Map<String, Object>>) sim.get("corridorImpacts");
        assertThat(corrs.get(0).get("afterSpeedKph")).isEqualTo(0.0);
        assertThat((Integer) corrs.get(1).get("afterVolumeVehPerHr")).isGreaterThan(950);
    }
}
