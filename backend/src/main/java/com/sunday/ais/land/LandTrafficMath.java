package com.sunday.ais.land;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class LandTrafficMath {
    private LandTrafficMath() {}

    public static double corridorCongestionIndex(double avgSpeedKph, double freeFlowSpeedKph,
                                                 int volumeVehPerHr, int capacityVehPerHr) {
        if (freeFlowSpeedKph <= 0 || capacityVehPerHr <= 0) {
            return 0.0;
        }
        double speedDrop = clamp(1.0 - (avgSpeedKph / freeFlowSpeedKph), 0.0, 1.0);
        double vcRatio = clamp((double) volumeVehPerHr / capacityVehPerHr, 0.0, 1.25) / 1.25;
        return round1(clamp((0.65 * speedDrop + 0.35 * vcRatio) * 100.0, 0.0, 100.0));
    }

    public static double hubCongestionIndex(double queueWaitMin, double utilizationPct) {
        double queueScore = clamp(queueWaitMin / 90.0, 0.0, 1.0);
        double utilScore = clamp(utilizationPct / 100.0, 0.0, 1.0);
        return round1(clamp((0.55 * queueScore + 0.45 * utilScore) * 100.0, 0.0, 100.0));
    }

    public static String trafficStatus(double congestionIndex) {
        if (congestionIndex < 30.0) return "FREE";
        if (congestionIndex < 55.0) return "MODERATE";
        if (congestionIndex < 75.0) return "CONGESTED";
        return "SEVERE";
    }

    public static Map<String, Object> bestLagCorrelation(List<Double> seaSeries,
                                                         List<Double> landSeries,
                                                         int maxLagDays) {
        List<Map<String, Object>> lags = new ArrayList<>();
        Integer bestLagDays = null;
        Double bestCorrelation = null;
        int n = Math.min(seaSeries.size(), landSeries.size());
        for (int lag = 0; lag <= maxLagDays; lag++) {
            int count = n - lag;
            Double r = count >= 3 ? pearson(seaSeries, landSeries, lag, count) : null;
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("lagDays", lag);
            entry.put("correlation", r);
            entry.put("sampleSize", Math.max(0, count));
            lags.add(entry);
            if (r != null && (bestCorrelation == null || r > bestCorrelation)) {
                bestCorrelation = r;
                bestLagDays = lag;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("bestLagDays", bestLagDays);
        result.put("bestCorrelation", bestCorrelation);
        result.put("lags", lags);
        return result;
    }

    private static Double pearson(List<Double> x, List<Double> y, int lag, int count) {
        double sumX = 0.0;
        double sumY = 0.0;
        for (int i = 0; i < count; i++) {
            sumX += x.get(i);
            sumY += y.get(i + lag);
        }
        double meanX = sumX / count;
        double meanY = sumY / count;
        double num = 0.0;
        double denX = 0.0;
        double denY = 0.0;
        for (int i = 0; i < count; i++) {
            double dx = x.get(i) - meanX;
            double dy = y.get(i + lag) - meanY;
            num += dx * dy;
            denX += dx * dx;
            denY += dy * dy;
        }
        double denom = Math.sqrt(denX * denY);
        if (denom <= 1e-12) {
            return null;
        }
        return round3(clamp(num / denom, -1.0, 1.0));
    }

    public static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    public static double round3(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
