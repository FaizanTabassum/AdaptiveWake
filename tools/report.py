#!/usr/bin/env python3
"""Inspect local watch logs without uploading sensor readings."""
import argparse
import csv
import math
from collections import Counter
from pathlib import Path


def summarize(stream):
    counts = Counter()
    previous, gaps = {}, Counter()
    duration = 0
    start = battery = reason = None
    sensors = []
    for row in csv.DictReader(stream):
        # A process kill can leave the final CSV line partially written.
        if row.get("detail") is None:
            continue
        kind = row["event"]
        t = int(row["elapsed_ms"])
        duration = max(duration, t)
        if kind == "start":
            start = row["battery_pct"]
        if row["battery_pct"]:
            battery = int(row["battery_pct"])
        if kind == "sensor":
            sensors.append(row["detail"])
        if kind == "stop":
            reason = row["detail"]
        if kind == "heart":
            bpm = float(row["bpm"])
            if int(row["accuracy"]) <= 0 or not math.isfinite(bpm) or bpm < 1:
                continue
        if kind in ("motion", "heart"):
            counts[kind] += 1
            gaps[kind] = max(gaps[kind], t - previous.get(kind, 0))
            previous[kind] = t
    lines = [f"Duration {duration/1000:.1f} s  |  {reason or 'incomplete (no stop marker)'}"]
    lines.extend(sensors)
    if start and battery is not None:
        lines.append(f"Battery {start}% to {battery}%")
    for kind, label in (("motion", "Motion"), ("heart", "Valid heart rate")):
        if not counts[kind]:
            lines.append(f"{label}  no readings")
            continue
        gap = max(gaps[kind], duration - previous[kind])
        unit = "reading" if counts[kind] == 1 else "readings"
        lines.append(f"{label}  {counts[kind]} {unit}  |  longest interval {gap/1000:.1f} s")
    return "\n".join(lines)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("file", type=Path)
    args = parser.parse_args()
    with args.file.open(encoding="utf-8", newline="") as stream:
        print(summarize(stream))
