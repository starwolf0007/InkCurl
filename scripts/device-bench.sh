#!/usr/bin/env bash
set -euo pipefail

# One-command InkCurl physical device build, install, and benchmark helper.
# Usage:
#   bash scripts/device-bench.sh [--skip-build] [--serial <adb-serial>]

SKIP_BUILD=false
ADB_SERIAL=""

while [[ $# -gt 0 ]]; do
    case "$1" in
        --skip-build)
            SKIP_BUILD=true
            shift
            ;;
        --serial)
            ADB_SERIAL="${2:-}"
            shift 2
            ;;
        -h|--help)
            echo "Usage: bash scripts/device-bench.sh [--skip-build] [--serial <adb-serial>]"
            exit 0
            ;;
        *)
            echo "Unknown option: $1" >&2
            exit 1
            ;;
    esac
done

if ! command -v adb >/dev/null 2>&1; then
    echo "ERROR: adb not found on PATH. Run 'bash .agents/setup.sh' first." >&2
    exit 1
fi

ADB=(adb)
if [[ -n "${ADB_SERIAL}" ]]; then
    ADB=(adb -s "${ADB_SERIAL}")
fi

DEVICE_COUNT="$("${ADB[@]}" devices | awk 'NR>1 && $2=="device" {count++} END {print count+0}')"
if [[ "${DEVICE_COUNT}" -eq 0 ]]; then
    echo "ERROR: No authorized Android device connected via adb." >&2
    echo "Connect your Razr Fold or 6 GB TCL tablet with USB debugging enabled and retry." >&2
    exit 1
fi

STAMP="$(date +%Y%m%d-%H%M%S)"
OUT_DIR="build/device-bench-${STAMP}"
mkdir -p "${OUT_DIR}"

echo "Device info:"
"${ADB[@]}" shell getprop ro.product.model | tee "${OUT_DIR}/device_model.txt"
"${ADB[@]}" shell getprop ro.build.version.release | tee "${OUT_DIR}/android_version.txt"

if [[ "${SKIP_BUILD}" == "false" ]]; then
    echo "Building FOSS APK..."
    bash gradlew assembleFoss -Pdist=foss --no-daemon
fi

APK_PATH="$(find app/build/outputs/apk -type f -name '*foss*.apk' | head -n 1 || true)"
if [[ -z "${APK_PATH}" ]]; then
    echo "ERROR: No FOSS APK found under app/build/outputs/apk." >&2
    exit 1
fi

echo "Installing ${APK_PATH}..."
"${ADB[@]}" install -r "${APK_PATH}"

echo "Running Macrobenchmarks (:baseline-profile:connectedBenchmarkAndroidTest)..."
bash gradlew :baseline-profile:connectedBenchmarkAndroidTest -Dorg.gradle.isolated-projects=false --console=plain \
    | tee "${OUT_DIR}/macrobenchmark.log"

PKG="$("${ADB[@]}" shell pm list packages | grep -E 'inkcurl|tachiyomi|mihon' | head -n 1 | sed 's/package://g' | tr -d '\r' || true)"
if [[ -n "${PKG}" ]]; then
    echo "Capturing dumpsys meminfo for ${PKG}..."
    "${ADB[@]}" shell dumpsys meminfo "${PKG}" > "${OUT_DIR}/meminfo.txt" || true
fi

echo "Done. Results saved under ${OUT_DIR}/"
