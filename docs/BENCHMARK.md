# AtlasTransit local benchmark — 2026-12-23

## Environment and scope

| Item | Measured condition |
| --- | --- |
| Git state | Task-07 commit `2f07587`; Task-08 implementation in the working tree |
| Host | Apple M5, 16 GB RAM, macOS 26.3.2 |
| Local services | Java 25.0.3, PostgreSQL 18.7, PostGIS 3.6.3, Redis 8.12.2 |
| Data | 71,536,065 AIS positions, three monthly partitions (June–August 2024); July table 2,926 MB |
| SQL window | USLAX, 2024-07-01 12:00–12:30 UTC; BRIN case 12:00–13:00 UTC |
| Load-test backend | Port 18080, isolated Redis DB 1, visitor limit 10,000/min; existing local database |
| Load-test input | 16 distinct requests per endpoint and phase, four threads, 30-second timeout; same URLs repeated |
| Cache reset | Four `atlastransit:cache:*` keys deleted in Redis DB 1 before first pass |

This is a single local run, not a production capacity estimate. The SQL plans and load test use the full local database; Docker Compose uses a separate small seed database.

## SQL plans

Run `psql -X -d atlas_transit -f benchmarks/explain_plans.sql`. Full plans: [raw EXPLAIN output](../benchmarks/results/explain_2026-12-23.txt).

| Case | Actual access path | Execution ms | Shared buffers | Rows | Observation |
| --- | --- | ---: | --- | ---: | --- |
| A, pruning off | Index-only scans of June, July, August and default | 1.452 | hit 30, read 10 | 2,681 | Four child scans entered |
| B, pruning on | July composite B-tree index-only scan | 0.217 | hit 12 | 2,681 | `Subplans Removed: 3` |
| B, spatial | July GiST index scan on `geom` | 56.867 | hit 242, read 525 | 723 | GiST selected; time includes cold reads |
| C, before BRIN | July composite B-tree index-only scan | 9.492 | hit 29, read 90 | 32,482 | One-hour range, 7 index searches |
| C, natural choice after BRIN | Same B-tree index-only scan | 1.606 | hit 114 | 32,482 | Planner still preferred B-tree |
| C, forced BRIN path | BRIN bitmap index + lossy bitmap heap scan | 89.422 | hit 53, read 11,824 | 32,482 | 11,840 lossy blocks; 737,149 rows removed on recheck |

July index sizes: composite `(port_code, base_date_time)` B-tree **489 MB**; `geom` GiST **996 MB**; temporary `base_date_time` BRIN **216 kB**. The BRIN is created inside a transaction and rolled back. Its compact size did not translate into a faster one-hour scan on this layout. The before/after wall times also reflect cache warming: A has disk reads, B does not, so the 1.452/0.217 ratio is not a pure partition-pruning speedup.

## API load test

Run these commands in separate terminals with a dedicated backend on port 18080 and Redis DB 1. Full machine-readable values: [load result JSON](../benchmarks/results/load_2026-12-23.json); [printed table](../benchmarks/results/load_2026-12-23.txt).

```bash
cd backend
SERVER_PORT=18080 SPRING_DATA_REDIS_DATABASE=1 \
  ATLAS_RATELIMIT_VISITOR_LIMIT=10000 ./mvnw spring-boot:run
```

From the repository root in another terminal:

```bash
python3 benchmarks/load_test.py --base-url http://127.0.0.1:18080 \
  --redis-db 1 --requests 16 --concurrency 4 \
  --output-json benchmarks/results/load_2026-12-23.json
```

| Endpoint | Phase | N | QPS | P50 ms | P95 ms | P99 ms | Error % |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Playback | First pass | 16 | 205.56 | 15.39 | 30.21 | 30.21 | 0 |
| Playback | Repeat | 16 | 680.36 | 5.61 | 6.88 | 6.88 | 0 |
| Overview | First pass | 16 | 621.48 | 4.56 | 11.77 | 11.77 | 0 |
| Overview | Repeat | 16 | 1604.63 | 2.25 | 3.05 | 3.05 | 0 |
| Track | First pass | 16 | 464.23 | 4.66 | 19.78 | 19.78 | 0 |
| Track | Repeat | 16 | 1116.03 | 3.31 | 4.07 | 4.07 | 0 |

Playback and overview repeat requests can use warmed Redis responses. Track currently has no Redis response cache; its repeat phase reflects warmed database/JVM/filesystem state and run variation. A 16-sample P99 is the maximum observed request latency. Both phases ran sequentially on one laptop with a local database and no network distance, so these numbers do not establish a service-level target or internet throughput.

## Seed Compose and demo export validation

With images already downloaded and built, `docker compose down -v` followed by `/usr/bin/time -p docker compose up -d --no-build --wait` took **19.80 s** from empty Compose volumes on this Apple M5 host. PostGIS, Redis, backend and frontend reported healthy; the one-shot seed exited 0. It imported 52,500 AIS positions (17,500 per port), 1,455 vessels, 827 port calls and three daily metrics. The backend applied Flyway V1–V3. Through the frontend Nginx proxy, playback returned three populated frames for each port in the 2024-07-01 12:00–12:15 UTC window, and the analytics overview returned nonzero metrics. This time excludes initial image downloads and dependency installation and is a local measurement, not a guarantee for another host.

The seven-day export generated at `../atlas-transit-data/demo/atlas_demo_2024-07-01_07.sql.gz` contains 5,572,870 AIS positions, 3,098 vessels, 1,953 port calls and 21 daily metrics. The gzip integrity check and SHA-256 (`8e05e978519ef06836fd255e9efb364d98cc779d1400b3e4e559d24c73406ee0`) passed. A separate one-day export was imported into an empty migrated database and its four table counts matched the manifest: 768,472 AIS positions, 1,633 vessels, 897 port calls and three daily metrics, with no orphaned AIS vessel references. The full seven-day bundle was not imported locally because the host had only 14 GiB free on its internal disk during this check.
