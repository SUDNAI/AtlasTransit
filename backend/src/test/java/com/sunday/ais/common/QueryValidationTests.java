package com.sunday.ais.common;

import com.sunday.ais.vessel.VesselService;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QueryValidationTests {
    @Test
    void requiresUtcAndBoundedForwardWindow() {
        Instant start = UtcTime.parse("2024-07-01T12:00:00Z", "start");
        UtcTime.validateWindow(start, start.plus(Duration.ofHours(24)), Duration.ofHours(24));

        assertThatThrownBy(() -> UtcTime.parse("2024-07-01T20:00:00+08:00", "start"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).errorCode())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThatThrownBy(() -> UtcTime.validateWindow(start, start, Duration.ofHours(24)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> UtcTime.validateWindow(
                start, start.plus(Duration.ofHours(24)).plusMillis(1), Duration.ofHours(24)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void validatesCategoriesAndPagination() {
        assertThat(QueryValidation.categories("CARGO, TANKER,CARGO"))
                .isEqualTo(List.of("CARGO", "TANKER"));
        assertThatThrownBy(() -> QueryValidation.categories("CARGO,UNKNOWN"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> QueryValidation.page(0, 20))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> QueryValidation.page(1, 101))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void mapsZoomBoundariesToContractTolerances() {
        assertThat(VesselService.toleranceForZoom(8)).isEqualTo(0.005);
        assertThat(VesselService.toleranceForZoom(8.1)).isEqualTo(0.001);
        assertThat(VesselService.toleranceForZoom(11)).isEqualTo(0.001);
        assertThat(VesselService.toleranceForZoom(11.1)).isEqualTo(0.0002);
        assertThat(VesselService.toleranceForZoom(13)).isEqualTo(0.0002);
        assertThat(VesselService.toleranceForZoom(13.1)).isZero();
        assertThatThrownBy(() -> VesselService.toleranceForZoom(Double.NaN))
                .isInstanceOf(BusinessException.class);
    }
}
