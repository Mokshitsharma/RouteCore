#!/usr/bin/env python3
"""Downloads and converts a fixed sample of the 2021 Amazon Last Mile Routing Challenge.

    python3 scripts/amazon_routes.py [output folder, default data/amazon]

Writes 50 routes to <out>/dev and 200 to <out>/final, one small JSON file per route:
stops (station first, then by name), the driver's order, and the travel-time matrix in seconds.
Only the Python standard library is used. Any missing or damaged data stops the script.

Data: (c) Amazon.com, Inc. or its affiliates, CC BY-NC 4.0 (non-commercial use only).
https://registry.opendata.aws/amazon-last-mile-challenges/
"""
import hashlib
import json
import math
import random
import re
import sys
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

BASE = ("https://amazon-last-mile-challenges.s3.amazonaws.com/"
        "almrrc2021/almrrc2021-data-training/model_build_inputs/")
PART = 8 << 20
SEED = 2021
DEV_PER_CITY, FINAL_PER_CITY = 10, 40
CITIES = {"DAU": "Austin", "DBO": "Boston", "DCH": "Chicago", "DLA": "Los Angeles", "DSE": "Seattle"}
KEY = re.compile(rb'"(RouteID_[0-9a-f-]{36})": ')


def chunks(name):
    """The bytes of one file in the bucket, in order, eight parts at a time. Fails if a part is cut short."""
    with urllib.request.urlopen(urllib.request.Request(BASE + name, method="HEAD"), timeout=60) as r:
        size, etag = int(r.headers["Content-Length"]), r.headers["ETag"]

    def part(start):
        end = min(start + PART, size) - 1
        # If-Match: every part must come from the same version of the file
        req = urllib.request.Request(BASE + name, headers={"Range": f"bytes={start}-{end}", "If-Match": etag})
        for attempt in range(4):
            try:
                with urllib.request.urlopen(req, timeout=60) as r:
                    data = r.read()
                if r.status == 206 and len(data) == end - start + 1:
                    return data
            except OSError as e:
                print(f"{name} at {start}: {e}", file=sys.stderr)
            time.sleep(2 ** attempt)
        raise SystemExit(f"{name}: could not read bytes {start} to {end}")

    with ThreadPoolExecutor(8) as pool:
        for first in range(0, size, 8 * PART):
            yield from pool.map(part, range(first, min(first + 8 * PART, size), PART))


def pick(routes):
    """The same number of routes from each city, chosen before any travel time is read."""
    rnd = random.Random(SEED)
    chosen = {}
    for code, city in CITIES.items():
        ids = sorted(k for k, r in routes.items() if r["station_code"].startswith(code))
        for i, k in enumerate(rnd.sample(ids, DEV_PER_CITY + FINAL_PER_CITY)):
            chosen[k] = ("dev" if i < DEV_PER_CITY else "final", city)
    return chosen


def matrices(wanted):
    """Reads the 1.8 GB travel-time file as a stream and keeps only the wanted routes."""
    buf, current = b"", None
    for chunk in chunks("travel_times.json"):
        buf += chunk
        start = 0
        for m in KEY.finditer(buf):
            if current in wanted:
                yield current, json.loads(buf[start:m.start()].rstrip(b", \n"))
            current, start = m.group(1).decode(), m.end()
        # Drop what is done; an unwanted route only needs its last bytes, where a key may be cut in two
        buf = buf[start:] if current in wanted else buf[start:][-64:]
    if current in wanted:
        yield current, json.loads(buf.strip()[:-1])


def convert(key, city, route, actual, times):
    stops = route["stops"]
    stations = [s for s, v in stops.items() if v["type"] == "Station"]
    driver = sorted(actual, key=actual.get)
    if len(stations) != 1 or driver[0] != stations[0]:
        sys.exit(f"{key}: the driver's order does not start at the one station")
    if set(driver) != set(stops) or sorted(actual.values()) != list(range(len(stops))):
        sys.exit(f"{key}: the driver's order does not visit every stop once")
    names = stations + sorted(s for s in stops if s != stations[0])
    try:
        matrix = [[times[a][b] for b in names] for a in names]
    except KeyError as e:
        sys.exit(f"{key}: no travel time for stop {e}")
    if not all(isinstance(t, (int, float)) and math.isfinite(t) and t >= 0 for row in matrix for t in row):
        sys.exit(f"{key}: a travel time is not a valid number")
    return {"id": key, "city": city, "station": route["station_code"], "score": route["route_score"],
            "stops": names, "driver": driver, "seconds": matrix}


def main():
    out = Path(sys.argv[1] if len(sys.argv) > 1 else "data/amazon")
    routes = json.loads(b"".join(chunks("route_data.json")))
    actual = json.loads(b"".join(chunks("actual_sequences.json")))
    chosen = pick(routes)
    for split in ("dev", "final"):
        (out / split).mkdir(parents=True, exist_ok=True)
        if any((out / split).iterdir()):
            sys.exit(f"{out / split} is not empty")
    done = set()
    for key, times in matrices(chosen):
        split, city = chosen[key]
        data = convert(key, city, routes[key], actual[key]["actual"], times)
        (out / split / f"{key}.json").write_text(json.dumps(data))
        done.add(key)
    if done != set(chosen):
        sys.exit(f"No travel times for {sorted(set(chosen) - done)}")
    for split in ("dev", "final"):
        ids = sorted(k for k, v in chosen.items() if v[0] == split)
        print(split, len(ids), "routes, sha256 of the sorted ids:", hashlib.sha256("\n".join(ids).encode()).hexdigest()[:16])


if __name__ == "__main__":
    main()
