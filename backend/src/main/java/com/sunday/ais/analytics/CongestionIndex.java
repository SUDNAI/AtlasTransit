package com.sunday.ais.analytics;

public final class CongestionIndex {
    private CongestionIndex() {}

    public static double calculate(double averageWaitMinutes, double baselineWaitMinutes,
                                   int anchoredVessels, int activeVessels) {
        if (!Double.isFinite(averageWaitMinutes) || !Double.isFinite(baselineWaitMinutes)
                || baselineWaitMinutes <= 0 || averageWaitMinutes < 0
                || anchoredVessels < 0 || activeVessels < 0) {
            throw new IllegalArgumentException("Invalid congestion inputs");
        }
        double waitRatio = Math.min(2.0, averageWaitMinutes / baselineWaitMinutes);
        double anchorShare = (double) anchoredVessels / Math.max(1, activeVessels);
        double score = Math.min(100.0,
                (0.60 * (waitRatio / 2.0) + 0.40 * Math.min(1.0, anchorShare / 0.50)) * 100.0);
        return Math.round(score * 10.0) / 10.0;
    }
}
