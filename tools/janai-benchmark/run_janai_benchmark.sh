#!/usr/bin/env bash
# InkCurl Performance Lab — Phase 3: run the JaNai device benchmark on one
# connected device and pull the results JSON.
#
# Usage:
#   bash tools/janai-benchmark/run_janai_benchmark.sh [adb-serial]
#   SKIP_BUILD=1 bash tools/janai-benchmark/run_janai_benchmark.sh [adb-serial]
#
# The benchmark runs against the side-by-side DEBUG build
# (app.foldchiyomi.dev). JaNai model weights must already be downloaded
# inside that build — see docs/device-performance-testing.md.
set -euo pipefail

cd "$(dirname "$0")/../.."

SERIAL="${1:-}"
ADB=(adb)
if [[ -n "$SERIAL" ]]; then
  ADB+=(-s "$SERIAL")
fi

# Verify that the selected device is present and authorised.
"${ADB[@]}" get-state >/dev/null

if [[ "${SKIP_BUILD:-0}" != "1" ]]; then
  sh gradlew :app:assembleDebug :app:assembleDebugAndroidTest \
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
  'app/build/outputs/apk/debug/app-universal-debug.apk' \
  app/build/outputs/apk/debug/*.apk)"
TEST_APK="$(resolve_apk \
  'app/build/outputs/apk/androidTest/debug/app-universal-debug-androidTest.apk' \
  app/build/outputs/apk/androidTest/debug/*.apk)"

"${ADB[@]}" install -r "$APP_APK"
"${ADB[@]}" install -r "$TEST_APK"

"${ADB[@]}" shell am instrument -w \
  -e class eu.kanade.tachiyomi.ui.reader.upscale.JaNaiDeviceBenchmarkTest \
  app.foldchiyomi.dev.test/androidx.test.runner.AndroidJUnitRunner

mkdir -p ./janai-results

MODEL="$("${ADB[@]}" shell getprop ro.product.model | tr -d '\r')"
MODEL="${MODEL//[^A-Za-z0-9._-]/_}"
if [[ -z "$MODEL" ]]; then
  MODEL="unknown-device"
fi

TIMESTAMP="$(date +%Y%m%d-%H%M)"
DEST="./janai-results/janai-results-${MODEL}-${TIMESTAMP}.json"
REMOTE_PATH="/sdcard/Android/data/app.foldchiyomi.dev/files/benchmarks/janai-benchmark-results.json"

if ! "${ADB[@]}" pull "$REMOTE_PATH" "$DEST"; then
  echo "Could not pull $REMOTE_PATH" >&2
  echo "The test writes it only if the suite ran; check the instrumentation output above." >&2
  exit 1
fi

echo "Results pulled to: $DEST"
