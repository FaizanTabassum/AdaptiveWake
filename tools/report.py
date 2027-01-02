#!/usr/bin/env python3
"""Inspect local watch logs without uploading sensor readings."""
import argparse
import csv
import math
from collections import Counter
from datetime import datetime, timezone
from statistics import median
from pathlib import Path


STAGES = ("AWAKE", "LIGHT", "DEEP", "REM")
SAMSUNG = dict(zip(("40001", "40002", "40003", "40004"), STAGES))
EPOCH = 30_000


def samsung_stages(stream):
    """Read a Samsung sleep_stage CSV, tolerating the export preamble and trailing commas."""
    rows = csv.reader(stream)
    for fields in rows:
        fields = [v.strip().lstrip("\ufeff").split(".")[-1] for v in fields]
        if {"stage", "start_time", "end_time"} <= set(fields):
            break
    else:
        raise ValueError("Expected a Samsung sleep_stage CSV with start_time, end_time and stage")

    def timestamp(value):
        value = value.strip()
        if value.isdigit() and len(value) == 13:
            return int(value)
        # Samsung exports use UTC text with time_offset for local display only.
        dt = datetime.fromisoformat(value.replace("Z", "+00:00"))
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return round(dt.timestamp() * 1000)

    for values in rows:
        if not any(values):
            continue
        row = dict(zip(fields, values))
        stage = row.get("stage", "").strip().upper()
        stage = SAMSUNG.get(stage, stage)
        if stage not in STAGES:
            continue
        start, end = (timestamp(row.get(key, "")) for key in ("start_time", "end_time"))
        if start >= end:
            raise ValueError("Samsung stage end must follow its start")
        yield start, end, stage


def compare(stages, reference, pick):
    # Each watch timestamp closes a 30 s interval. Count exact common time, even for split epochs.
    low, high = min(stages) - EPOCH, max(stages)
    intervals = sorted(set((a, b, s) for a, b, s in reference if a < high and b > low))
    if any(curr[0] < prev[1] for prev, curr in zip(intervals, intervals[1:])):
        raise ValueError("Overlapping Samsung stages. Select a single sleep recording.")
    common, matches = Counter(), Counter()
    index = 0
    for end, stage in sorted(stages.items()):
        if stage not in STAGES:
            continue
        while index < len(intervals) and intervals[index][1] <= end - EPOCH:
            index += 1
        for j in range(index, len(intervals)):
            a, b, label = intervals[j]
            if a >= end:
                break
            duration = min(b, end) - max(a, end - EPOCH)
            common[label] += duration
            if label == stage:
                matches[label] += duration
    total = sum(common.values())
    if not total:
        raise ValueError("No scored overlap. Check the recording date and UTC timestamps.")
    lines = [f"Samsung Health agreement  {sum(matches.values()) / total:.1%} over {total / 60000:.1f} min",
             "Both systems estimate stages. Agreement does not measure accuracy."]
    for label in STAGES:
        if common[label]:
            lines.append(f"  Samsung {label.lower()}  {matches[label] / common[label]:.1%} matched")
    if pick is not None:
        at = next((label for a, b, label in intervals if a <= pick < b), "unscored")
        lines.append(f"Samsung stage at light sleep candidate  {at}")
    return lines


def summarize(stream, reference=None):
    counts = Counter()
    previous, gaps = {}, Counter()
    duration = 0
    start = battery = reason = None
    sensors = []
    stages = {}
    variability = []
    taps = set()
    origin = pick = None
    for row in csv.DictReader(stream):
        # A process kill can leave the final CSV line partially written.
        if row.get("detail") is None:
            continue
        kind = row["event"]
        t = int(row["elapsed_ms"])
        duration = max(duration, t)
        if kind == "start":
            start = row["battery_pct"]
            origin = int(row["unix_ms"])
        if kind == "stage":
            stamp = int(row["unix_ms"])
            if origin is None or stamp != origin + (len(stages) + 1) * EPOCH:
                raise ValueError("Missing or duplicate Pulse lab windows")
            stages[stamp] = row["detail"].split(" ")[0]
        if kind == "rmssd":
            variability.append(float(row["detail"]))
        if kind == "awake":
            taps.add(t // EPOCH)
        if kind == "candidate":
            pick = int(row["unix_ms"])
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
    if stages:
        known = sum(value in STAGES for value in stages.values())
        lines.append(f"Stages scored  {known}/{len(stages)} ({known / len(stages):.1%})")
        if variability:
            lines.append(f"Median RMSSD  {median(variability):.1f} ms over {len(variability)} windows")
        if taps:
            marked = [stages.get(origin + (i + 1) * EPOCH) for i in taps]
            scored = [s for s in marked if s in STAGES]
            if scored:
                lines.append(f"Awake checks  {scored.count('AWAKE')}/{len(scored)} matched")
            if len(taps) > len(scored):
                lines.append(f"Awake checks  {len(taps)-len(scored)} unscored")
        if pick is not None:
            lines.append(f"Light sleep candidate  {datetime.fromtimestamp(pick/1000, timezone.utc).isoformat()}")
        if reference is not None:
            lines.extend(compare(stages, reference, pick))
        if not counts:
            return "\n".join(lines)
    elif reference is not None:
        raise ValueError("No Pulse lab stages to compare")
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
    parser.add_argument("--samsung", type=Path, help="Optional Samsung Health sleep_stage CSV")
    args = parser.parse_args()
    try:
        reference = None
        if args.samsung:
            with args.samsung.open(encoding="utf-8-sig", newline="") as exported:
                reference = list(samsung_stages(exported))
        with args.file.open(encoding="utf-8-sig", newline="") as stream:
            print(summarize(stream, reference))
    except (OSError, ValueError, csv.Error) as error:
        parser.error(str(error))
