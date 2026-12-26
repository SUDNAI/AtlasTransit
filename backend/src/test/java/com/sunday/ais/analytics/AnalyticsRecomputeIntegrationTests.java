package com.sunday.ais.analytics;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class AnalyticsRecomputeIntegrationTests {
    private static final String PORT = "T07RECOMP";
    private static final long MMSI = 999001234L;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private AnalyticsRecomputeService recompute;

    @Test
    void replacesStaleAndBoundarySplitCallsWithoutTouchingOtherPorts() {
        jdbc.update("""
                INSERT INTO ports(port_code, name_en, name_zh, timezone, bbox_west, bbox_south,
                    bbox_east, bbox_north, center_lon, center_lat, default_zoom)
                VALUES (?, 'Test port', 'Test port', 'UTC', -1, -1, 1, 1, 0, 0, 10)
                """, PORT);
        jdbc.update("""
                INSERT INTO port_zones(port_code, zone_code, zone_name, zone_type, geom)
                VALUES (?, ?, 'Test anchorage', 'ANCHORAGE',
                    ST_Multi(ST_GeomFromText('POLYGON((-0.1 -0.1,0.1 -0.1,0.1 0.1,-0.1 0.1,-0.1 -0.1))', 4326)))
                """, PORT, PORT + "_ANCHORAGE");
        jdbc.update("INSERT INTO vessels(mmsi, vessel_category) VALUES (?, 'CARGO')", MMSI);
        position("2024-06-30T23:00:00Z", 0, 0);
        position("2024-06-30T23:30:00Z", 0, 0);
        position("2024-07-01T00:00:00Z", 0, 0);
        position("2024-07-01T00:30:00Z", 0, 0);
        position("2024-07-01T01:00:00Z", 0.5, 0.5);
        position("2024-07-02T00:00:00Z", 0.5, 0.5);
        call("2024-07-01T00:00:00Z", "2024-07-01T00:30:00Z");
        call("2024-07-01T10:00:00Z", "2024-07-01T11:00:00Z");

        var result = recompute.recompute(PORT, LocalDate.parse("2024-07-01"),
                LocalDate.parse("2024-07-01"));

        assertThat(result.recomputedPortCalls()).isEqualTo(1);
        assertThat(result.recomputedDays()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM port_calls WHERE port_code = ?",
                Integer.class, PORT)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT entered_at = '2024-06-30 23:00:00+00'::timestamptz
                  AND exited_at = '2024-07-01 00:30:00+00'::timestamptz
                FROM port_calls WHERE port_code = ?
                """, Boolean.class, PORT)).isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT anchored_vessels = 1 AND active_vessels = 1
                  AND arrivals = 0 AND departures = 1
                FROM port_daily_metrics WHERE port_code = ? AND metric_date = '2024-07-01'
                """, Boolean.class, PORT)).isTrue();
    }

    @Test
    void lostLeaseStopsBeforeChangingCalls() {
        jdbc.update("""
                INSERT INTO ports(port_code, name_en, name_zh, timezone, bbox_west, bbox_south,
                    bbox_east, bbox_north, center_lon, center_lat, default_zoom)
                VALUES (?, 'Test port', 'Test port', 'UTC', -1, -1, 1, 1, 0, 0, 10)
                """, PORT);
        position("2024-07-01T00:00:00Z", 0, 0);
        call("2024-07-01T00:00:00Z", "2024-07-01T01:00:00Z");
        assertThatThrownBy(() -> recompute.recompute(PORT,
                LocalDate.parse("2024-07-01"), LocalDate.parse("2024-07-01"), () -> false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("lock was lost");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM port_calls WHERE port_code = ?",
                Integer.class, PORT)).isEqualTo(1);
    }

    private void position(String time, double lon, double lat) {
        jdbc.update("""
                INSERT INTO ais_positions(port_code, mmsi, base_date_time, bucket_minute,
                    lon, lat, sog, geom)
                VALUES (?, ?, ?::timestamptz, date_trunc('minute', ?::timestamptz),
                    ?, ?, 0, ST_SetSRID(ST_MakePoint(?, ?), 4326))
                """, PORT, MMSI, time, time, lon, lat, lon, lat);
    }

    private void call(String entered, String exited) {
        jdbc.update("""
                INSERT INTO port_calls(port_code, mmsi, vessel_category, entered_at, exited_at, stay_type)
                VALUES (?, ?, 'CARGO', ?::timestamptz, ?::timestamptz, 'ANCHOR_ONLY')
                """, PORT, MMSI, entered, exited);
    }
}
