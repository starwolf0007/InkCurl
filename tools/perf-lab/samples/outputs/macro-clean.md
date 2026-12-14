# Benchmark comparison — macro-candidate-clean.synthetic.json vs macro-baseline.synthetic.json

> **SYNTHETIC SAMPLE INPUTS** — at least one input file is a labelled synthetic sample. These numbers are invented for tool validation and are NOT device measurements.

- Format: AndroidX macrobenchmark JSON (androidx.benchmark)
- Threshold: ±10% (lower is better for every metric compared)
- Baseline: `macro-baseline.synthetic.json` — device Pixel 6, fingerprint synthetic/baseline-fingerprint
- Candidate: `macro-candidate-clean.synthetic.json` — device Pixel 6, fingerprint synthetic/candidate-fingerprint
- Result: **No regression beyond threshold** — 1 improved, 4 unchanged, 0 regressed, 0 missing

## Results

| Benchmark | Metric | Baseline | Candidate | Δ | Verdict |
|---|---|---:|---:|:--:|---|
| mihon.baselineprofile.ColdStartupBenchmark.startupCompilationBaselineProfiles | timeToInitialDisplayMs | 1,000.0 ms | 870.0 ms | -13.0% | improved |
| mihon.baselineprofile.LibraryBenchmarks.gridScrollCoverLoadingFrameTiming | frameDurationCpuMs | 12.00 ms | 12.30 ms | +2.5% | unchanged |
| mihon.baselineprofile.LibraryBenchmarks.gridScrollCoverLoadingFrameTiming | frameOverrunMs | 0.80 ms | 0.82 ms | +2.5% | unchanged |
| mihon.baselineprofile.LibraryBenchmarks.shelfDeckCoverLoadingFrameTiming | frameDurationCpuMs | 10.00 ms | 10.40 ms | +4.0% | unchanged |
| mihon.baselineprofile.MemoryBenchmarks.startupMemory | memoryHeapSizeMaxBytes | 150,000,000 bytes | 148,500,000 bytes | -1.0% | unchanged |

