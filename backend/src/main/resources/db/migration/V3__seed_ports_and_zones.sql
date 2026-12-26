INSERT INTO ports (
    port_code, name_en, name_zh, timezone,
    bbox_west, bbox_south, bbox_east, bbox_north,
    center_lon, center_lat, default_zoom, baseline_wait_min
) VALUES
    ('USLAX', 'Los Angeles / Long Beach', '洛杉矶 / 长滩港（圣佩德罗湾）',
     'America/Los_Angeles', -118.35, 33.62, -118.08, 33.80, -118.21, 33.73, 11.5, 240.0),
    ('USNYC', 'New York / New Jersey', '纽约 / 新泽西港',
     'America/New_York', -74.22, 40.46, -73.92, 40.72, -74.08, 40.62, 11.2, 240.0),
    ('USHOU', 'Houston', '休斯敦港（加尔维斯顿湾与航道）',
     'America/Chicago', -95.32, 29.24, -94.68, 29.78, -94.96, 29.58, 10.2, 240.0);

INSERT INTO port_zones (port_code, zone_code, zone_name, zone_type, geom) VALUES
    ('USLAX', 'USLAX_BOUNDARY', 'San Pedro Bay Port Boundary', 'PORT_BOUNDARY',
     ST_Multi(ST_GeomFromText('POLYGON((-118.35 33.62, -118.22 33.62, -118.08 33.65, -118.08 33.75, -118.14 33.80, -118.30 33.80, -118.35 33.73, -118.35 33.62))', 4326))),
    ('USLAX', 'USLAX_ANCHORAGE', 'San Pedro Bay Outer Anchorage', 'ANCHORAGE',
     ST_Multi(ST_GeomFromText('POLYGON((-118.24 33.66, -118.17 33.66, -118.12 33.68, -118.12 33.705, -118.18 33.715, -118.24 33.705, -118.24 33.66))', 4326))),
    ('USLAX', 'USLAX_BERTH', 'Los Angeles and Long Beach Berth Area', 'BERTH_AREA',
     ST_Multi(ST_GeomFromText('POLYGON((-118.29 33.718, -118.24 33.718, -118.18 33.735, -118.18 33.78, -118.23 33.78, -118.29 33.76, -118.29 33.718))', 4326))),

    ('USNYC', 'USNYC_BOUNDARY', 'New York and New Jersey Harbor Boundary', 'PORT_BOUNDARY',
     ST_Multi(ST_GeomFromText('POLYGON((-74.22 40.46, -74.08 40.46, -73.92 40.51, -73.92 40.67, -74.00 40.72, -74.17 40.72, -74.22 40.65, -74.22 40.46))', 4326))),
    ('USNYC', 'USNYC_ANCHORAGE', 'Gravesend and Stapleton Anchorage', 'ANCHORAGE',
     ST_Multi(ST_GeomFromText('POLYGON((-74.08 40.54, -74.02 40.54, -73.98 40.56, -73.98 40.62, -74.03 40.63, -74.08 40.60, -74.08 40.54))', 4326))),
    ('USNYC', 'USNYC_BERTH', 'Newark Elizabeth and Bayonne Berth Area', 'BERTH_AREA',
     ST_Multi(ST_GeomFromText('POLYGON((-74.17 40.64, -74.12 40.64, -74.05 40.66, -74.05 40.71, -74.11 40.71, -74.17 40.69, -74.17 40.64))', 4326))),

    ('USHOU', 'USHOU_BOUNDARY', 'Houston and Galveston Bay Port Boundary', 'PORT_BOUNDARY',
     ST_Multi(ST_GeomFromText('POLYGON((-95.32 29.24, -94.68 29.24, -94.68 29.51, -94.82 29.68, -95.06 29.78, -95.32 29.78, -95.32 29.24))', 4326))),
    ('USHOU', 'USHOU_ANCHORAGE', 'Galveston Entrance and Bolivar Roads Anchorage', 'ANCHORAGE',
     ST_Multi(ST_GeomFromText('POLYGON((-94.82 29.26, -94.72 29.26, -94.69 29.29, -94.69 29.36, -94.74 29.38, -94.82 29.35, -94.82 29.26))', 4326))),
    ('USHOU', 'USHOU_BERTH', 'Bayport Barbours Cut and Ship Channel Berths', 'BERTH_AREA',
     ST_Multi(ST_GeomFromText('MULTIPOLYGON(((-95.06 29.60, -95.00 29.60, -94.96 29.63, -94.96 29.69, -95.03 29.70, -95.06 29.67, -95.06 29.60)), ((-95.28 29.69, -95.13 29.69, -95.05 29.72, -95.05 29.77, -95.16 29.77, -95.28 29.74, -95.28 29.69)))', 4326)));
