package com.sunday.ais.land;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class LandTrafficMathTests {

    @Test
    void computesCorridorAndHubCongestionIndicesAndStatus() {
        assertThat(LandTrafficMath.corridorCongestionIndex(96.0, 96.0, 0, 9000)).isZero();
        assertThat(LandTrafficMath.trafficStatus(29.9)).isEqualTo("FREE");
        assertThat(LandTrafficMath.trafficStatus(30.0)).isEqualTo("MODERATE");
        assertThat(LandTrafficMath.trafficStatus(55.0)).isEqualTo("CONGESTED");
        assertThat(LandTrafficMath.trafficStatus(75.0)).isEqualTo("SEVERE");

        double severe = LandTrafficMath.corridorCongestionIndex(28.0, 96.0, 10200, 9000);
        assertThat(severe).isGreaterThanOrEqualTo(75.0).isLessThanOrEqualTo(100.0);
        assertThat(LandTrafficMath.trafficStatus(severe)).isEqualTo("SEVERE");

        double hub = LandTrafficMath.hubCongestionIndex(63.0, 90.0);
        assertThat(hub).isCloseTo(79.0, within(0.2));
        assertThat(LandTrafficMath.trafficStatus(hub)).isEqualTo("SEVERE");
    }

    @Test
    void detectsOneDaySeaToLandLagCorrelation() {
        List<Double> sea = List.of(20.0, 40.0, 65.0, 80.0, 50.0, 30.0, 72.0, 45.0);
        List<Double> land = List.of(22.0, 21.0, 41.0, 64.0, 79.0, 51.0, 31.0, 71.0);
        Map<String, Object> corr = LandTrafficMath.bestLagCorrelation(sea, land, 2);
        assertThat(corr.get("bestLagDays")).isEqualTo(1);
        assertThat(((Number) corr.get("bestCorrelation")).doubleValue()).isGreaterThan(0.95);
    }

    @Test
    void returnsNullCorrelationForConstantOrShortSeries() {
        Map<String, Object> shortResult = LandTrafficMath.bestLagCorrelation(
                List.of(10.0, 20.0), List.of(12.0, 22.0), 2);
        assertThat(shortResult.get("bestLagDays")).isNull();
        assertThat(shortResult.get("bestCorrelation")).isNull();

        Map<String, Object> flatResult = LandTrafficMath.bestLagCorrelation(
                List.of(50.0, 50.0, 50.0, 50.0), List.of(20.0, 30.0, 40.0, 50.0), 1);
        assertThat(flatResult.get("bestCorrelation")).isNull();
    }
}
