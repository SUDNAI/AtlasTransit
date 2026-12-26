#!/usr/bin/env python3
"""Download NOAA's reliable 2024 daily AIS ZIP files with resume and checks."""

from __future__ import annotations

import argparse
import os
import json
import subprocess
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import date, datetime, timedelta, timezone
from pathlib import Path


SOURCE_BASE = "https://coast.noaa.gov/htdata/CMSP/AISDataHandler/2024"
DEFAULT_OUTPUT = Path(os.environ.get("AEROMARINE_DOWNLOAD_ROOT") or Path(__file__).resolve().parents[2] / "atlas-transit-data") / Path("raw/noaa/legacy-2024")


def remote_size(url: str) -> int:
    result = subprocess.run(
        ["curl", "-sSIL", "--http2", "--max-time", "30", url],
        check=True,
        capture_output=True,
        text=True,
    )
    sizes = [
        int(line.split(":", 1)[1].strip())
        for line in result.stdout.splitlines()
        if line.lower().startswith("content-length:")
    ]
    if not sizes or max(sizes) <= 0:
        raise RuntimeError(f"No Content-Length returned for {url}")
    return max(sizes)


def download_one(output_dir: Path, day: date) -> dict[str, object]:
    filename = f"AIS_{day:%Y_%m_%d}.zip"
    url = f"{SOURCE_BASE}/{filename}"
    target = output_dir / filename
    partial = output_dir / f".{filename}.part"
    expected = remote_size(url)

    if target.exists() and target.stat().st_size == expected:
        return {"filename": filename, "bytes": expected, "status": "existing"}

    subprocess.run(
        [
            "curl", "--fail", "--silent", "--show-error", "--location", "--http2",
            "--connect-timeout", "20", "--max-time", "1800",
            "--retry", "8", "--retry-delay", "3", "--retry-all-errors",
            "--continue-at", "-", "--output", str(partial), url,
        ],
        check=True,
    )
    actual = partial.stat().st_size
    if actual != expected:
        raise RuntimeError(f"Size mismatch for {filename}: {actual} != {expected}")
    partial.replace(target)
    return {"filename": filename, "bytes": expected, "status": "downloaded"}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--start", type=date.fromisoformat, default=date(2024, 1, 1))
    parser.add_argument("--end", type=date.fromisoformat, default=date(2024, 12, 31))
    parser.add_argument("--workers", type=int, default=2)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    args = parser.parse_args()
    if args.end < args.start:
        raise SystemExit("--end must be on or after --start")
    args.output.mkdir(parents=True, exist_ok=True)

    days = []
    cursor = args.start
    while cursor <= args.end:
        days.append(cursor)
        cursor += timedelta(days=1)

    results: list[dict[str, object]] = []
    failures: list[dict[str, str]] = []
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        futures = {pool.submit(download_one, args.output, day): day for day in days}
        for future in as_completed(futures):
            day = futures[future]
            filename = f"AIS_{day:%Y_%m_%d}.zip"
            try:
                result = future.result()
                results.append(result)
                print(f"{result['status']}: {filename} ({result['bytes']} bytes)", flush=True)
            except Exception as exc:
                failures.append({"filename": filename, "error": str(exc)})
                print(f"failed: {filename}: {exc}", flush=True)

    manifest = {
        "dataset": "NOAA/USCG Nationwide AIS 2024 daily CSV archives",
        "sourceBase": SOURCE_BASE,
        "license": "CC0 1.0 Universal",
        "timeBasis": "UTC",
        "format": "Daily ZIP containing CSV broadcast points",
        "retrievedAt": datetime.now(timezone.utc).isoformat(),
        "start": args.start.isoformat(),
        "end": args.end.isoformat(),
        "expectedFileCount": len(days),
        "completedFileCount": len(results),
        "failedFileCount": len(failures),
        "files": sorted(results, key=lambda row: str(row["filename"])),
        "failures": sorted(failures, key=lambda row: row["filename"]),
    }
    (args.output / "legacy-download-manifest.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8"
    )
    if failures:
        raise SystemExit(f"{len(failures)} files failed; rerun the same command to resume")


if __name__ == "__main__":
    main()
