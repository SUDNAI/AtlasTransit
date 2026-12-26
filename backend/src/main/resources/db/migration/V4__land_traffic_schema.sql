CREATE TABLE land_corridors (
    corridor_code VARCHAR(64) PRIMARY KEY,
    port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code),
    name_en VARCHAR(128) NOT NULL,
    name_zh VARCHAR(128) NOT NULL,
    mode VARCHAR(16) NOT NULL CHECK (mode IN ('HIGHWAY', 'RAIL')),
    road_ref VARCHAR(64),
    direction VARCHAR(32) NOT NULL DEFAULT 'BIDIRECTIONAL',
    free_flow_speed_kph REAL NOT NULL CHECK (free_flow_speed_kph > 0),
    capacity_veh_per_hr INTEGER NOT NULL CHECK (capacity_veh_per_hr > 0),
    length_km REAL NOT NULL CHECK (length_km > 0),
    geometry_source VARCHAR(32) NOT NULL DEFAULT 'OSM',
    geom GEOMETRY(MultiLineString, 4326) NOT NULL
);
CREATE INDEX idx_land_corridors_port_mode ON land_corridors (port_code, mode);
CREATE INDEX idx_land_corridors_geom ON land_corridors USING GIST (geom);

CREATE TABLE land_hubs (
    hub_code VARCHAR(64) PRIMARY KEY,
    port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code),
    linked_zone_code VARCHAR(64) REFERENCES port_zones(zone_code),
    name_en VARCHAR(128) NOT NULL,
    name_zh VARCHAR(128) NOT NULL,
    hub_type VARCHAR(32) NOT NULL CHECK (hub_type IN ('PORT_GATE', 'INTERMODAL_YARD')),
    mode VARCHAR(16) NOT NULL CHECK (mode IN ('ROAD', 'RAIL', 'MULTIMODAL')),
    capacity_teu_per_hr INTEGER NOT NULL CHECK (capacity_teu_per_hr > 0),
    lon DOUBLE PRECISION NOT NULL,
    lat DOUBLE PRECISION NOT NULL,
    geom GEOMETRY(Point, 4326) NOT NULL
);
CREATE INDEX idx_land_hubs_port_type ON land_hubs (port_code, hub_type);
CREATE INDEX idx_land_hubs_geom ON land_hubs USING GIST (geom);

CREATE TABLE land_daily_metrics (
    id BIGSERIAL PRIMARY KEY,
    port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code),
    metric_date DATE NOT NULL,
    avg_corridor_congestion REAL NOT NULL DEFAULT 0,
    highway_congestion_index REAL NOT NULL DEFAULT 0,
    rail_utilization_pct REAL NOT NULL DEFAULT 0,
    avg_gate_queue_min REAL NOT NULL DEFAULT 0,
    peak_gate_queue_min REAL NOT NULL DEFAULT 0,
    total_freight_volume INTEGER NOT NULL DEFAULT 0,
    rail_mode_share_pct REAL NOT NULL DEFAULT 0,
    bottleneck_corridor_code VARCHAR(64),
    bottleneck_hub_code VARCHAR(64),
    sea_land_lag_hours REAL NOT NULL DEFAULT 4.0,
    computed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (port_code, metric_date)
);
CREATE INDEX idx_land_daily_port_date ON land_daily_metrics (port_code, metric_date DESC);
