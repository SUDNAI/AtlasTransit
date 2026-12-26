\set ON_ERROR_STOP on
\timing on
SET TIME ZONE 'UTC';
SET statement_timeout = '5min';
SET plan_cache_mode = force_generic_plan;

\echo 'DATASET AND INDEXES'
SELECT COUNT(*) AS positions FROM ais_positions;
SELECT relname, pg_size_pretty(pg_relation_size(oid)) AS relation_size
FROM pg_class WHERE relname IN ('ais_positions_2024_06', 'ais_positions_2024_07',
                               'ais_positions_2024_08') ORDER BY relname;
SELECT tablename, indexname, indexdef FROM pg_indexes
WHERE tablename = 'ais_positions_2024_07' ORDER BY indexname;

-- A generic plan keeps date parameters unknown until execution, so runtime
-- partition pruning is visible as "Subplans Removed" in the EXPLAIN output.
PREPARE window_count(text, timestamptz, timestamptz) AS
SELECT COUNT(*) FROM ais_positions
WHERE port_code = $1 AND base_date_time >= $2 AND base_date_time < $3;

\echo 'A: partition pruning OFF; existing indexes remain enabled'
SET enable_partition_pruning = off;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
EXECUTE window_count('USLAX', '2024-07-01 12:00:00+00', '2024-07-01 12:30:00+00');
DEALLOCATE window_count;

\echo 'B: partition pruning ON; composite B-tree index eligible'
SET enable_partition_pruning = on;
PREPARE window_count(text, timestamptz, timestamptz) AS
SELECT COUNT(*) FROM ais_positions
WHERE port_code = $1 AND base_date_time >= $2 AND base_date_time < $3;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
EXECUTE window_count('USLAX', '2024-07-01 12:00:00+00', '2024-07-01 12:30:00+00');
DEALLOCATE window_count;

\echo 'B spatial: GiST-eligible narrow polygon query in July partition'
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT COUNT(*) FROM ais_positions
WHERE port_code = 'USLAX'
  AND base_date_time >= '2024-07-01 00:00:00+00'
  AND base_date_time < '2024-08-01 00:00:00+00'
  AND geom && ST_MakeEnvelope(-118.205, 33.685, -118.195, 33.695, 4326)
  AND ST_Within(geom, ST_MakeEnvelope(-118.205, 33.685, -118.195, 33.695, 4326));

\echo 'C baseline: July one-hour range before BRIN creation'
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT COUNT(*) FROM ais_positions_2024_07
WHERE base_date_time >= '2024-07-01 12:00:00+00'
  AND base_date_time < '2024-07-01 13:00:00+00';

\echo 'C BRIN: create a temporary-for-this-run index on the same July table'
BEGIN;
CREATE INDEX atlas_benchmark_brin_2024_07 ON ais_positions_2024_07
USING BRIN (base_date_time) WITH (pages_per_range = 64);
SELECT pg_size_pretty(pg_relation_size('atlas_benchmark_brin_2024_07')) AS brin_size;
\echo 'C optimizer choice after adding BRIN (may still choose B-tree)'
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT COUNT(*) FROM ais_positions_2024_07
WHERE base_date_time >= '2024-07-01 12:00:00+00'
  AND base_date_time < '2024-07-01 13:00:00+00';
\echo 'C forced bitmap path to expose BRIN lossiness; compare buffers and rechecks'
SET LOCAL enable_indexscan = off;
SET LOCAL enable_indexonlyscan = off;
SET LOCAL enable_seqscan = off;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT COUNT(*) FROM ais_positions_2024_07
WHERE base_date_time >= '2024-07-01 12:00:00+00'
  AND base_date_time < '2024-07-01 13:00:00+00';
ROLLBACK;
RESET ALL;

\echo 'The BRIN index was rolled back; no persistent index was added.'
