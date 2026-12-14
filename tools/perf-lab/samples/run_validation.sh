#!/usr/bin/env bash
# Validates tools/perf-lab/compare_benchmarks.py against the SYNTHETIC sample
# files in this directory. All numbers in the samples are invented; nothing
# here is a device measurement. Generated reports land in samples/outputs/.
set -u
cd "$(dirname "$0")"
COMPARE="../compare_benchmarks.py"
mkdir -p outputs
failures=0

check() { # name, expected, actual
  if [ "$2" = "$3" ]; then
    echo "PASS: $1 (got $3)"
  else
    echo "FAIL: $1 (expected $2, got $3)"
    failures=$((failures + 1))
  fi
}

grep_check() { # name, pattern, file
  if grep -q "$2" "$3"; then
    echo "PASS: $1"
  else
    echo "FAIL: $1 (pattern '$2' not found in $3)"
    failures=$((failures + 1))
  fi
}

echo "== Case 1: macrobenchmark, candidate with a regression (expect exit 1)"
python3 "$COMPARE" macro-baseline.synthetic.json macro-candidate-regression.synthetic.json \
  --md-out outputs/macro-regression.md --json-out outputs/macro-regression.json 2>/dev/null
check "exit code" 1 $?
grep_check "startup improved -12.0%" "880.0 ms | -12.0% | improved" outputs/macro-regression.md
grep_check "grid frame time unchanged +5.0%" "12.60 ms | +5.0% | unchanged" outputs/macro-regression.md
grep_check "shelf frame time regressed +20.0%" "12.00 ms | +20.0% | regressed" outputs/macro-regression.md
grep_check "frameOverrunMs reported missing" "frameOverrunMs | 0.80 ms | — | — | missing" outputs/macro-regression.md
grep_check "startupMemory reported missing" "memoryHeapSizeMaxBytes | 150,000,000 bytes | — | — | missing" outputs/macro-regression.md
grep_check "synthetic banner shown" "SYNTHETIC SAMPLE INPUTS" outputs/macro-regression.md

echo "== Case 2: macrobenchmark, clean candidate (expect exit 0)"
python3 "$COMPARE" macro-baseline.synthetic.json macro-candidate-clean.synthetic.json \
  --md-out outputs/macro-clean.md --json-out outputs/macro-clean.json 2>/dev/null
check "exit code" 0 $?
grep_check "no regression headline" "No regression beyond threshold" outputs/macro-clean.md
grep_check "startup improved -13.0%" "870.0 ms | -13.0% | improved" outputs/macro-clean.md

echo "== Case 3: JaNai, candidate with production regression + drift (expect exit 1)"
python3 "$COMPARE" janai-baseline.synthetic.json janai-candidate.synthetic.json \
  --md-out outputs/janai.md --json-out outputs/janai.json 2>/dev/null
check "exit code" 1 $?
grep_check "tile512 median improved" "tile512_manga_800x1200 | elapsedMs.median | 305.0 ms | 270.0 ms | -11.5% | improved" outputs/janai.md
grep_check "production median regressed" "production_manga_800x1200 | elapsedMs.median | 302.0 ms | 348.0 ms | +15.2% | regressed" outputs/janai.md
grep_check "fallback outcome unchanged" "fallback_missing_weights | outcome | MissingWeights | MissingWeights | — | unchanged" outputs/janai.md
grep_check "sustained drift regressed" "perPageElapsedMs.drift" outputs/janai.md
grep_check "sustained detail table present" "Sustained session detail" outputs/janai.md

echo "== Case 4: format mismatch (expect exit 2)"
python3 "$COMPARE" macro-baseline.synthetic.json janai-candidate.synthetic.json \
  --md-out outputs/mismatch.md --json-out outputs/mismatch.json 2>/dev/null
check "exit code" 2 $?

echo
if [ "$failures" -eq 0 ]; then
  echo "ALL CHECKS PASSED"
else
  echo "$failures CHECK(S) FAILED"
  exit 1
fi
