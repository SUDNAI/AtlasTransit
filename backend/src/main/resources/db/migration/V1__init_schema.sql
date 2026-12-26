CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS btree_gist;
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE ports (
    port_code VARCHAR(16) PRIMARY KEY,
    name_en VARCHAR(128) NOT NULL,
    name_zh VARCHAR(128) NOT NULL,
    timezone VARCHAR(64) NOT NULL,
    bbox_west DOUBLE PRECISION NOT NULL,
    bbox_south DOUBLE PRECISION NOT NULL,
    bbox_east DOUBLE PRECISION NOT NULL,
    bbox_north DOUBLE PRECISION NOT NULL,
    center_lon DOUBLE PRECISION NOT NULL,
    center_lat DOUBLE PRECISION NOT NULL,
    default_zoom DOUBLE PRECISION NOT NULL,
    baseline_wait_min DOUBLE PRECISION NOT NULL DEFAULT 240.0
);

CREATE TABLE port_zones (
    id BIGSERIAL PRIMARY KEY,
    port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code),
    zone_code VARCHAR(64) NOT NULL UNIQUE,
    zone_name VARCHAR(128) NOT NULL,
    zone_type VARCHAR(32) NOT NULL,
    geom GEOMETRY(MultiPolygon, 4326) NOT NULL
);
CREATE INDEX idx_port_zones_geom ON port_zones USING GIST (geom);
CREATE INDEX idx_port_zones_port_type ON port_zones (port_code, zone_type);

CREATE TABLE vessels (
    mmsi BIGINT PRIMARY KEY,
    vessel_name VARCHAR(128),
    imo VARCHAR(32),
    call_sign VARCHAR(32),
    vessel_type SMALLINT,
    vessel_category VARCHAR(32) NOT NULL DEFAULT 'OTHER',
    length REAL,
    width REAL,
    draft REAL,
    cargo SMALLINT,
    transceiver VARCHAR(8),
    last_seen_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_vessels_category ON vessels (vessel_category);
CREATE INDEX idx_vessels_name_trgm ON vessels USING GIN (vessel_name gin_trgm_ops);
CREATE INDEX idx_vessels_imo ON vessels (imo);

CREATE TABLE port_calls (
    id BIGSERIAL PRIMARY KEY,
    port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code),
    mmsi BIGINT NOT NULL,
    vessel_category VARCHAR(32) NOT NULL DEFAULT 'OTHER',
    entered_at TIMESTAMPTZ NOT NULL,
    exited_at TIMESTAMPTZ NOT NULL,
    anchorage_wait_min INTEGER NOT NULL DEFAULT 0,
    berth_stay_min INTEGER NOT NULL DEFAULT 0,
    total_stay_min INTEGER NOT NULL DEFAULT 0,
    stay_type VARCHAR(32) NOT NULL,
    point_count INTEGER NOT NULL DEFAULT 0,
    max_draft REAL,
    UNIQUE (port_code, mmsi, entered_at)
);
CREATE INDEX idx_port_calls_port_time ON port_calls (port_code, entered_at DESC);
CREATE INDEX idx_port_calls_wait ON port_calls (port_code, anchorage_wait_min DESC);

CREATE TABLE port_daily_metrics (
    id BIGSERIAL PRIMARY KEY,
    port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code),
    metric_date DATE NOT NULL,
    active_vessels INTEGER NOT NULL DEFAULT 0,
    anchored_vessels INTEGER NOT NULL DEFAULT 0,
    berthed_vessels INTEGER NOT NULL DEFAULT 0,
    arrivals INTEGER NOT NULL DEFAULT 0,
    departures INTEGER NOT NULL DEFAULT 0,
    avg_anchorage_wait_min REAL NOT NULL DEFAULT 0,
    congestion_index REAL NOT NULL DEFAULT 0,
    type_breakdown JSONB NOT NULL DEFAULT '{}'::jsonb,
    computed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (port_code, metric_date)
);

CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    email VARCHAR(128) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(32) NOT NULL DEFAULT 'ANALYST',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE user_geofences (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code),
    name VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    geom GEOMETRY(Polygon, 4326) NOT NULL,
    area_sq_km DOUBLE PRECISION NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_geofences_user ON user_geofences (user_id, created_at DESC);
CREATE INDEX idx_geofences_geom ON user_geofences USING GIST (geom);

CREATE TABLE vessel_bookmarks (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    bookmark_type VARCHAR(32) NOT NULL,
    port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code),
    mmsi BIGINT,
    title VARCHAR(128) NOT NULL,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_bookmarks_user ON vessel_bookmarks (user_id, created_at DESC);

CREATE TABLE async_jobs (
    job_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id BIGINT NOT NULL REFERENCES users(id),
    job_type VARCHAR(32) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    status VARCHAR(24) NOT NULL,
    progress_pct SMALLINT NOT NULL DEFAULT 0,
    params JSONB NOT NULL,
    result_summary JSONB,
    artifact_path VARCHAR(512),
    error_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    finished_at TIMESTAMPTZ,
    UNIQUE (user_id, idempotency_key)
);
CREATE INDEX idx_async_jobs_user_created ON async_jobs (user_id, created_at DESC);

CREATE TABLE etl_file_checkpoint (
    filename VARCHAR(255) PRIMARY KEY,
    source_type VARCHAR(16) NOT NULL,
    data_date DATE NOT NULL,
    file_bytes BIGINT NOT NULL,
    rows_read BIGINT NOT NULL DEFAULT 0,
    rows_inserted BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(24) NOT NULL,
    duration_ms BIGINT,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
