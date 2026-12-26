#!/usr/bin/env python3
"""Download NOAA 2024 daily AIS GeoParquet files with resumable transfers."""

from __future__ import annotations

import argparse
import os
import json
import subprocess
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import date, datetime, timezone, timedelta
from pathlib import Path


SOURCE_BASE = "https://ocmgeodatastor1.blob.core.windows.net/marinecadastre/ais2024"
# The public endpoint is unreliable for larger ranges in this network.
# 1 MiB is slower but has been observed to complete consistently.
CHUNK_BYTES = 1 * 1024 * 1024


def remote_size(url: str) -> int:
    result = subprocess.run(
        ["curl", "-sSIL", "--max-time", "30", url],
        check=True,
        capture_output=True,
        text=True,
    )
    sizes = []
    for line in result.stdout.splitlines():
        if line.lower().startswith("content-length:"):
            sizes.append(int(line.split(":", 1)[1].strip()))
    if not sizes or max(sizes) <= 0:
        raise RuntimeError(f"No Content-Length returned for {url}")
    return max(sizes)


def download_one(output_dir: Path, filename: str) -> tuple[str, int, str]:
    url = f"{SOURCE_BASE}/{filename}"
    target = output_dir / filename
    partial = output_dir / f".{filename}.part"
    chunk = output_dir / f".{filename}.chunk"
    expected = remote_size(url)
    current = target.stat().st_size if target.exists() else 0
    if current == expected:
        return filename, expected, "existing"

    # Download in explicit HTTP Range chunks. The endpoint honors Range
    # requests, while long single-stream transfers can be closed early.
    if not partial.exists() and 0 < current < expected:
        target.replace(partial)
    if partial.exists():
        completed = partial.stat().st_size
        if completed > expected:
            completed = 0
            with partial.open("wb"):
                pass
        aligned = completed - (completed % CHUNK_BYTES)
        if aligned != completed:
            with partial.open("r+b") as handle:
                handle.truncate(aligned)
            completed = aligned
    else:
        completed = 0

    while completed < expected:
        end = min(completed + CHUNK_BYTES, expected) - 1
        # A cache layer can replay a previously truncated response for the
        # same URL. Give every retry a fresh URL while keeping the byte range.
        for attempt in range(12):
            chunk_url = f"{url}?rangeStart={completed}&attempt={time.time_ns()}"
            try:
                subprocess.run(
                    [
                        "curl", "--fail", "--silent", "--show-error", "--location", "--http1.1",
                        "--connect-timeout", "20", "--max-time", "90",
                        "-H", f"Range: bytes={completed}-{end}",
                        "--output", str(chunk), chunk_url,
                    ],
                    check=True,
                )
                break
            except subprocess.CalledProcessError:
                if attempt == 11:
                    raise
                time.sleep(2)
        received = chunk.stat().st_size
        expected_chunk = end - completed + 1
        if received != expected_chunk:
            raise RuntimeError(
                f"Chunk size mismatch for {filename}: {received} != {expected_chunk}"
            )
        with chunk.open("rb") as source, partial.open("ab") as destination:
            while buffer := source.read(1024 * 1024):
                destination.write(buffer)
        completed += received
        try:
            chunk.unlink()
        except FileNotFoundError:
            pass

    actual = partial.stat().st_size
    if actual != expected:
        raise RuntimeError(f"Size mismatch for {filename}: {actual} != {expected}")
    partial.replace(target)
    return filename, expected, "downloaded"


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--output",
        type=Path,
        default=Path(os.environ.get("AEROMARINE_DOWNLOAD_ROOT") or Path(__file__).resolve().parents[2] / "atlas-transit-data") / Path("raw/noaa/ais2024"),
    )
    parser.add_argument("--workers", type=int, default=4)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)

    filenames = [
        f"ais-{date(2024, 1, 1) + timedelta(days=offset):%Y-%m-%d}.parquet"
        for offset in range(366)
    ]
    results: list[dict[str, object]] = []
    failures: list[dict[str, str]] = []
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        futures = {pool.submit(download_one, args.output, name): name for name in filenames}
        for future in as_completed(futures):
            filename = futures[future]
            try:
                name, size, status = future.result()
                results.append({"filename": name, "bytes": size, "status": status})
                print(f"{status}: {name} ({size} bytes)", flush=True)
            except Exception as exc:  # keep other days progressing
                failures.append({"filename": filename, "error": str(exc)})
                print(f"failed: {filename}: {exc}", flush=True)

    manifest = {
        "dataset": "NOAA/USCG Nationwide AIS 2024 daily broadcast points",
        "sourceBase": SOURCE_BASE,
        "license": "CC0 1.0 Universal",
        "timeBasis": "UTC",
        "format": "GeoParquet 1.0.0, WGS84, nearest whole minute",
        "retrievedAt": datetime.now(timezone.utc).isoformat(),
        "expectedFileCount": len(filenames),
        "completedFileCount": len(results),
        "failedFileCount": len(failures),
        "files": sorted(results, key=lambda row: str(row["filename"])),
        "failures": sorted(failures, key=lambda row: row["filename"]),
    }
    (args.output / "download-manifest.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8"
    )
    if failures:
        raise SystemExit(f"{len(failures)} files failed; rerun the same command to resume")


if __name__ == "__main__":
    main()
