# Reader performance baselines

Test-only Macrobenchmark suite for InkCurl reader-parity work. Nothing here
ships in `assembleFoss`, and nothing phones home.

**No numbers exist until a device or emulator actually runs the suite.** Do
not copy figures from this README; it contains none.

## What is measured

| Journey | Metric | Class |
|---|---|---|
| Cold/warm/hot startup until Library (or first-run Welcome) | `StartupTimingMetric` | `Cold/Warm/HotStartupToLibraryBenchmark` |
| Open synthetic paged / webtoon chapter to first page | Frame timing + UiAutomator wall-clock `chapter-open-timing.json` | `ReaderOpenBenchmarks` |
| Paged page turns | `FrameTimingMetric` | `PagedReaderBenchmarks` |
| Webtoon / long-strip scrolling | `FrameTimingMetric` | `WebtoonScrollBenchmarks` |
| Memory while reading | `MemoryUsageMetric` Max | `ReaderMemoryBenchmarks` |

Physical-device-only, not faked here:

- Fold/unfold on the Razr Fold
- Page-curl (WebGPU) feel
- Battery drain

See `DeviceOnlyPerfHooks.kt`.

The existing `:baseline-profile` startup compilation-mode matrix and Baseline
Profile generators are unchanged.

## Fixtures

Synthetic pages only:

```bash
python3 tools/reader-perf/generate_fixtures.py
# optional: ANDROID_SERIAL=<serial> bash tools/reader-perf/seed_device.sh /sdcard/InkCurlPerf
```

On the device:

1. Install the benchmark APK produced by the Macrobenchmark Gradle task
   (package is typically `app.foldchiyomi.benchmark`, **not** the shipped
   `app.foldchiyomi.foss.dev` release).
2. Finish onboarding and choose `/sdcard/InkCurlPerf` (or whichever folder
   you seeded).
3. Confirm Local source lists `InkCurlPerf Paged Sample` and
   `InkCurlPerf Webtoon Sample`.

If onboarding's folder picker cannot be automated, do steps 2–3 by hand.

## Run on a device

Use a **physical** device for numbers you intend to compare across reader
changes. Emulator results, if collected, must be labeled emulator-only.

```bash
# After SDK/JDK setup
bash gradlew :baseline-profile:connectedBenchmarkReleaseAndroidTest \
  -Dorg.gradle.isolated-projects=false --console=plain
```

If that task name is missing, list variants with:

```bash
bash gradlew :baseline-profile:tasks --group=verification
```

Results land under:

```
baseline-profile/build/outputs/connected_android_test_additional_output/
```

Look for `*-benchmarkData.json` and `chapter-open-timing.json`.

A managed-device smoke run (emulator, not device truth):

```bash
bash gradlew :baseline-profile:pixel6Api34BenchmarkReleaseAndroidTest \
  -Dorg.gradle.isolated-projects=false --console=plain
```

## Compare before / after

Archive the JSON from the same device, same fixture set, same renderer
settings:

```bash
python3 tools/reader-perf/compare_results.py \
  before-benchmarkData.json \
  after-benchmarkData.json \
  --threshold 10
```

- Exit `0`: no metric median rose by more than the threshold.
- Exit `1`: at least one regression beyond the threshold.
- Missing benchmarks or metrics are printed as missing; they are not filled in.

Compare `chapter-open-timing.json` samples separately (median of `samplesMs`).
Those values are UiAutomator wall clock, not `StartupTimingMetric`.

Default installs open the high-quality (WebGPU) renderer. Keep that setting
the same on both sides of a comparison.

## Manual CI

`.github/workflows/reader-perf-benchmarks.yml` is `workflow_dispatch` only.
It does not replace a physical-device run and does not change release or
test-APK workflows.
