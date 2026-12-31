#!/usr/bin/env bash
# Push synthetic reader-perf fixtures to a connected device or emulator.
# Does not install the app and does not talk to any network service.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
REMOTE_ROOT="${1:-/sdcard/InkCurlPerf}"
SERIAL_ARGS=()
if [[ -n "${ANDROID_SERIAL:-}" ]]; then
  SERIAL_ARGS=(-s "$ANDROID_SERIAL")
fi

python3 "$ROOT/tools/reader-perf/generate_fixtures.py" --out "$ROOT/tools/reader-perf/fixtures"

adb "${SERIAL_ARGS[@]}" shell "mkdir -p '$REMOTE_ROOT/local'"
adb "${SERIAL_ARGS[@]}" push "$ROOT/tools/reader-perf/fixtures/local/." "$REMOTE_ROOT/local/"

echo "Pushed synthetic titles to $REMOTE_ROOT/local"
echo "On first run, finish onboarding and choose $REMOTE_ROOT as the storage folder."
echo "Then open Local source and confirm:"
echo "  - InkCurlPerf Paged Sample"
echo "  - InkCurlPerf Webtoon Sample"
