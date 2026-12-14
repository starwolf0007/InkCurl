# Device performance testing

How to run the InkCurl Performance Lab measurements on real hardware
(Motorola Razr Fold and the 6 GB TCL NXTPAPER tablet). Three phases:

- **Phase 1** — baseline-profile generator repair (branch `remy/perf-lab-baseline-profile`), regeneration in §4.
- **Phase 2** — macrobenchmark suite (branch `remy/perf-lab-macrobenchmarks`), §3.
- **Phase 3** — JaNai / ONNX Runtime device benchmark (branch `remy/perf-lab-janai-device`, Crosswalk task #eq68i1), §2.

**No numbers exist until these run on a device.** Nothing in this project
fabricates or estimates device measurements; every figure comes from a JSON
file a device produced.

## 1. One-time setup

### Build and install the .dev build

The JaNai benchmark (§2) runs against the side-by-side **debug** build
(`app.foldchiyomi.dev`), which installs next to the shipped app and has its
own storage. The macrobenchmarks (§3) target a different app — see
"Seed a library" below. From the repo root:

```bash
sh gradlew :app:assembleDebug :app:assembleDebugAndroidTest -Dorg.gradle.isolated-projects=false
adb install -r app/build/outputs/apk/debug/app-universal-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-universal-debug-androidTest.apk
```

(Insert `-s <serial>` after `adb` to target one device when several are attached.)

Open the .dev build once and finish onboarding.

### Download the JaNai weights (Phase 3 only)

Weights live per-install, so the .dev build needs its own copy even if the
shipped app already has them. In the .dev build:

**Settings → Reader → "JaNai page upscaling" → Download models**

- Black & White Manga (MangaJaNai V1) — ~402 MiB download
- Color Comics & Illustrations (IllustrationJaNai V3) — ~107 MiB download

Use Wi-Fi. You do **not** need to turn the JaNai toggle on for the
benchmark — the test calls the upscaler directly — but the weights must be
present. Without them, the upscale tests skip themselves and the results
JSON records the environment and fallback evidence only.

### Seed a library (Phase 2 only)

The macrobenchmarks drive the real UI of a different app than the JaNai
benchmark: the connected test tasks (§3) install a plugin-synthesised
benchmark variant of `:app` whose package is `app.foldchiyomi` (no `.dev`
suffix, unsuffixed version name). Seed **that** app — the .dev build's
library does not carry over. Run either §3 command (or the §3 runner
script) once to install the variant, then open the `app.foldchiyomi` app
and set it up:

- Onboarding finished in the `app.foldchiyomi` app.
- At least one **in-progress** title with **2+ chapters** (Continue Reading / Resume must exist).
- One long title of **~150 pages** in a chapter for the long-session stability benchmark.

On an empty library the content benchmarks skip instead of reporting garbage.

## 2. JaNai device benchmark (Phase 3)

With one device connected and the weights downloaded:

```bash
bash tools/janai-benchmark/run_janai_benchmark.sh            # first/only device
bash tools/janai-benchmark/run_janai_benchmark.sh <serial>   # specific device
SKIP_BUILD=1 bash tools/janai-benchmark/run_janai_benchmark.sh <serial>  # reuse built APKs
```

The script builds (unless skipped), installs both APKs, runs
`JaNaiDeviceBenchmarkTest`, and pulls the results to
`./janai-results/janai-results-<model>-<yyyymmdd-hhmm>.json`.
On-device, the file lives at
`/sdcard/Android/data/app.foldchiyomi.dev/files/benchmarks/janai-benchmark-results.json`
(mirror: internal `files/benchmarks/`, reachable via `adb run-as app.foldchiyomi.dev`).

Expect a few minutes on the Razr Fold and noticeably longer on the TCL
tablet — the sustained test alone upscales 20 pages at production settings.

### What it measures

All on synthetic pages generated in-code (deterministic seeds, so both
devices upscale byte-identical inputs), through the real production
`JaNaiPageUpscaler`:

- **Production configuration** — the device's own performance budget
  (Razr Fold: FLAGSHIP tier, 512 px tiles; TCL: CONSTRAINED tier, 256 or
  384 px tiles depending on model), 3 reps each for a B&W manga page and a
  color page (800×1200).
- **Tile comparison** — the same pages at 256 / 384 / 512 px tiles. Tile
  size is a `DevicePerformanceBudget` field, so the comparison needs no
  production change: the test copies the device budget with a different
  tile size, which is the same knob production turns per tier.
- **Sustained session** — 20 pages back-to-back; the JSON keeps the full
  per-page `elapsedMs` series (thermal throttling shows up as drift, not a
  hidden average), per-page PSS, and the device thermal status before/after.
- **Policy boundaries** — 1200 px-wide and ≥1.85 MP pages must be skipped
  (`ALREADY_HIGH_RES`); a 1100×1680 page just under both caps must upscale.
- **Fallback** — with weights missing, the original page passes through
  byte-identical; animated (GIF) pages are skipped before any upscale work.

### Reading the JSON

- `environment` — device, Android version, total RAM, the production budget
  the device resolved, ONNX providers present, QNN HTP availability, and
  which model weights are installed.
- `runs[]` — one entry per measured upscale: `elapsedMs` (production's own
  timing inside the upscaler), `wallMs`, `tileCount`, `variant`,
  `pssBeforeKb` / `pssPeakKb` / `pssAfterKb` (whole-process PSS from
  `Debug.getPss()`, peak polled during the run — this includes ONNX native
  memory), `coldStart: true` on the first upscale of the process (includes
  session creation). `fallbackEngaged: true` marks runs where the reader
  would have shown the original page.
- `sustained` — the 20-page series described above.

## 3. Macrobenchmark suite (Phase 2)

Check out branch `remy/perf-lab-macrobenchmarks`, seed the library (§1 —
in the `app.foldchiyomi` app, not the .dev build), connect the device,
then:

```bash
sh gradlew :baseline-profile:connectedBenchmarkReleaseAndroidTest -Dorg.gradle.isolated-projects=false
sh gradlew :baseline-profile:connectedNonMinifiedReleaseAndroidTest -Dorg.gradle.isolated-projects=false
```

The connected tasks build and install a plugin-synthesised
`benchmarkRelease` / `nonMinifiedRelease` variant of `:app` — package
`app.foldchiyomi`, unsuffixed version name — and run the benchmarks
against it.

One-command alternative (branch `remy/perf-lab-device-runner`):
`tools/perf-lab/run_device_benchmarks.sh` builds, installs with `-r`
(preserving the seeded library), runs the suite, and archives the results.

Single class (append to either command):
`-Pandroid.testInstrumentationRunnerArguments.class=mihon.baselineprofile.ReaderBenchmarks`

Results (JSON + traces) land under
`baseline-profile/build/outputs/connected_android_test_additional_output/` —
keep them; they are the comparison baseline for future builds (Phase 4).

## 4. Baseline profile regeneration (Phase 1)

Check out branch `remy/perf-lab-baseline-profile`, then:

```bash
sh gradlew :app:generateBaselineProfile
```

This uses the Gradle managed device `pixel6Api34` (it downloads a system
image on first run; `useConnectedDevices = false` in
`baseline-profile/build.gradle.kts`). To generate on a connected physical
device instead, set `useConnectedDevices = true` there first. Regeneration
only captures the journeys the connected/managed device's library state
allows — seed a library first (§1) or the profile mostly covers startup and
tab navigation.

## 5. Sending results back

Attach the pulled files (`janai-results/*.json`, and the Phase 2 output
folder) to the InkCurl thread / Crosswalk task **#eq68i1**, one set per
device, named by model. That is the input Lemmy reviews for the Phase 4
regression workflow.
