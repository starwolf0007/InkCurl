#!/usr/bin/env python3
"""Compare two InkCurl Performance Lab benchmark result files.

Usage:
    compare_benchmarks.py BASELINE CANDIDATE [--threshold PCT]
                          [--md-out PATH] [--json-out PATH]
                          [--baseline-label TEXT] [--candidate-label TEXT]

Accepts either of the two result formats the Performance Lab produces and
auto-detects which one it is looking at (the two files must be the same
format):

1. AndroidX Macrobenchmark JSON (Phase 2 suite, androidx.benchmark 1.5.0).
   Shape verified against the Moshi model shipped in benchmark-common
   1.5.0 (androidx.benchmark.json.BenchmarkData):
       {"context": {...},
        "benchmarks": [{"name": ..., "params": {...}, "className": ...,
                        "totalRunTimeNs": ...,
                        "metrics": {"<metric>": {"minimum": f, "maximum": f,
                                                 "median": f, "runs": [f]}},
                        "sampledMetrics": {...}}, ...]}
   Metric names verified from the shipped benchmark-macro 1.5.0 AAR:
   StartupTimingMetric -> timeToInitialDisplayMs / timeToFullDisplayMs,
   FrameTimingMetric -> frameDurationCpuMs / frameOverrunMs,
   MemoryUsageMetric -> memory<SubMetric><Mode>Bytes
   (SubMetric in HeapSize/RssAnon/RssFile/RssShmem/Gpu, Mode in Last/Max).
   Medians are compared for every metric present; "sampledMetrics" are not
   summarised here (their distributions live in the Perfetto traces).

2. InkCurl JaNai device benchmark JSON (Phase 3,
   schema "inkcurl-janai-benchmark/1"). Field names taken verbatim from
   JaNaiDeviceBenchmarkTest.kt's export code:
       {"schema": "inkcurl-janai-benchmark/1", "generatedAt": ...,
        "environment": {...}, "runs": [ {run}, ... ],
        "sustained": {"perPageElapsedMs": [...], "perPagePssAfterKb": [...],
                      "peakPssKb": n, ...}}
   Repeated runs ("..._rep0", "..._rep1", ...) are grouped into a series;
   per series the median and p90 of the production elapsedMs (Upscaled runs
   only), the median wallMs, and the peak pssPeakKb are compared. The
   sustained 20-page series is compared by median, p90, peak PSS, and by
   thermal drift: (median of last third - median of first third) as a
   percentage of the first third, for each file.

Every metric compared here is lower-is-better (times, frame durations,
memory), so a positive delta always means "slower / heavier".

Verdicts per row: improved (delta < -threshold), unchanged (|delta| <=
threshold), regressed (delta > threshold), missing (metric present in only
one file — reported, never invented). A metric absent from BOTH files
produces no row.

Exit codes: 0 = no regression beyond threshold, 1 = at least one
regression beyond threshold, 2 = usage / format error.

The parser is deliberately tolerant: unknown fields are ignored and
missing optional fields degrade to "missing" rows instead of crashes.
"""

import argparse
import json
import math
import re
import statistics
import sys
from pathlib import Path

EXIT_OK = 0
EXIT_REGRESSION = 1
EXIT_ERROR = 2

FORMAT_MACROBENCHMARK = "macrobenchmark"
FORMAT_JANAI = "janai"


# ---------------------------------------------------------------------------
# Small numeric helpers
# ---------------------------------------------------------------------------

def median(values):
    return statistics.median(values)


def p90(values):
    """Nearest-rank p90."""
    ordered = sorted(values)
    rank = math.ceil(0.90 * len(ordered))
    return ordered[max(0, rank - 1)]


def is_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def pct_delta(baseline, candidate):
    """Percentage change from baseline to candidate; None if undefined."""
    if baseline == 0:
        return None
    return (candidate - baseline) / baseline * 100.0


def verdict_for(delta_pct, threshold):
    if delta_pct is None:
        return "unchanged"
    if delta_pct > threshold:
        return "regressed"
    if delta_pct < -threshold:
        return "improved"
    return "unchanged"


def fmt_value(value, unit):
    if value is None:
        return "—"
    if unit == "KB" or unit == "bytes":
        text = f"{value:,.0f}"
    elif abs(value) >= 100:
        text = f"{value:,.1f}"
    else:
        text = f"{value:,.2f}"
    return f"{text} {unit}".strip()


def fmt_delta(delta_pct):
    if delta_pct is None:
        return "—"
    return f"{delta_pct:+.1f}%"


def unit_for_metric(metric_name):
    if metric_name.endswith("Ms") or "elapsedMs" in metric_name or "wallMs" in metric_name:
        return "ms"
    if metric_name.endswith("Bytes"):
        return "bytes"
    if "Kb" in metric_name or "KB" in metric_name:
        return "KB"
    return ""


# ---------------------------------------------------------------------------
# Format detection
# ---------------------------------------------------------------------------

def detect_format(data):
    if not isinstance(data, dict):
        return None
    if data.get("schema") == "inkcurl-janai-benchmark/1" or (
        "runs" in data and "environment" in data
    ):
        return FORMAT_JANAI
    if isinstance(data.get("benchmarks"), list) and "context" in data:
        return FORMAT_MACROBENCHMARK
    return None


# ---------------------------------------------------------------------------
# Normalisation: each parser returns
#   metrics: {(benchmark, metric): float}
#   extra_rows: [row dicts] (behaviour / drift rows handled specially)
#   info: {"device": str|None, "version": str|None, "detail": str}
#   warnings: [str]
# ---------------------------------------------------------------------------

def make_row(benchmark, metric, unit, baseline, candidate, threshold, note=""):
    if baseline is None or candidate is None:
        verdict = "missing"
        delta = None
        if baseline is None and note == "":
            note = "absent in baseline"
        if candidate is None and note == "":
            note = "absent in candidate"
    elif baseline == 0:
        # Percentage delta is undefined against a zero baseline (a median
        # frameOverrunMs of 0 is legitimate). Any move away from zero is
        # reported plainly instead of being hidden as "unchanged".
        delta = None
        if candidate == 0:
            verdict = "unchanged"
        elif candidate > 0:
            verdict = "regressed"
            note = (note + " " if note else "") + \
                "baseline is 0; percentage delta undefined"
        else:
            verdict = "improved"
            note = (note + " " if note else "") + \
                "baseline is 0; percentage delta undefined"
    else:
        delta = pct_delta(baseline, candidate)
        verdict = verdict_for(delta, threshold)
    return {
        "benchmark": benchmark,
        "metric": metric,
        "unit": unit,
        "baseline": baseline,
        "candidate": candidate,
        "delta_pct": delta,
        "verdict": verdict,
        "note": note,
    }


def parse_macrobenchmark(data):
    metrics = {}
    for bench in data.get("benchmarks") or []:
        if not isinstance(bench, dict):
            continue
        name = bench.get("name") or "<unnamed>"
        class_name = bench.get("className") or ""
        key = f"{class_name}.{name}" if class_name else name
        params = bench.get("params") or {}
        if params:
            rendered = ",".join(f"{k}={params[k]}" for k in sorted(params))
            key = f"{key}[{rendered}]"
        for metric_name, metric_values in (bench.get("metrics") or {}).items():
            if isinstance(metric_values, dict) and is_number(metric_values.get("median")):
                metrics[(key, metric_name)] = float(metric_values["median"])
    context = data.get("context") or {}
    build = context.get("build") or {}
    info = {
        "device": build.get("model"),
        "version": None,
        "detail": f"fingerprint {build.get('fingerprint')}" if build.get("fingerprint") else "",
    }
    return metrics, [], info, []


REP_SUFFIX = re.compile(r"_rep\d+$")


def series_key(run_name):
    return REP_SUFFIX.sub("", run_name or "<unnamed>")


def parse_janai(data):
    metrics = {}
    outcome_sets = {}
    groups = {}
    for run in data.get("runs") or []:
        if not isinstance(run, dict):
            continue
        groups.setdefault(series_key(run.get("name")), []).append(run)

    for series, runs in groups.items():
        outcome_sets[series] = {r.get("outcome") for r in runs if r.get("outcome")}
        upscaled_ms = [
            float(r["elapsedMs"])
            for r in runs
            if r.get("outcome") == "Upscaled" and is_number(r.get("elapsedMs"))
        ]
        if upscaled_ms:
            metrics[(series, "elapsedMs.median")] = median(upscaled_ms)
            metrics[(series, "elapsedMs.p90")] = p90(upscaled_ms)
        wall_ms = [float(r["wallMs"]) for r in runs if is_number(r.get("wallMs"))]
        if wall_ms:
            metrics[(series, "wallMs.median")] = median(wall_ms)
        pss = [float(r["pssPeakKb"]) for r in runs if is_number(r.get("pssPeakKb"))]
        if pss:
            metrics[(series, "pssPeakKb.max")] = max(pss)

    env = data.get("environment") or {}
    model = env.get("deviceModel")
    manufacturer = env.get("deviceManufacturer")
    device = f"{manufacturer} {model}".strip() if (manufacturer or model) else None
    info = {
        "device": device,
        "version": env.get("versionName"),
        "detail": f"Android {env.get('androidVersion')}, tier "
                  f"{(env.get('productionBudget') or {}).get('tier')}",
    }
    return metrics, outcome_sets, info


def sustained_stats(series):
    k = max(1, len(series) // 3)
    first = series[:k]
    last = series[-k:]
    first_median = median(first)
    drift = pct_delta(first_median, median(last))
    return {
        "median": median(series),
        "p90": p90(series),
        "drift_pct": drift,
        "first_third_median": first_median,
        "last_third_median": median(last),
    }


def janai_sustained_rows(base_data, cand_data, threshold):
    """Compare the sustained-session blocks; returns (rows, detail, warnings)."""
    rows = []
    detail = {}
    warnings = []
    base_sus = base_data.get("sustained") if isinstance(base_data, dict) else None
    cand_sus = cand_data.get("sustained") if isinstance(cand_data, dict) else None
    bench = "sustained (per-page series)"

    for label, sus in (("baseline", base_sus), ("candidate", cand_sus)):
        if isinstance(sus, dict) and isinstance(sus.get("perPageElapsedMs"), list) and sus["perPageElapsedMs"]:
            series = [float(v) for v in sus["perPageElapsedMs"] if is_number(v)]
            if series:
                detail[label] = sustained_stats(series)
                detail[label]["peakPssKb"] = sus.get("peakPssKb")
        before = sus.get("thermalStatusBefore") if isinstance(sus, dict) else None
        after = sus.get("thermalStatusAfter") if isinstance(sus, dict) else None
        if is_number(before) and is_number(after) and after > before:
            warnings.append(
                f"{label} sustained run heated the device (thermal status "
                f"{before} -> {after}); later pages may be throttled."
            )

    if not detail:
        return rows, detail, warnings

    for stat in ("median", "p90"):
        b = detail.get("baseline", {}).get(stat)
        c = detail.get("candidate", {}).get(stat)
        if b is None and c is None:
            continue
        rows.append(make_row(bench, f"perPageElapsedMs.{stat}", "ms", b, c, threshold))
    b = detail.get("baseline", {}).get("peakPssKb")
    c = detail.get("candidate", {}).get("peakPssKb")
    if is_number(b) or is_number(c):
        rows.append(make_row(
            bench, "peakPssKb", "KB",
            float(b) if is_number(b) else None,
            float(c) if is_number(c) else None,
            threshold,
        ))
    # Drift is already a percentage; compare in percentage points.
    b = detail.get("baseline", {}).get("drift_pct")
    c = detail.get("candidate", {}).get("drift_pct")
    if b is not None or c is not None:
        if b is None or c is None:
            rows.append(make_row(bench, "perPageElapsedMs.drift", "%", b, c, threshold,
                                 note="drift absent in one file"))
        else:
            pp = c - b
            if pp > threshold:
                verdict = "regressed"
            elif pp < -threshold:
                verdict = "improved"
            else:
                verdict = "unchanged"
            rows.append({
                "benchmark": bench,
                "metric": "perPageElapsedMs.drift",
                "unit": "%",
                "baseline": b,
                "candidate": c,
                "delta_pct": pp,
                "verdict": verdict,
                "note": "delta is percentage points of drift "
                        "(last-third vs first-third median)",
            })
    return rows, detail, warnings


# ---------------------------------------------------------------------------
# Comparison assembly
# ---------------------------------------------------------------------------

def compare_metric_maps(base_metrics, cand_metrics, threshold):
    rows = []
    for key in sorted(set(base_metrics) | set(cand_metrics)):
        benchmark, metric = key
        rows.append(make_row(
            benchmark, metric, unit_for_metric(metric),
            base_metrics.get(key), cand_metrics.get(key), threshold,
        ))
    return rows


def janai_outcome_rows(base_outcomes, cand_outcomes):
    rows = []
    for series in sorted(set(base_outcomes) & set(cand_outcomes)):
        b = ", ".join(sorted(base_outcomes[series]))
        c = ", ".join(sorted(cand_outcomes[series]))
        if base_outcomes[series] == cand_outcomes[series]:
            verdict = "unchanged"
            note = ""
        else:
            verdict = "regressed"
            note = "outcome set changed between files — behaviour difference, " \
                   "not a timing delta"
        rows.append({
            "benchmark": series,
            "metric": "outcome",
            "unit": "",
            "baseline": b,
            "candidate": c,
            "delta_pct": None,
            "verdict": verdict,
            "note": note,
        })
    return rows


# ---------------------------------------------------------------------------
# Rendering
# ---------------------------------------------------------------------------

def render_markdown(summary):
    lines = []
    lines.append(f"# Benchmark comparison — {summary['candidate_label']} "
                 f"vs {summary['baseline_label']}")
    lines.append("")
    if summary["synthetic_inputs"]:
        lines.append("> **SYNTHETIC SAMPLE INPUTS** — at least one input file is a "
                     "labelled synthetic sample. These numbers are invented for "
                     "tool validation and are NOT device measurements.")
        lines.append("")
    lines.append(f"- Format: {summary['format_description']}")
    lines.append(f"- Threshold: ±{summary['threshold_pct']:g}% "
                 f"(lower is better for every metric compared)")
    lines.append(f"- Baseline: `{summary['baseline_file']}`"
                 + (f" — {summary['baseline_info']}" if summary["baseline_info"] else ""))
    lines.append(f"- Candidate: `{summary['candidate_file']}`"
                 + (f" — {summary['candidate_info']}" if summary["candidate_info"] else ""))
    counts = summary["counts"]
    if summary["has_regression"]:
        headline = "REGRESSION beyond threshold"
    else:
        headline = "No regression beyond threshold"
    lines.append(f"- Result: **{headline}** — {counts['improved']} improved, "
                 f"{counts['unchanged']} unchanged, {counts['regressed']} regressed, "
                 f"{counts['missing']} missing")
    lines.append("")
    if summary["warnings"]:
        lines.append("## Warnings")
        lines.append("")
        for warning in summary["warnings"]:
            lines.append(f"- {warning}")
        lines.append("")
    lines.append("## Results")
    lines.append("")
    lines.append("| Benchmark | Metric | Baseline | Candidate | Δ | Verdict |")
    lines.append("|---|---|---:|---:|:--:|---|")
    for row in summary["rows"]:
        if isinstance(row["baseline"], str) or isinstance(row["candidate"], str):
            base_text = row["baseline"] if row["baseline"] is not None else "—"
            cand_text = row["candidate"] if row["candidate"] is not None else "—"
            delta_text = "—"
        else:
            base_text = fmt_value(row["baseline"], row["unit"])
            cand_text = fmt_value(row["candidate"], row["unit"])
            if row["metric"].endswith("drift"):
                delta_text = "—" if row["delta_pct"] is None else f"{row['delta_pct']:+.1f} pp"
            else:
                delta_text = fmt_delta(row["delta_pct"])
        lines.append(f"| {row['benchmark']} | {row['metric']} | {base_text} | "
                     f"{cand_text} | {delta_text} | {row['verdict']} |")
    lines.append("")
    noted = [r for r in summary["rows"] if r["note"]]
    if noted:
        lines.append("## Notes")
        lines.append("")
        for row in noted:
            lines.append(f"- {row['benchmark']} / {row['metric']}: {row['note']}")
        lines.append("")
    if summary.get("sustained_detail"):
        lines.append("## Sustained session detail")
        lines.append("")
        lines.append("| File | Pages median | First-third median | Last-third median | Drift |")
        lines.append("|---|---:|---:|---:|---:|")
        for label in ("baseline", "candidate"):
            d = summary["sustained_detail"].get(label)
            if not d:
                continue
            lines.append(
                f"| {label} | {fmt_value(d['median'], 'ms')} | "
                f"{fmt_value(d['first_third_median'], 'ms')} | "
                f"{fmt_value(d['last_third_median'], 'ms')} | "
                f"{fmt_delta(d['drift_pct'])} |")
        lines.append("")
    return "\n".join(lines) + "\n"


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------

def load_json(path):
    try:
        with open(path, "r", encoding="utf-8") as handle:
            return json.load(handle)
    except FileNotFoundError:
        print(f"error: file not found: {path}", file=sys.stderr)
        raise SystemExit(EXIT_ERROR)
    except json.JSONDecodeError as exc:
        print(f"error: {path} is not valid JSON: {exc}", file=sys.stderr)
        raise SystemExit(EXIT_ERROR)


def info_line(info):
    parts = []
    if info.get("device"):
        parts.append(f"device {info['device']}")
    if info.get("version"):
        parts.append(f"app {info['version']}")
    if info.get("detail"):
        parts.append(info["detail"])
    return ", ".join(parts)


def main(argv=None):
    parser = argparse.ArgumentParser(
        description="Compare two InkCurl Performance Lab benchmark result files.")
    parser.add_argument("baseline", help="baseline result file (older build)")
    parser.add_argument("candidate", help="candidate result file (newer build)")
    parser.add_argument("--threshold", type=float, default=10.0,
                        help="regression threshold in percent (default: 10)")
    parser.add_argument("--md-out", default=None,
                        help="write the markdown report here (default: stdout)")
    parser.add_argument("--json-out", default=None,
                        help="write the JSON summary here (default: "
                             "<candidate>.comparison.json in the current directory)")
    parser.add_argument("--baseline-label", default=None)
    parser.add_argument("--candidate-label", default=None)
    args = parser.parse_args(argv)

    base_data = load_json(args.baseline)
    cand_data = load_json(args.candidate)
    base_format = detect_format(base_data)
    cand_format = detect_format(cand_data)
    if base_format is None or cand_format is None:
        print("error: could not recognise the format of one of the files "
              "(expected AndroidX macrobenchmark JSON or InkCurl JaNai "
              "benchmark JSON)", file=sys.stderr)
        return EXIT_ERROR
    if base_format != cand_format:
        print(f"error: format mismatch — baseline is {base_format}, candidate "
              f"is {cand_format}; only compare like with like", file=sys.stderr)
        return EXIT_ERROR

    warnings = []
    sustained_detail = {}
    if base_format == FORMAT_MACROBENCHMARK:
        base_metrics, _, base_info, _ = parse_macrobenchmark(base_data)
        cand_metrics, _, cand_info, _ = parse_macrobenchmark(cand_data)
        rows = compare_metric_maps(base_metrics, cand_metrics, args.threshold)
        format_description = "AndroidX macrobenchmark JSON (androidx.benchmark)"
    else:
        base_metrics, base_outcomes, base_info = parse_janai(base_data)
        cand_metrics, cand_outcomes, cand_info = parse_janai(cand_data)
        rows = compare_metric_maps(base_metrics, cand_metrics, args.threshold)
        rows += janai_outcome_rows(base_outcomes, cand_outcomes)
        sus_rows, sustained_detail, sus_warnings = janai_sustained_rows(
            base_data, cand_data, args.threshold)
        rows += sus_rows
        warnings += sus_warnings
        format_description = "InkCurl JaNai device benchmark (inkcurl-janai-benchmark/1)"

    if base_info.get("device") and cand_info.get("device") \
            and base_info["device"] != cand_info["device"]:
        warnings.append(
            f"Baseline and candidate were measured on different devices "
            f"({base_info['device']} vs {cand_info['device']}); treat deltas "
            f"as informational, not a release gate.")

    counts = {"improved": 0, "unchanged": 0, "regressed": 0, "missing": 0}
    for row in rows:
        counts[row["verdict"]] += 1
    has_regression = counts["regressed"] > 0

    summary = {
        "format": base_format,
        "format_description": format_description,
        "threshold_pct": args.threshold,
        "baseline_file": args.baseline,
        "candidate_file": args.candidate,
        "baseline_label": args.baseline_label or Path(args.baseline).name,
        "candidate_label": args.candidate_label or Path(args.candidate).name,
        "baseline_info": info_line(base_info),
        "candidate_info": info_line(cand_info),
        "synthetic_inputs": bool(
            (isinstance(base_data, dict) and base_data.get("_synthetic")) or
            (isinstance(cand_data, dict) and cand_data.get("_synthetic"))),
        "warnings": warnings,
        "rows": rows,
        "counts": counts,
        "has_regression": has_regression,
        "sustained_detail": sustained_detail,
    }

    markdown = render_markdown(summary)
    if args.md_out:
        Path(args.md_out).write_text(markdown, encoding="utf-8")
    else:
        sys.stdout.write(markdown)

    json_out = args.json_out
    if json_out is None:
        json_out = f"{Path(args.candidate).stem}.comparison.json"
    Path(json_out).write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    print(f"JSON summary written to {json_out}", file=sys.stderr)

    return EXIT_REGRESSION if has_regression else EXIT_OK


if __name__ == "__main__":
    sys.exit(main())
