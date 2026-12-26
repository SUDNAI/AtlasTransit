CREATE TABLE ais_positions (
    port_code VARCHAR(16) NOT NULL,
    mmsi BIGINT NOT NULL,
    base_date_time TIMESTAMPTZ NOT NULL,
    bucket_minute TIMESTAMPTZ NOT NULL,
    lon DOUBLE PRECISION NOT NULL,
    lat DOUBLE PRECISION NOT NULL,
    sog REAL,
    cog REAL,
    heading SMALLINT,
    nav_status SMALLINT,
    geom GEOMETRY(Point, 4326) NOT NULL,
    PRIMARY KEY (port_code, mmsi, bucket_minute, base_date_time)
) PARTITION BY RANGE (base_date_time);

CREATE TABLE ais_positions_2024_06 PARTITION OF ais_positions
    FOR VALUES FROM ('2024-06-01 00:00:00+00') TO ('2024-07-01 00:00:00+00');
CREATE TABLE ais_positions_2024_07 PARTITION OF ais_positions
    FOR VALUES FROM ('2024-07-01 00:00:00+00') TO ('2024-08-01 00:00:00+00');
CREATE TABLE ais_positions_2024_08 PARTITION OF ais_positions
    FOR VALUES FROM ('2024-08-01 00:00:00+00') TO ('2024-09-01 00:00:00+00');
CREATE TABLE ais_positions_default PARTITION OF ais_positions DEFAULT;

CREATE INDEX idx_ais_pos_port_time ON ais_positions (port_code, base_date_time);
CREATE INDEX idx_ais_pos_mmsi_time ON ais_positions (mmsi, base_date_time);
CREATE INDEX idx_ais_pos_geom ON ais_positions USING GIST (geom);
