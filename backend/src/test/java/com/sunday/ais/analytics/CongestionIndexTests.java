package com.sunday.ais.analytics;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CongestionIndexTests {
    @Test
    void formulaUsesWaitRatioAndAnchorShare() {
        assertThat(CongestionIndex.calculate(240, 240, 5, 10)).isEqualTo(70.0);
        assertThat(CongestionIndex.calculate(0, 240, 0, 0)).isEqualTo(0.0);
        assertThat(CongestionIndex.calculate(1000, 240, 100, 100)).isEqualTo(100.0);
        assertThat(CongestionIndex.calculate(120, 240, 1, 3)).isEqualTo(41.7);
    }

    @Test
    void baselineMustBePositive() {
        assertThatThrownBy(() -> CongestionIndex.calculate(10, 0, 1, 2))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
