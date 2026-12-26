#!/usr/bin/env python3
"""Check the published sample offline, or exercise an explicit local demo over GET."""
import argparse
import gzip
import hashlib
import json
import re
from collections import Counter
from pathlib import Path
from urllib.request import HTTPRedirectHandler, ProxyHandler, build_opener

ROOT = Path(__file__).resolve().parents[1]
PORTS = {"USLAX", "USHOU", "USNYC"}
EXPECTED = {"vessels": 1455, "ais_positions": 52500, "port_calls": 827,
            "port_daily_metrics": 3, "land_daily_metrics": 3,
            "land_corridor_metrics": 2592, "land_hub_metrics": 1728}
DIGEST = "9c763da45afa3537373d0ffb7e7f34890103cb79bcbac1f39fafc7e08905b4f0"


def require(ok, message):
    if not ok:
        raise ValueError(message)


def offline():
    seed = ROOT / "scripts/etl/seed_sample.sql.gz"
    require(hashlib.sha256(seed.read_bytes()).hexdigest() == DIGEST, "Unexpected seed checksum")
    files = (ROOT / "backend/src/main/resources/db/migration").glob("V*__*.sql")
    require(sorted(int(f.name[1:].split("__")[0]) for f in files) == list(range(1, 7)),
            "Review Flyway versions and update the demo contract")
    counts, points = Counter(), Counter()
    table = None
    with gzip.open(seed, "rt", encoding="utf-8") as sql:
        for line in sql:
            if line.startswith("INSERT INTO "):
                table = line.split()[2]
                counts[table] += 1
            if table == "ais_positions" and line.startswith("VALUES "):
                points[re.search(r"'([A-Z]{5})'", line)[1]] += 1
    require(counts == EXPECTED, f"Unexpected seed row counts: {counts}")
    require(points == {code: 17500 for code in PORTS}, f"Unexpected port counts: {points}")
    print("OK  V1–V6, SHA-256, seed rows", dict(counts))


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def live(port):
    require(1 <= port <= 65535, "Invalid web port")
    opener = build_opener(ProxyHandler({}), NoRedirect())

    def get(path):
        with opener.open(f"http://127.0.0.1:{port}/api/v1/{path}", timeout=20) as response:
            result = json.load(response)
        require(result.get("code") == "OK", f"API error on {path}")
        return result["data"]

    overview = get("analytics/overview?start=2024-07-01&end=2024-07-01")
    require({p["portCode"] for p in overview["ports"] if p["avgDailyActiveVessels"] > 0} == PORTS,
            "Expected three populated port summaries")
    window = "start=2024-07-01T12:00:00Z&end=2024-07-01T12:15:00Z&bucketSeconds=300"
    for code in sorted(PORTS):
        data = get(f"ports/{code}/playback?{window}")
        frames = data["frames"]
        require(len(frames) == 3 and all(f["points"] for f in frames), f"{code}: missing frames")
        net = get(f"ports/{code}/land/network")
        require(len(net["corridors"]["features"]) == 6 and len(net["hubs"]["features"]) == 4,
                f"{code}: incomplete land network")
        land = get(f"ports/{code}/land/playback?{window}")["frames"]
        require(len(land) == 3 and all(f["corridors"] and f["hubs"] for f in land),
                f"{code}: missing land playback")
        print(f"OK  {code}: 3 populated frames, 6 corridors, 4 hubs")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--live", type=int, metavar="WEB_PORT", help="Also test localhost via Nginx")
    args = parser.parse_args()
    try:
        offline()
        if args.live is not None:
            live(args.live)
    except (OSError, ValueError, KeyError, TypeError) as error:
        raise SystemExit(f"FAIL  {error}")
