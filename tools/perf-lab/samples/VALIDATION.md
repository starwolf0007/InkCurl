# Comparator validation log

**All sample files in this directory are SYNTHETIC.** Every number in them
was invented to exercise `../compare_benchmarks.py`; none of it came from a
device. Real result files never live here — they are archived under
`tools/perf-lab/results/` (see `../README.md`).

Reproduce with:

```bash
bash tools/perf-lab/samples/run_validation.sh
```

Generated reports from the run are kept in `outputs/` as evidence.

## Run of 2026-12-13 (Phase 4 build, branch remy/perf-lab-regression-workflow)

17 checks, all PASS:

| Case | Inputs | Expected | Got |
|---|---|---|---|
| 1 | macro-baseline vs macro-candidate-regression | exit 1 | 1 |
| 1a | startup timeToInitialDisplayMs 1000.0 → 880.0 ms | −12.0%, improved | PASS |
| 1b | grid frameDurationCpuMs 12.0 → 12.6 ms | +5.0%, unchanged | PASS |
| 1c | shelf frameDurationCpuMs 10.0 → 12.0 ms | +20.0%, regressed | PASS |
| 1d | frameOverrunMs absent in candidate | reported missing | PASS |
| 1e | startupMemory benchmark absent in candidate | reported missing | PASS |
| 1f | synthetic-input banner in report | shown | PASS |
| 2 | macro-baseline vs macro-candidate-clean | exit 0 | 0 |
| 2a | headline | "No regression beyond threshold" | PASS |
| 2b | startup 1000.0 → 870.0 ms | −13.0%, improved | PASS |
| 3 | janai-baseline vs janai-candidate | exit 1 | 1 |
| 3a | tile512 elapsedMs.median 305 → 270 ms | −11.5%, improved | PASS |
| 3b | production elapsedMs.median 302 → 348 ms | +15.2%, regressed | PASS |
| 3c | fallback_missing_weights outcome | unchanged (MissingWeights) | PASS |
| 3d | sustained drift row | present, regressed (+3.3% → +14.5%, +11.2 pp) | PASS |
| 3e | sustained detail table | present | PASS |
| 4 | macro baseline vs janai candidate | exit 2 (format mismatch) | 2 |
