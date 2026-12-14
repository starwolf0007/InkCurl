#!/usr/bin/env bash
# InkCurl Performance Lab — one-command device macrobenchmark run.
#
# When a Razr Fold or the 6 GB TCL tablet is connected, ONE command builds
# the app, installs it, runs the Phase 2 macrobenchmark suite, and collects
# the results + a memory snapshot into tools/perf-lab/results/ using the
# Phase 4 archive naming convention (see README.md in this folder).
#
# Usage:
#   bash tools/perf-lab/run_device_benchmarks.sh [options] [adb-serial]
#
# Options:
#   --variant <name>    BenchmarkRelease (default) or NonMinifiedRelease
#   --class <fqcn>      Run a single benchmark class only, e.g.
#                       mihon.baselineprofile.ReaderBenchmarks
#   --serial <serial>   adb serial (else $ANDROID_SERIAL, else the single
#                       connected device; more than one device is an error)
#   --device-slug <s>   Archive-name device slug (default: slugified model,
#                       e.g. razr-fold). Keep it stable per device — release
#                       comparisons match on it.
#   --package <pkg>     Package for the meminfo snapshot
#                       (default: app.foldchiyomi, see below)
#   -h, --help          Print this usage and exit (touches no device)
#
# Environment:
#   SKIP_BUILD=1        Skip the build + install steps and reuse the APKs
#                       already on disk / device (same escape hatch as the
#                       Phase 3 JaNai runner).
#   ANDROID_SERIAL      Device serial when --serial / positional are absent.
#
# Target package — read this before seeding a library:
#   The macrobenchmarks target the :app "benchmarkRelease" /
#   "nonMinifiedRelease" variant that the androidx.baselineprofile plugin
#   synthesises. Its package is app.foldchiyomi (verified 2026-12-14 from
#   the merged manifests of both variants) — NOT the .dev build the Phase 3
#   JaNai runner installs (app.foldchiyomi.dev, different storage) and NOT
#   the shipped app (app.foldchiyomi.foss.dev). Onboarding and the seeded
#   library for the content benchmarks must live in app.foldchiyomi. The
#   first run installs it fresh, so a first run mostly covers startup and
#   navigation; open it, finish onboarding, seed a library (one in-progress
#   title with 2+ chapters, one ~150-page chapter), then re-run.
#
# Build/install flow mirrors tools/janai-benchmark/run_janai_benchmark.sh:
# explicit gradle assemble + `adb install -r` before the test run, so a
# build failure surfaces as a build failure, and -r preserves the target
# app's data (the seeded library survives re-runs). The connected Gradle
# task would install both APKs itself; the explicit install is deliberate,
# for the failure staging above. Like the JaNai runner, this script uses
# no local init scripts — the benchmark variants sign through the project's
# own signing config.
set -euo pipefail

cd "$(dirname "$0")/../.."

VARIANT="BenchmarkRelease"
BENCH_CLASS=""
SERIAL=""
DEVICE_SLUG=""
TARGET_PACKAGE="app.foldchiyomi"

usage() {
  awk 'NR==1 { next } /^#/ { sub(/^# ?/, ""); print; next } { exit }' "$0"
}

die() {
  echo "ERROR: $*" >&2
  exit 1
}

POSITIONAL_SERIAL=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    -h|--help)
      usage
      exit 0
      ;;
    --variant)
      [[ $# -ge 2 ]] || die "--variant needs a value"
      VARIANT="$2"; shift 2
      ;;
    --class)
      [[ $# -ge 2 ]] || die "--class needs a value"
      BENCH_CLASS="$2"; shift 2
      ;;
    --serial)
      [[ $# -ge 2 ]] || die "--serial needs a value"
      SERIAL="$2"; shift 2
      ;;
    --device-slug)
      [[ $# -ge 2 ]] || die "--device-slug needs a value"
      DEVICE_SLUG="$2"; shift 2
      ;;
    --package)
      [[ $# -ge 2 ]] || die "--package needs a value"
      TARGET_PACKAGE="$2"; shift 2
      ;;
    -*)
      die "unknown option: $1 (see --help)"
      ;;
    *)
      [[ -z "$POSITIONAL_SERIAL" ]] || die "unexpected extra argument: $1"
      POSITIONAL_SERIAL="$1"; shift
      ;;
  esac
done

case "$VARIANT" in
  BenchmarkRelease|NonMinifiedRelease) ;;
  *) die "--variant must be BenchmarkRelease or NonMinifiedRelease (got: $VARIANT)" ;;
esac
VARIANT_DIR="$(printf '%s' "$VARIANT" | sed 's/^./\L&/')"

[[ -n "$SERIAL" ]] || SERIAL="$POSITIONAL_SERIAL"
[[ -n "$SERIAL" ]] || SERIAL="${ANDROID_SERIAL:-}"

command -v adb >/dev/null 2>&1 || die "adb not found on PATH"

# --- Preflight: resolve exactly one usable device -------------------------
if [[ -z "$SERIAL" ]]; then
  mapfile -t DEVICE_LINES < <(adb devices | awk 'NR>1 && NF>=2 {print $1"\t"$2}')
  READY=()
  NOT_READY=()
  for line in "${DEVICE_LINES[@]}"; do
    if [[ "${line##*$'\t'}" == "device" ]]; then
      READY+=("${line%%$'\t'*}")
    else
      NOT_READY+=("$line")
    fi
  done
  if [[ ${#READY[@]} -eq 1 ]]; then
    SERIAL="${READY[0]}"
  elif [[ ${#READY[@]} -gt 1 ]]; then
    die "more than one device connected (${READY[*]}); pick one with --serial or ANDROID_SERIAL"
  elif [[ ${#NOT_READY[@]} -gt 0 ]]; then
    die "a device is attached but not ready (${NOT_READY[*]}); unlock it and accept the USB debugging prompt, then re-run"
  else
    die "no adb device connected; connect the Razr Fold or TCL tablet with USB debugging on, then re-run"
  fi
fi

ADB=(adb -s "$SERIAL")

# Verify that the selected device is present and authorised.
"${ADB[@]}" get-state >/dev/null 2>&1 || die "device $SERIAL not reachable via adb (state: $("${ADB[@]}" get-state 2>&1 || true))"

MODEL="$("${ADB[@]}" shell getprop ro.product.model | tr -d '\r')"
MODEL="${MODEL//[$'\t\r\n']/ }"
if [[ -z "${MODEL// /}" ]]; then
  MODEL="unknown-device"
fi
ANDROID_RELEASE="$("${ADB[@]}" shell getprop ro.build.version.release | tr -d '\r')"
ANDROID_SDK="$("${ADB[@]}" shell getprop ro.build.version.sdk | tr -d '\r')"

echo "Device: $MODEL (Android $ANDROID_RELEASE, SDK $ANDROID_SDK) [$SERIAL]"
echo "Variant: $VARIANT   Target package: $TARGET_PACKAGE"
[[ -n "$BENCH_CLASS" ]] && echo "Class filter: $BENCH_CLASS"

# --- Build + install (mirrors the Phase 3 JaNai runner) -------------------
if [[ "${SKIP_BUILD:-0}" != "1" ]]; then
  echo "Building :app:assemble$VARIANT and :baseline-profile:assemble$VARIANT ..."
  sh gradlew ":app:assemble$VARIANT" ":baseline-profile:assemble$VARIANT" \
    -Dorg.gradle.isolated-projects=false
fi

resolve_apk() {
  local preferred="$1"
  local candidate
  if [[ -f "$preferred" ]]; then
    printf '%s\n' "$preferred"
    return 0
  fi
  shift
  for candidate in "$@"; do
    if [[ -f "$candidate" ]]; then
      printf '%s\n' "$candidate"
      return 0
    fi
  done
  echo "APK not found: $preferred" >&2
  return 1
}

APP_APK="$(resolve_apk \
  "app/build/outputs/apk/$VARIANT_DIR/app-universal-$VARIANT_DIR.apk" \
  app/build/outputs/apk/"$VARIANT_DIR"/*.apk)"
TEST_APK="$(resolve_apk \
  "baseline-profile/build/outputs/apk/$VARIANT_DIR/baseline-profile-$VARIANT_DIR.apk" \
  baseline-profile/build/outputs/apk/"$VARIANT_DIR"/*.apk)"

echo "Installing $APP_APK"
"${ADB[@]}" install -r "$APP_APK"
echo "Installing $TEST_APK"
"${ADB[@]}" install -r "$TEST_APK"

# The meminfo target must be the benchmark target app (see header). Fail
# now, not after a multi-minute run, if it somehow is not installed.
if ! "${ADB[@]}" shell pm path "$TARGET_PACKAGE" >/dev/null 2>&1; then
  FOUND="$("${ADB[@]}" shell pm list packages | tr -d '\r' | grep foldchiyomi || true)"
  die "target package $TARGET_PACKAGE is not installed on the device. foldchiyomi packages found: ${FOUND:-none}. Pass --package to override the meminfo target."
fi

# --- Run the macrobenchmark suite -----------------------------------------
OUTPUT_DIR="baseline-profile/build/outputs/connected_android_test_additional_output"
MARKER="$(mktemp)"
trap 'rm -f "$MARKER"' EXIT

GRADLE_ARGS=(":baseline-profile:connected${VARIANT}AndroidTest" -Dorg.gradle.isolated-projects=false)
if [[ -n "$BENCH_CLASS" ]]; then
  GRADLE_ARGS+=("-Pandroid.testInstrumentationRunnerArguments.class=$BENCH_CLASS")
fi

echo "Running :baseline-profile:connected${VARIANT}AndroidTest ..."
RUN_RC=0
sh gradlew "${GRADLE_ARGS[@]}" || RUN_RC=$?

# Collect only result files this run produced (the output dir accumulates
# across runs, so select by the marker timestamp).
mapfile -t RESULT_JSONS < <(find "$OUTPUT_DIR" -name '*-benchmarkData.json' -newer "$MARKER" 2>/dev/null | sort)
if [[ ${#RESULT_JSONS[@]} -eq 0 ]]; then
  die "the benchmark run produced no *-benchmarkData.json under $OUTPUT_DIR (gradle exit code: $RUN_RC). Check the gradle output above; nothing was archived."
fi

# --- Archive results (Phase 4 naming convention) ---------------------------
RESULTS_DIR="tools/perf-lab/results"
mkdir -p "$RESULTS_DIR"

APP_VERSION="$("${ADB[@]}" shell dumpsys package "$TARGET_PACKAGE" 2>/dev/null \
  | grep -m1 'versionName=' | sed 's/.*versionName=//' | tr -d '\r' || true)"
if [[ -z "$APP_VERSION" ]]; then
  APP_VERSION="$(grep -m1 'versionName = ' app/build.gradle.kts | sed 's/.*"\(.*\)".*/\1/' || true)"
fi
APP_VERSION="${APP_VERSION//[^A-Za-z0-9._-]/_}"
[[ -n "$APP_VERSION" ]] || APP_VERSION="unknown"
ARCHIVE_VERSION="v$APP_VERSION"

if [[ -z "$DEVICE_SLUG" ]]; then
  DEVICE_SLUG="$(printf '%s' "$MODEL" | tr '[:upper:]' '[:lower:]' \
    | sed 's/[^a-z0-9]\+/-/g; s/^-//; s/-$//')"
fi
[[ -n "$DEVICE_SLUG" ]] || DEVICE_SLUG="unknown-device"

RUN_DATE="$(date +%Y%m%d)"
ARCHIVE_PREFIX="${ARCHIVE_VERSION}__${DEVICE_SLUG}__${RUN_DATE}"

ARCHIVED=()
for json in "${RESULT_JSONS[@]}"; do
  if [[ ${#RESULT_JSONS[@]} -eq 1 ]]; then
    DEST="$RESULTS_DIR/${ARCHIVE_PREFIX}__macrobenchmark.json"
  else
    DEST="$RESULTS_DIR/${ARCHIVE_PREFIX}__macrobenchmark__$(basename "$json")"
  fi
  cp "$json" "$DEST"
  ARCHIVED+=("$DEST")
done

# --- Memory snapshot --------------------------------------------------------
MEMINFO_FILE="$RESULTS_DIR/${ARCHIVE_PREFIX}__meminfo.txt"
{
  echo "dumpsys meminfo $TARGET_PACKAGE — captured after the benchmark run"
  echo "device: $MODEL (Android $ANDROID_RELEASE, SDK $ANDROID_SDK) [$SERIAL]"
  echo "note: post-run snapshot; if the app process had already exited,"
  echo "dumpsys reports that instead of live figures."
  echo "---"
  "${ADB[@]}" shell dumpsys meminfo "$TARGET_PACKAGE" || true
} > "$MEMINFO_FILE"

# --- Summary ----------------------------------------------------------------
echo
echo "=== Device benchmark run complete ==="
echo "Device:        $MODEL (Android $ANDROID_RELEASE, SDK $ANDROID_SDK) [$SERIAL]"
echo "Variant:       $VARIANT"
echo "Target:        $TARGET_PACKAGE (app version $ARCHIVE_VERSION)"
echo "Results:"
for dest in "${ARCHIVED[@]}"; do
  echo "  $dest"
done
echo "  $MEMINFO_FILE"
if [[ $RUN_RC -ne 0 ]]; then
  echo
  echo "WARNING: the gradle test task exited $RUN_RC; the results above may be"
  echo "partial. Check the gradle output before trusting them."
fi
echo
echo "Reminder: the content benchmarks (library scroll, reader, long session)"
echo "skip unless $TARGET_PACKAGE has onboarding finished and a seeded library"
echo "(one in-progress title with 2+ chapters, one ~150-page chapter). A first"
echo "run on a fresh install mostly covers startup + navigation — seed, then"
echo "re-run. Compare archived files with tools/perf-lab/compare_benchmarks.py."
if [[ $RUN_RC -ne 0 ]]; then
  exit "$RUN_RC"
fi
