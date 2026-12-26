# AtlasTransit benchmark record template

## Environment and data

| Item | Value |
| --- | --- |
| UTC date | |
| Git commit and worktree status | |
| Host CPU, memory, OS | |
| Java, PostgreSQL, PostGIS, Redis versions | |
| Backend URL and JVM options | |
| AIS rows, partitions, tested date window | |
| Redis database, cache reset method | |
| Request count, concurrency, timeout | |

## SQL plans

Run `psql -X -d atlas_transit -f benchmarks/explain_plans.sql` and retain the full output.

| Case | Query and index path | Execution ms | Shared hit/read | Rows | Notes |
| --- | --- | ---: | --- | ---: | --- |
| A, pruning off | | | | | |
| B, pruning on | | | | | `Subplans Removed` or plan-time pruning evidence |
| B, spatial | | | | | State whether GiST was actually selected |
| C, before BRIN | | | | | |
| C, natural choice with BRIN | | | | | |
| C, forced BRIN bitmap path | | | | | Lossy blocks and index rechecks |

Record B-tree, GiST and BRIN index sizes. A versus B isolates partition pruning while retaining existing indexes. The forced BRIN case diagnoses BRIN behavior; do not present it as the optimizer's default choice.

## API load test

Run `benchmarks/load_test.py` against a backend configured with an isolated Redis database and visitor rate limit above the test volume. The script clears only `atlastransit:cache:*` keys in the selected Redis database. Both phases use the same request URLs and concurrency.

| Endpoint | Phase | N | QPS | P50 ms | P95 ms | P99 ms | Error % |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Playback | First pass | | | | | | |
| Playback | Repeat | | | | | | |
| Overview | First pass | | | | | | |
| Overview | Repeat | | | | | | |
| Track | First pass | | | | | | |
| Track | Repeat | | | | | | |

The track endpoint currently has no Redis response cache; its repeat phase measures repeatability, not a cache hit. P99 from a small sample is close to the maximum and is not a production SLO.

## Reproduction and limitations

- Exact commands and raw output paths:
- Deviations, warm filesystem cache, and background load:
- Interpretation supported by the measured plans and error rate:
