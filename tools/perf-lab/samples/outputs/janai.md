# Benchmark comparison — janai-candidate.synthetic.json vs janai-baseline.synthetic.json

> **SYNTHETIC SAMPLE INPUTS** — at least one input file is a labelled synthetic sample. These numbers are invented for tool validation and are NOT device measurements.

- Format: InkCurl JaNai device benchmark (inkcurl-janai-benchmark/1)
- Threshold: ±10% (lower is better for every metric compared)
- Baseline: `janai-baseline.synthetic.json` — device motorola SYNTHETIC Razr Fold, app 1.8.35, Android 16, tier FLAGSHIP
- Candidate: `janai-candidate.synthetic.json` — device motorola SYNTHETIC Razr Fold, app 1.8.36, Android 16, tier FLAGSHIP
- Result: **REGRESSION beyond threshold** — 3 improved, 21 unchanged, 5 regressed, 0 missing

## Warnings

- baseline sustained run heated the device (thermal status 0 -> 1); later pages may be throttled.
- candidate sustained run heated the device (thermal status 0 -> 2); later pages may be throttled.

## Results

| Benchmark | Metric | Baseline | Candidate | Δ | Verdict |
|---|---|---:|---:|:--:|---|
| boundary_width_1200x800 | pssPeakKb.max | 402,900 KB | 403,000 KB | +0.0% | unchanged |
| boundary_width_1200x800 | wallMs.median | 4.00 ms | 4.00 ms | +0.0% | unchanged |
| production_manga_800x1200 | elapsedMs.median | 302.0 ms | 348.0 ms | +15.2% | regressed |
| production_manga_800x1200 | elapsedMs.p90 | 305.0 ms | 352.0 ms | +15.4% | regressed |
| production_manga_800x1200 | pssPeakKb.max | 946,000 KB | 953,000 KB | +0.7% | unchanged |
| production_manga_800x1200 | wallMs.median | 322.0 ms | 369.0 ms | +14.6% | regressed |
| tile256_manga_800x1200 | elapsedMs.median | 425.0 ms | 428.0 ms | +0.7% | unchanged |
| tile256_manga_800x1200 | elapsedMs.p90 | 432.0 ms | 430.0 ms | -0.5% | unchanged |
| tile256_manga_800x1200 | pssPeakKb.max | 912,000 KB | 910,000 KB | -0.2% | unchanged |
| tile256_manga_800x1200 | wallMs.median | 448.0 ms | 449.0 ms | +0.2% | unchanged |
| tile512_color_800x1200 | elapsedMs.median | 910.0 ms | 911.5 ms | +0.2% | unchanged |
| tile512_color_800x1200 | elapsedMs.p90 | 920.0 ms | 918.0 ms | -0.2% | unchanged |
| tile512_color_800x1200 | pssPeakKb.max | 995,000 KB | 994,000 KB | -0.1% | unchanged |
| tile512_color_800x1200 | wallMs.median | 949.0 ms | 950.0 ms | +0.1% | unchanged |
| tile512_manga_800x1200 | elapsedMs.median | 305.0 ms | 270.0 ms | -11.5% | improved |
| tile512_manga_800x1200 | elapsedMs.p90 | 310.0 ms | 272.0 ms | -12.3% | improved |
| tile512_manga_800x1200 | pssPeakKb.max | 948,000 KB | 947,000 KB | -0.1% | unchanged |
| tile512_manga_800x1200 | wallMs.median | 324.0 ms | 290.0 ms | -10.5% | improved |
| boundary_width_1200x800 | outcome | Skipped | Skipped | — | unchanged |
| fallback_animated_gif | outcome | Skipped | Skipped | — | unchanged |
| fallback_missing_weights | outcome | MissingWeights | MissingWeights | — | unchanged |
| production_manga_800x1200 | outcome | Upscaled | Upscaled | — | unchanged |
| tile256_manga_800x1200 | outcome | Upscaled | Upscaled | — | unchanged |
| tile512_color_800x1200 | outcome | Upscaled | Upscaled | — | unchanged |
| tile512_manga_800x1200 | outcome | Upscaled | Upscaled | — | unchanged |
| sustained (per-page series) | perPageElapsedMs.median | 305.0 ms | 319.0 ms | +4.6% | unchanged |
| sustained (per-page series) | perPageElapsedMs.p90 | 310.0 ms | 345.0 ms | +11.3% | regressed |
| sustained (per-page series) | peakPssKb | 965,000 KB | 975,000 KB | +1.0% | unchanged |
| sustained (per-page series) | perPageElapsedMs.drift | 3.33 % | 14.50 % | +11.2 pp | regressed |

## Notes

- sustained (per-page series) / perPageElapsedMs.drift: delta is percentage points of drift (last-third vs first-third median)

## Sustained session detail

| File | Pages median | First-third median | Last-third median | Drift |
|---|---:|---:|---:|---:|
| baseline | 305.0 ms | 300.0 ms | 310.0 ms | +3.3% |
| candidate | 319.0 ms | 300.0 ms | 343.5 ms | +14.5% |

