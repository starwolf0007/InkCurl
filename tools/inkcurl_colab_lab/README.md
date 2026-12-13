# InkCurl — Google Colab AI Lab

[![Open In Colab](https://colab.research.google.com/assets/colab-badge.svg)](https://colab.research.google.com/github/starwolf0007/InkCurl/blob/antigravity/colab-ai-lab/tools/inkcurl_colab_lab/InkCurl_AI_Lab.ipynb)

Self-contained, zero-cost AI experimentation & benchmarking harness for **InkCurl** (`starwolf0007/InkCurl`), isolated under `tools/inkcurl_colab_lab/` on branch `antigravity/colab-ai-lab`.

## One-Click Colab Execution (Free T4 GPU)
- Click: `https://colab.research.google.com/github/starwolf0007/InkCurl/blob/antigravity/colab-ai-lab/tools/inkcurl_colab_lab/InkCurl_AI_Lab.ipynb`
- Select **Runtime → Change runtime type → T4 GPU** (free tier).
- Run all cells. The notebook automatically clones `antigravity/colab-ai-lab`, downloads & SHA-256 checks official **MangaJaNai V1 FP16** + **IllustrationJaNai V3 SPAN_S FP16** weights (`FDAT_M` excluded per Bryan's decision), runs classical vs JaNai crops, evaluates Bubble Zoom & Panel Reading Order candidates, models 6 GB TCL vs Razr Fold memory, and tests the zero-weight Atmospheric Audio mood classifier.

## Local CPU Verification (Reproducible Offline)
```bash
python3 run_local_benchmarks.py
```
Outputs go to `outputs/`:
- `benchmark_results_local_cpu.json`
- `enhancement_comparison.png`
- `bubble_zoom_comparison.png`
- `panel_order_comparison.png`
- `audio_scene_summary.png`

## Contents
- `InkCurl_AI_Lab.ipynb` — Google Colab notebook (`nbformat 4.5`)
- `synthetic_fixtures.py` — deterministic synthetic comic/manga/audio test pages (zero copyrighted or personal data)
- `inkcurl_algorithms.py` — faithful Python ports of `InkMap.kt`, `BubbleZoom.kt`, `PanelZoom.kt`, `JaNaiUpscalePolicy.kt`, plus prototype improvements
- `run_local_benchmarks.py` — headless CPU benchmark & comparison plot generator
- `build_notebook.py` — generator + AST/nbformat validator for `InkCurl_AI_Lab.ipynb`
- `COLAB_LAB_REPORT.md` — full findings, cost breakdown (`$0`), hardware disclaimers, and next steps
- `RESEARCH_BACKLOG.md` — 7 documented future AI initiatives (no Android implementation yet)

> **Device Boundary Notice:** Cloud T4 GPU and local CPU timings do **not** measure physical Moto Razr Fold or 6 GB TCL NXTPAPER tablet latency. Real-device timings stay gated on physical device runs (`Crosswalk #eq68i1`).
