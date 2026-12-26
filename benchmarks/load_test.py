#!/usr/bin/env python3
"""Benchmark first-pass and Redis-hit API latency with identical request sets.

Use a dedicated backend Redis database. The script deletes only
``atlastransit:cache:*`` keys in that database before the first pass.
"""

from __future__ import annotations

import argparse
import json
import math
import platform
import subprocess
import sys
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, urlopen


def arguments():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default="http://127.0.0.1:18080")
    parser.add_argument("--start", default="2024-07-01T12:00:00Z")
    parser.add_argument("--mmsi", type=int, default=367625810)
    parser.add_argument("--requests", type=int, default=16)
    parser.add_argument("--concurrency", type=int, default=4)
    parser.add_argument("--timeout", type=float, default=30)
    parser.add_argument("--redis-cli", default="redis-cli")
    parser.add_argument("--redis-host", default="127.0.0.1")
    parser.add_argument("--redis-port", type=int, default=6379)
    parser.add_argument("--redis-db", type=int, default=1)
    parser.add_argument("--output-json", type=Path)
    args = parser.parse_args()
    if not 1 <= args.requests <= 28 or args.concurrency < 1 or args.timeout <= 0:
        parser.error("Require 1 <= --requests <= 28, --concurrency >= 1, --timeout > 0")
    try:
        args.start_time = datetime.fromisoformat(args.start.replace("Z", "+00:00"))
    except ValueError:
        parser.error("--start must be a UTC ISO-8601 timestamp")
    if args.start_time.utcoffset() != timedelta(0):
        parser.error("--start must use UTC")
    return args


def redis_command(args, *command):
    return subprocess.run(
        [args.redis_cli, "-h", args.redis_host, "-p", str(args.redis_port),
         "-n", str(args.redis_db), *command],
        capture_output=True, text=True, check=True,
    ).stdout.strip()


def clear_benchmark_cache(args):
    if redis_command(args, "PING") != "PONG":
        raise RuntimeError("Redis did not answer PONG")
    keys = redis_command(args, "--scan", "--pattern", "atlastransit:cache:*").splitlines()
    for offset in range(0, len(keys), 200):
        redis_command(args, "DEL", *keys[offset:offset + 200])
    return len(keys)


def iso(value):
    return value.astimezone(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")


def request_paths(args):
    paths = {"playback": [], "overview": [], "track": []}
    for index in range(args.requests):
        window = args.start_time + timedelta(minutes=5 * index)
        playback = urlencode({
            "start": iso(window), "end": iso(window + timedelta(minutes=15)),
            "bucketSeconds": 300,
        })
        paths["playback"].append("/api/v1/ports/USLAX/playback?" + playback)
        day = (args.start_time + timedelta(days=index)).date().isoformat()
        paths["overview"].append("/api/v1/analytics/overview?" + urlencode({"start": day, "end": day}))
        track = urlencode({
            "start": iso(window), "end": iso(window + timedelta(hours=2)),
            "portCode": "USLAX", "zoom": 12,
        })
        paths["track"].append(f"/api/v1/vessels/{args.mmsi}/track?" + track)
    return paths


def fetch(base_url, path, timeout):
    start = time.perf_counter()
    try:
        with urlopen(Request(base_url + path, headers={"Accept": "application/json"}),
                     timeout=timeout) as response:
            body = response.read()
            payload = json.loads(body)
            error = None if response.status == 200 and payload.get("code") == "OK" else (
                f"HTTP {response.status}: {payload.get('code')}")
    except (HTTPError, URLError, TimeoutError, OSError, ValueError) as exc:
        body = b""
        error = str(exc)
    return {"latency_ms": (time.perf_counter() - start) * 1000,
            "bytes": len(body), "error": error}


def percentile(samples, fraction):
    ordered = sorted(samples)
    return ordered[max(0, math.ceil(fraction * len(ordered)) - 1)]


def run_phase(args, paths):
    started = time.perf_counter()
    with ThreadPoolExecutor(max_workers=args.concurrency) as pool:
        futures = [pool.submit(fetch, args.base_url.rstrip("/"), path, args.timeout)
                   for path in paths]
        samples = [future.result() for future in as_completed(futures)]
    elapsed = time.perf_counter() - started
    latencies = [sample["latency_ms"] for sample in samples]
    failures = [sample["error"] for sample in samples if sample["error"]]
    return {"requests": len(samples), "wall_seconds": round(elapsed, 3),
            "qps": round(len(samples) / elapsed, 2),
            "p50_ms": round(percentile(latencies, 0.50), 2),
            "p95_ms": round(percentile(latencies, 0.95), 2),
            "p99_ms": round(percentile(latencies, 0.99), 2),
            "error_rate_pct": round(100 * len(failures) / len(samples), 2),
            "bytes": sum(sample["bytes"] for sample in samples),
            "errors": failures[:5]}


def main():
    args = arguments()
    with urlopen(args.base_url.rstrip("/") + "/actuator/health", timeout=args.timeout) as response:
        if json.load(response).get("status") != "UP":
            raise RuntimeError("Backend health is not UP")
    paths = request_paths(args)
    cleared = clear_benchmark_cache(args)
    print(f"Cleared {cleared} cache keys in Redis database {args.redis_db}.", flush=True)
    results = {}
    for endpoint, endpoint_paths in paths.items():
        results[endpoint] = {}
        for phase in ("first_pass", "repeat"):
            results[endpoint][phase] = run_phase(args, endpoint_paths)
            print(f"{endpoint} {phase}: {results[endpoint][phase]['requests']} requests", flush=True)

    print("\n| Endpoint | Phase | N | QPS | P50 ms | P95 ms | P99 ms | Error % |")
    print("| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |")
    for endpoint, phases in results.items():
        for phase, result in phases.items():
            print(f"| {endpoint} | {phase} | {result['requests']} | {result['qps']} | "
                  f"{result['p50_ms']} | {result['p95_ms']} | {result['p99_ms']} | "
                  f"{result['error_rate_pct']} |")
    record = {"timestamp_utc": datetime.now(timezone.utc).isoformat(),
              "system": platform.platform(), "base_url": args.base_url,
              "requests_per_endpoint_phase": args.requests,
              "concurrency": args.concurrency, "redis_db": args.redis_db,
              "start": args.start, "mmsi": args.mmsi,
              "cache_keys_cleared": cleared, "results": results}
    if args.output_json:
        args.output_json.parent.mkdir(parents=True, exist_ok=True)
        args.output_json.write_text(json.dumps(record, indent=2) + "\n", encoding="utf-8")
    return 1 if any(result["errors"] for phases in results.values() for result in phases.values()) else 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (RuntimeError, subprocess.CalledProcessError, OSError) as exc:
        print(f"Benchmark failed: {exc}", file=sys.stderr)
        raise SystemExit(2)
