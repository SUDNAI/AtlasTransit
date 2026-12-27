# AtlasTransit · Port traffic replay and congestion analysis

[v0.1.1 release notes](docs/releases/v0.1.1.md) · [Security](SECURITY.md)

[简体中文](README.md) · [Offline replay](docs/assets/replay.html) · [Benchmark](docs/BENCHMARK.md) · [Docker results](docs/evidence/docker-2026-12-27.txt)

[Test guide (中文)](docs/CI.md) · [GitHub Actions workflow](.github/workflows/ci.yml)

**How much of a port call did a vessel spend waiting for a berth?** AtlasTransit combines historical AIS positions, speed over ground and port polygons to infer anchorage and berth stays. It covers Los Angeles / Long Beach, New York / New Jersey and Houston.

![Twelve hours of sampled AIS tracks across three US ports](docs/assets/ports.svg)

*Each panel shows 17,500 reports. Teal lines join consecutive reports from the same vessel up to 20 minutes apart. Orange dots mark each vessel’s last report. Each port has its own scale. All three samples have a gap from 14:25 to 14:30 UTC. Lines break across that interval.*

**Explore without a server.** Download [replay.html](docs/assets/replay.html) and open it locally. Drag the timeline or switch to the 15-minute window. This standalone viewer uses the bundled sample. The full application adds spatial queries, synchronized land playback and background jobs.

## Engineering decisions

| Question | Approach | Evidence |
| --- | --- | --- |
| How do you retrieve a short window from a large history? | Prune monthly partitions, filter by port and UTC time, then keep the last position per vessel per bucket. | [Schema](backend/src/main/resources/db/migration/V2__ais_positions_partitions.sql) · [SQL](backend/src/main/resources/mapper/PlaybackMapper.xml) |
| How do you separate anchorage from berthing? | Classify positions with PostGIS. A per-vessel state machine requires 30 minutes at low speed in an anchorage or 60 at a berth. | [Detector](backend/src/main/java/com/sunday/ais/analytics/engine/PortCallStateMachine.java) · [Tests](backend/src/test/java/com/sunday/ais/analytics/PortCallStateMachineTests.java) |
| What if Redis is unavailable? | Playback falls back to PostgreSQL on a cache read failure. A failed cache write still returns the query result. | [Cache](backend/src/main/java/com/sunday/ais/cache/CacheService.java) · [Failure test](backend/src/test/java/com/sunday/ais/cache/CacheServiceFallbackTests.java) |

Java 21 · Spring Boot · MyBatis · PostgreSQL/PostGIS · Redis · Python · Vue 3 · MapLibre · ECharts · Docker Compose

## Evidence and scope

- The historical local database held **71,536,065 positions** from June through August 2024. For a 30-minute Los Angeles query, partition pruning removed three subplans while preserving the 2,681-row count. The planner favored B-tree for a separate one-hour query. Forcing BRIN discarded 737,149 rows on recheck. [Raw plans](benchmarks/results/explain_2026-12-23.txt)
- The [API experiment](benchmarks/results/load_2026-12-23.json) used four threads and 16 requests per endpoint per phase on one laptop. Warm caches affect the timings. The measurements cannot establish production throughput.
- The included sample contains **52,500 positions, 1,455 vessel records and 827 inferred calls**. The [local Docker check](docs/evidence/docker-2026-12-27.txt) verified three populated sea and land frames, six corridors and four hubs per port using cached images and locally built assets. A fresh online image build remains unverified.

## Dashboard in the browser

![July 1, 2024 congestion by port, vessel mix and sea–land indicators](docs/assets/analytics.png)

With one day of data, the dashboard compares ports with bars and flags insufficient data for lagged correlation. The browser test checks each score against the API and exercises pause, frame stepping and port switching. [Local run](docs/evidence/browser-2026-12-27.txt) · [Reproduce the 64 tests and browser checks](docs/CI.md)

## Run locally

Use Docker with Compose v2 supporting `--wait`. The first build requires network access. Apple Silicon needs amd64 emulation for PostGIS. Check the project name and ports for conflicts.

```sh
docker compose -p atlastransit-p0 up -d --build --wait
python3 scripts/verify_demo.py --live 28081
```

Open [the local workbench](http://127.0.0.1:28081). Select USLAX, 2024-07-01 12:00–12:15 UTC and 300-second buckets. Set both analytics dates to July 1. Run `docker compose -p atlastransit-p0 stop` to stop the demo and keep its volumes. [Setup and tests](docs/REPRODUCE.md) · [Frontend](frontend/README.md)

NOAA / USCG observations underpin the vessel tracks. The default land series is calibrated from maritime inputs, so it cannot independently establish causality. The sample covers 12 hours of tracks and one day of summaries. This tool is for retrospective analysis only. See [data provenance](DATA_NOTICE.md). No software license has been selected.
