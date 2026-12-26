package com.sunday.ais;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DatabaseMigrationTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void createsContractTablesAndSeedZones() {
        Integer tableCount = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM information_schema.tables
                WHERE table_schema = 'public' AND table_name IN (
                    'ports', 'port_zones', 'vessels', 'ais_positions', 'port_calls',
                    'port_daily_metrics', 'users', 'user_geofences', 'vessel_bookmarks',
                    'async_jobs', 'etl_file_checkpoint')
                """, Integer.class);
        assertThat(tableCount).isEqualTo(11);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success AND version IN ('1', '2', '3')",
                Integer.class)).isEqualTo(3);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM ports", Integer.class)).isEqualTo(3);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM port_zones", Integer.class)).isEqualTo(9);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM port_zones
                WHERE ST_IsValid(geom) AND ST_SRID(geom) = 4326
                  AND ST_GeometryType(geom) = 'ST_MultiPolygon'
                """, Integer.class)).isEqualTo(9);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM port_zones z
                JOIN port_zones boundary ON boundary.port_code = z.port_code
                    AND boundary.zone_type = 'PORT_BOUNDARY'
                WHERE z.zone_type <> 'PORT_BOUNDARY'
                    AND ST_CoveredBy(z.geom, boundary.geom)
                """, Integer.class)).isEqualTo(6);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM pg_inherits
                WHERE inhparent = 'ais_positions'::regclass
                """, Integer.class)).isEqualTo(4);
    }

    @Test
    void keepsLegacyGetEndpointsAccessible() throws Exception {
        mockMvc.perform(get("/api/ais/snapshot"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("FeatureCollection"));
        mockMvc.perform(get("/api/ais/manifest"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/download/progress"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").exists());
    }
}
