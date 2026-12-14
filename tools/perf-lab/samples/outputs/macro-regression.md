# Benchmark comparison — macro-candidate-regression.synthetic.json vs macro-baseline.synthetic.json

> **SYNTHETIC SAMPLE INPUTS** — at least one input file is a labelled synthetic sample. These numbers are invented for tool validation and are NOT device measurements.

- Format: AndroidX macrobenchmark JSON (androidx.benchmark)
- Threshold: ±10% (lower is better for every metric compared)
- Baseline: `macro-baseline.synthetic.json` — device Pixel 6, fingerprint synthetic/baseline-fingerprint
- Candidate: `macro-candidate-regression.synthetic.json` — device Pixel 6, fingerprint synthetic/candidate-fingerprint
- Result: **REGRESSION beyond threshold** — 1 improved, 1 unchanged, 1 regressed, 2 missing

## Results

| Benchmark | Metric | Baseline | Candidate | Δ | Verdict |
|---|---|---:|---:|:--:|---|
| mihon.baselineprofile.ColdStartupBenchmark.startupCompilationBaselineProfiles | timeToInitialDisplayMs | 1,000.0 ms | 880.0 ms | -12.0% | improved |
| mihon.baselineprofile.LibraryBenchmarks.gridScrollCoverLoadingFrameTiming | frameDurationCpuMs | 12.00 ms | 12.60 ms | +5.0% | unchanged |
| mihon.baselineprofile.LibraryBenchmarks.gridScrollCoverLoadingFrameTiming | frameOverrunMs | 0.80 ms | — | — | missing |
| mihon.baselineprofile.LibraryBenchmarks.shelfDeckCoverLoadingFrameTiming | frameDurationCpuMs | 10.00 ms | 12.00 ms | +20.0% | regressed |
| mihon.baselineprofile.MemoryBenchmarks.startupMemory | memoryHeapSizeMaxBytes | 150,000,000 bytes | — | — | missing |

## Notes

- mihon.baselineprofile.LibraryBenchmarks.gridScrollCoverLoadingFrameTiming / frameOverrunMs: absent in candidate
- mihon.baselineprofile.MemoryBenchmarks.startupMemory / memoryHeapSizeMaxBytes: absent in candidate

