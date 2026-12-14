# InkCurl Performance Lab — regression prevention (Phase 4)

Repeatable tooling so every future InkCurl build can be measured against
previous builds, with the comparison feeding Bryan's release decision.
Phases 1–3 built the harnesses; this phase is the comparison + procedure.

## Standing rule — read this first

**Device numbers only ever come from real runs of these harnesses, saved as
result files.** Nobody hand-writes, estimates, or "roughly remembers" a
number into a report, an issue, or a release note. If a number is not in an
archived result file, it does not exist. The only invented numbers in this
repo are the labelled synthetic samples under `samples/`, which exist to
validate the comparator and must never be quoted as measurements.

## The two result formats

| Format | Produced by | File |
|---|---|---|
| AndroidX macrobenchmark JSON | Phase 2 suite (`:baseline-profile` module) on a connected device or the CI managed device | `*-benchmarkData.json` under `baseline-profile/build/outputs/connected_android_test_additional_output/` |
| JaNai device benchmark JSON (`inkcurl-janai-benchmark/1`) | Phase 3 test (`JaNaiDeviceBenchmarkTest`, branch `remy/perf-lab-janai-device`) via `tools/janai-benchmark/run_janai_benchmark.sh` | `janai-benchmark-results.json`, pulled to `./janai-results/` by the runner |

Full device-run instructions for both: `docs/device-performance-testing.md`
(on branch `remy/perf-lab-janai-device` until it merges).

## When to run

- **Every release candidate**, before Bryan's ship decision: macrobenchmark
  suite + JaNai benchmark on the primary device, compared against the
  previous release's archived files for the same device.
- After any change expected to move performance (JaNai/ONNX, Coil, reader,
  startup, baseline profiles), even mid-cycle — a Lab branch result compared
  against the current release's archive is enough.
- The CI workflow (below) can be dispatched any time for a trend check; it
  does not replace the device runs.

## Devices

| Device | Role |
|---|---|
| Motorola Razr Fold | Primary. All release-gate comparisons happen on Fold numbers. |
| TCL tablet (6 GB RAM) | Constraint check. JaNai tile budget and memory behave differently here (CONSTRAINED tier); a Fold-only green is not enough for JaNai changes. |
| pixel6Api34 (Gradle Managed Device, CI) | Trend smoke only. Emulator numbers are consistent with themselves, so a big swing is a signal to investigate — they are **not** device truth and never gate a release alone. |

Always compare like with like: same device, same format. The comparator
warns when the two files came from different devices.

## Archiving results

Committed, never edited after the fact:

```
tools/perf-lab/results/<appVersion>__<device>__<yyyymmdd>__<kind>.json
```

- `<appVersion>` — the app versionName that produced the file, e.g. `v1.8.36`
- `<device>` — short slug, e.g. `razr-fold`, `tcl-6gb`, `pixel6-gmd`
- `<kind>` — `macrobenchmark` or `janai`

Examples:

```
tools/perf-lab/results/v1.8.36__razr-fold__20261220__macrobenchmark.json
tools/perf-lab/results/v1.8.36__razr-fold__20261220__janai.json
tools/perf-lab/results/v1.8.36__tcl-6gb__20261220__janai.json
```

The baseline for a release candidate is the previous release's archived
file for the same device and kind. If a device run was skipped (assumption
-guarded tests, weights not installed), say so in the release notes — do
not substitute another device's file.

## Comparing

```bash
python3 tools/perf-lab/compare_benchmarks.py \
  tools/perf-lab/results/v1.8.35__razr-fold__20261211__janai.json \
  tools/perf-lab/results/v1.8.36__razr-fold__20261220__janai.json \
  --md-out /tmp/perf-report.md --json-out /tmp/perf-report.json
```

- Auto-detects the format; refuses to compare across formats (exit 2).
- Default threshold ±10% (`--threshold` to change). Every metric compared
  is lower-is-better (times, frame durations, memory).
- Macrobenchmark: medians compared per benchmark + metric.
- JaNai: `_repN` runs are grouped; median + p90 of production `elapsedMs`,
  median `wallMs`, peak `pssPeakKb` per series; per-series outcome sets are
  compared as behaviour checks; the sustained series is compared by median,
  p90, peak PSS, and thermal drift (last-third vs first-third median,
  compared in percentage points).
- A metric present in only one file is reported **missing**, never
  invented. A metric absent from both files produces no row.
- Exit codes: `0` no regression beyond threshold, `1` at least one
  regression beyond threshold, `2` usage/format error.
- If either input carries a top-level `_synthetic` marker, the report is
  stamped SYNTHETIC — that stamp must never appear on a release report.

## How the report feeds the release decision

1. Attach the markdown report to the release checklist / Handoff entry for
   the candidate.
2. Exit `1` (any **regressed** row) blocks the ship checkbox until each
   regression is either fixed and re-measured, or explicitly accepted by
   Bryan with a one-line note next to the row.
3. **Missing** rows need an explanation (usually: test skipped on that
   device) — an unexplained missing row is treated like a regression.
4. Improvements are noted in the changelog entry when they are user-facing
   (startup, page turns), quoted from the archived files only.

## CI workflow

`.github/workflows/perf-benchmarks.yml` — **manual dispatch only** (no
push/PR triggers, standard GitHub-hosted runner, `contents: read`).

Inputs: `ref` (branch/tag/SHA, default `personal-main`), `device`
(`pixel6Api34` — the only managed device configured in
`baseline-profile/build.gradle.kts`), `variant` (`BenchmarkRelease` /
`NonMinifiedRelease`). It runs
`:baseline-profile:pixel6Api34<Variant>AndroidTest` and uploads the result
JSON + test reports as the `perf-benchmarks-*` artifact. Download the
`*-benchmarkData.json` from the artifact and archive it as
`__pixel6-gmd__` per the convention above.

Caveats:

- First dispatch is a shakedown: the runner downloads the API 34 system
  image and boots the emulator under KVM; expect it to be slow, and treat
  a first-run infrastructure failure as a follow-up fix, not a verdict on
  the code.
- Emulator macrobenchmark numbers are for spotting swings only (see
  Devices). Seeded-library benchmarks skip cleanly on the unseeded managed
  device, so a GMD run mostly exercises startup + navigation until device
  seeding exists there.

## One-command device run

`tools/perf-lab/run_device_benchmarks.sh` collapses the Phase 2 device run
into a single command. Connect the Razr Fold or the TCL tablet (USB
debugging on), then from the repo root:

```bash
bash tools/perf-lab/run_device_benchmarks.sh
```

It preflights the device (exactly one ready device, or the one named by
`--serial` / `ANDROID_SERIAL` / positional serial), builds and installs
the target + test APKs (explicit assemble + `adb install -r`, mirroring
the Phase 3 JaNai runner, so build failures surface as build failures and
the target app's data survives), runs
`:baseline-profile:connected<Variant>AndroidTest`, archives the run's
`*-benchmarkData.json` files under `tools/perf-lab/results/` with the
naming convention above, captures a post-run `dumpsys meminfo` snapshot
next to them (`__meminfo.txt`), and prints a summary. It exits non-zero
with a clear message if there is no usable device, the build fails, or
the run produces no JSON.

Flags: `--variant BenchmarkRelease|NonMinifiedRelease` (default
BenchmarkRelease), `--class <fqcn>` for a single benchmark class,
`--device-slug <slug>` to pin the archive-name slug (keep it stable per
device — comparisons match on it), `--package <pkg>` for the meminfo
target. `SKIP_BUILD=1` reuses already-built APKs.

**Target package:** the suite drives the `:app` benchmark variant the
baseline-profile plugin synthesises — package `app.foldchiyomi` (verified
2026-12-14 from both variants' merged manifests), *not* the Phase 3
runner's `.dev` build and not the shipped `.foss.dev`. Onboarding and the
seeded library must live in `app.foldchiyomi`; the first run installs it
fresh, so expect startup + navigation coverage until it is seeded, then
re-run.

**Status:** as of 2026-12-14 this script has only been syntax- and
`--help`-validated — it has never run against hardware (no device exists
in the environment that produced it). Treat its first device run as a
shakedown, like the CI workflow's first dispatch.

## Validating the comparator

```bash
bash tools/perf-lab/samples/run_validation.sh
```

Runs the comparator over the labelled synthetic samples (improvement,
unchanged, >threshold regression with exit-code assertion, missing-metric,
format-mismatch) and writes reports to `samples/outputs/`. Results:
`samples/VALIDATION.md` — 17/17 checks pass as of 2026-12-13.

## Format facts: verified vs assumed

- Macrobenchmark JSON shape and metric names were verified against the
  shipped androidx.benchmark **1.5.0** AARs in the Gradle cache
  (`androidx.benchmark.json.BenchmarkData` Moshi model in
  benchmark-common; metric-name constants in benchmark-macro:
  `timeToInitialDisplayMs`, `timeToFullDisplayMs`, `frameDurationCpuMs`,
  `frameOverrunMs`, `memory<SubMetric><Mode>Bytes`). The comparator is
  generic over metric names, so an unlisted metric still compares.
- JaNai field names were read verbatim from
  `JaNaiDeviceBenchmarkTest.kt` on `remy/perf-lab-janai-device`
  (@0774a8fe). That branch's androidTest compile is still unverified
  (environment-blocked), so the first real JaNai result file is the true
  schema test — the parser ignores unknown fields and reports missing
  ones, so drift degrades to "missing" rows rather than wrong numbers.
