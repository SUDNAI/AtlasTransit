CREATE TABLE land_corridor_metrics (
    port_code VARCHAR(16) NOT NULL,
    corridor_code VARCHAR(64) NOT NULL,
    bucket_time TIMESTAMPTZ NOT NULL,
    avg_speed_kph REAL NOT NULL,
    volume_veh_per_hr INTEGER NOT NULL,
    truck_share_pct REAL NOT NULL DEFAULT 0,
    congestion_index REAL NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('FREE', 'MODERATE', 'CONGESTED', 'SEVERE')),
    source_type VARCHAR(24) NOT NULL DEFAULT 'CALIBRATED',
    PRIMARY KEY (port_code, corridor_code, bucket_time)
) PARTITION BY RANGE (bucket_time);

CREATE TABLE land_corridor_metrics_2024_06 PARTITION OF land_corridor_metrics
    FOR VALUES FROM ('2024-06-01 00:00:00+00') TO ('2024-07-01 00:00:00+00');
CREATE TABLE land_corridor_metrics_2024_07 PARTITION OF land_corridor_metrics
    FOR VALUES FROM ('2024-07-01 00:00:00+00') TO ('2024-08-01 00:00:00+00');
CREATE TABLE land_corridor_metrics_2024_08 PARTITION OF land_corridor_metrics
    FOR VALUES FROM ('2024-08-01 00:00:00+00') TO ('2024-09-01 00:00:00+00');
CREATE TABLE land_corridor_metrics_default PARTITION OF land_corridor_metrics DEFAULT;

CREATE INDEX idx_land_corr_port_time ON land_corridor_metrics (port_code, bucket_time);
CREATE INDEX idx_land_corr_code_time ON land_corridor_metrics (corridor_code, bucket_time);

CREATE TABLE land_hub_metrics (
    port_code VARCHAR(16) NOT NULL,
    hub_code VARCHAR(64) NOT NULL,
    bucket_time TIMESTAMPTZ NOT NULL,
    queue_wait_min REAL NOT NULL,
    throughput_teu_per_hr INTEGER NOT NULL,
    utilization_pct REAL NOT NULL,
    congestion_index REAL NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('FREE', 'MODERATE', 'CONGESTED', 'SEVERE')),
    source_type VARCHAR(24) NOT NULL DEFAULT 'CALIBRATED',
    PRIMARY KEY (port_code, hub_code, bucket_time)
) PARTITION BY RANGE (bucket_time);

CREATE TABLE land_hub_metrics_2024_06 PARTITION OF land_hub_metrics
    FOR VALUES FROM ('2024-06-01 00:00:00+00') TO ('2024-07-01 00:00:00+00');
CREATE TABLE land_hub_metrics_2024_07 PARTITION OF land_hub_metrics
    FOR VALUES FROM ('2024-07-01 00:00:00+00') TO ('2024-08-01 00:00:00+00');
CREATE TABLE land_hub_metrics_2024_08 PARTITION OF land_hub_metrics
    FOR VALUES FROM ('2024-08-01 00:00:00+00') TO ('2024-09-01 00:00:00+00');
CREATE TABLE land_hub_metrics_default PARTITION OF land_hub_metrics DEFAULT;

CREATE INDEX idx_land_hub_port_time ON land_hub_metrics (port_code, bucket_time);
CREATE INDEX idx_land_hub_code_time ON land_hub_metrics (hub_code, bucket_time);
