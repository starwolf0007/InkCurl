#!/usr/bin/env python3
"""Compare two Macrobenchmark JSON files from the same device.

Lower is better for every metric this suite records (times, frame durations,
memory). This script never invents missing numbers.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path


def load(path: Path) -> dict:
    with path.open(encoding="utf-8") as handle:
        return json.load(handle)


def metric_medians(benchmark: dict) -> dict[str, float]:
    metrics = benchmark.get("metrics") or {}
    sampled = benchmark.get("sampledMetrics") or {}
    out: dict[str, float] = {}
    for name, payload in {**metrics, **sampled}.items():
        if isinstance(payload, dict) and "median" in payload:
            out[name] = float(payload["median"])
    return out


def index_benchmarks(data: dict) -> dict[str, dict[str, float]]:
    indexed: dict[str, dict[str, float]] = {}
    for bench in data.get("benchmarks") or []:
        name = bench.get("name") or "unknown"
        indexed[name] = metric_medians(bench)
    return indexed


def context_device(data: dict) -> str:
    context = data.get("context") or {}
    build = context.get("build") or {}
    return str(build.get("model") or build.get("device") or "unknown-device")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("--threshold", type=float, default=10.0, help="Percent regression threshold")
    args = parser.parse_args()

    baseline = load(args.baseline)
    candidate = load(args.candidate)
    base_device = context_device(baseline)
    cand_device = context_device(candidate)
    if base_device != cand_device:
        print(f"WARNING: device mismatch: {base_device} vs {cand_device}", file=sys.stderr)

    base_idx = index_benchmarks(baseline)
    cand_idx = index_benchmarks(candidate)
    names = sorted(set(base_idx) | set(cand_idx))
    regressions = 0

    print(f"{'benchmark':<48} {'metric':<28} {'baseline':>12} {'candidate':>12} {'delta%':>8} status")
    for name in names:
        if name not in base_idx:
            print(f"{name:<48} {'-':<28} {'missing':>12} {'present':>12} {'':>8} missing-baseline")
            continue
        if name not in cand_idx:
            print(f"{name:<48} {'-':<28} {'present':>12} {'missing':>12} {'':>8} missing-candidate")
            continue
        metrics = sorted(set(base_idx[name]) | set(cand_idx[name]))
        for metric in metrics:
            if metric not in base_idx[name] or metric not in cand_idx[name]:
                print(f"{name:<48} {metric:<28} {'':>12} {'':>12} {'':>8} missing-metric")
                continue
            before = base_idx[name][metric]
            after = cand_idx[name][metric]
            delta = 0.0 if before == 0 else ((after - before) / before) * 100.0
            status = "ok"
            if delta > args.threshold:
                status = "REGRESSED"
                regressions += 1
            elif delta < -args.threshold:
                status = "improved"
            print(f"{name:<48} {metric:<28} {before:12.3f} {after:12.3f} {delta:8.2f} {status}")

    return 1 if regressions else 0


if __name__ == "__main__":
    sys.exit(main())
