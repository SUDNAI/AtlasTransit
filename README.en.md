# AtlasTransit · Port traffic replay and congestion analysis

[简体中文](README.md) · [Run locally](#run-locally) · [Offline tracks](docs/assets/replay.html) · [Engineering notes](docs/ENGINEERING.md) · [v0.1.1](docs/releases/v0.1.1.md)

**How long did a vessel wait before berthing?** AtlasTransit combines historical AIS positions, speed over ground and port geofences. Replay arrivals at Los Angeles / Long Beach and compare anchorage and berth stays with New York / New Jersey and Houston.

![Pixel vessels moving through Los Angeles and Long Beach as the timeline advances](docs/assets/pixel-replay.gif)

*Recorded in the 16-bit workbench at USLAX on July 1, 2024. Vessel motion is interpolated between time buckets. The GIF samples playback frames and should not be used to estimate speed.*

**Try the tracks without a server.** Download [replay.html](docs/assets/replay.html), open it in a browser and drag the timeline. This preview shows sampled tracks for three ports. [Run the workbench](#run-locally) for pixel vessels, map themes and synchronized land traffic.

## Two views of the same harbor

Under 海陆回放, choose 海运 and select **16-BIT** in the top bar. Select **专业图** to return to the chart below. Both themes use the same positions and timeline. The browser remembers your preference. [Watch the switch](docs/assets/theme-switch.gif) · [Sprite code](frontend/src/utils/pixelSprites.ts)

![Chart view with vessels, tracks and port geofences](docs/assets/professional-map.png)

## From the harbor to road and rail

Choose 海陆全景 to follow vessels, freight corridors and hubs on one clock. Historical AIS reports supply the maritime positions. The default land series uses maritime indicators and assumed delays. It supports scenario comparisons and cannot establish why real roads became congested.

![Synchronized replay of vessel traffic, roads, rail links and hubs](docs/assets/sea-land.gif)

*Basemap © Esri and its providers. Road and rail data include © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). [Provenance and limits](DATA_NOTICE.md)*

## Dashboard in the browser

![July 1, 2024 congestion by port, vessel mix and sea–land indicators](docs/assets/analytics.png)

With one day of data, the dashboard compares ports with bars and flags insufficient data for lagged correlation. The browser test checks each score against the API and exercises pause, frame stepping and port switching. [Local run](docs/evidence/browser-2026-12-27.txt) · [Reproduce the 64 tests and browser checks](docs/CI.md)

## Sample coverage

![Twelve hours of sampled AIS tracks across three US ports](docs/assets/ports.svg)

*Each panel shows 17,500 reports. Teal lines join consecutive reports from the same vessel up to 20 minutes apart. Orange dots mark each vessel’s last report. Each port has its own scale. All three samples have a gap from 14:25 to 14:30 UTC. Lines break across that interval.*

## Architecture

![Python loads AIS into PostgreSQL. Bucketed playback and geofence detection feed the Spring Boot API and Vue client.](docs/assets/architecture.svg)

Playback keeps the last fix per vessel in each time bucket. The port call detector reads ordered fixes directly so display sampling does not change the measured stay. [Worked example of a 100-minute visit with 90 classified minutes](docs/ENGINEERING.md)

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

## Automated checks

[The v0.1.1 CI run](https://github.com/SUDNAI/AtlasTransit/actions/runs/52088210634) passed 23 frontend tests, 26 Java unit tests and 15 Python tests. An Ubuntu runner built the Docker images from source. Chromium verified pause, rewind, frame stepping, port switching and dashboard scores.

The demo includes **52,500 positions, 1,455 vessel records and 827 inferred calls**. The 15-minute check covers three sea and land frames, six corridors and four hubs per port. CI blocks external tiles and does not benchmark the full historical database.

[Workflow](.github/workflows/ci.yml) · [Test guide](docs/CI.md) · [Local Docker results](docs/evidence/docker-2026-12-27.txt) · [Security](SECURITY.md)

## Run locally

Use Docker with Compose v2 supporting `--wait`. The first build requires network access. Apple Silicon needs amd64 emulation for PostGIS. Check the project name and ports for conflicts.

```sh
docker compose -p atlastransit-p0 up -d --build --wait
python3 scripts/verify_demo.py --live 28081
```

Open [the local workbench](http://127.0.0.1:28081). Select USLAX, 2024-07-01 12:00–12:15 UTC and 300-second buckets. Select **16-BIT** for pixel mode. Set both analytics dates to July 1. Run `docker compose -p atlastransit-p0 stop` to stop the demo and keep its volumes. [Setup and tests](docs/REPRODUCE.md) · [Frontend](frontend/README.md)

NOAA / USCG observations underpin the vessel tracks. The default land series is calibrated from maritime inputs, so it cannot independently establish causality. The sample covers 12 hours of tracks and one day of summaries. This tool is for retrospective analysis only. See [data provenance](DATA_NOTICE.md). No software license has been selected.
