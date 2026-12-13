# InkCurl — Google Colab AI Lab Delivery Report

- **Target Repository:** `starwolf0007/InkCurl` (Base: `personal-main @ a8720f9ca`)
- **Project Lead:** Lemmy
- **Cost:** `$0/month` (free Colab T4 tier, free GitHub/Drive/Docs, open-weight CC BY-NC 4.0 JaNai models + zero-weight geometric/heuristic algorithms)
- **Neon Correction Note:** Per Bryan's explicit correction, **"Neon" refers to Gemini 4 Neon (Orchestrator planner)** alongside Gemini 4 Hydrogen (executor). **No Neon PostgreSQL database was provisioned**, and `#lfi8j9` Storefront Trends v2 + Android offline/sync behavior remain completely untouched.

---

## 1. Integration Status & Tooling Check

| Integration | Status | Details & Evidence |
|---|---|---|
| **Orchestrator (Neon / Hydrogen)** | **Operational** | Two-phase plan-and-execute active in this session. |
| **GitHub (`gh` + git)** | **Operational** | Fixed PR #31 (`codex/shinku-cheap-wins @ f1f4549`, Actions run `49178983607`) and cut isolated branch `antigravity/colab-ai-lab` from `a8720f9ca`. |
| **Crosswalk (`inkcurl`)** | **Operational** | Checked `#og68xl`, `#lfi8j9`, `#j4ulqp`, `#jcdq04`, `#rigbib`; completed `#j4ulqp` and posted PR #31 return `#npx4iw` to Lemmy. |
| **Google Drive / Google Docs** | **Operational** | Read Handoff v2 + AI audits in `03 Projects/InkCurl`; uploaded notebook & report to Drive folder `129aQmBNf0bsyWL0FDXjucZsizjemIOcI`. |
| **Google Colab CLI / MCP** | **Not installed in VM** | No `colab` CLI or Colab MCP binary is present in `/opt/antigravity/bin` or environment PATH, so interactive GPU execution cannot launch headless from the VM. **Workaround ready:** Self-contained `nbformat 4.5` notebook committed to GitHub + 1-click Colab URL + Drive copy for Bryan to run on free T4 GPU. |
| **Notion MCP / CLI** | **Not connected** | Notion is present in the plugin catalog (`/mnt/disks/antigravity_plugins/plugins/notion`) but not authenticated/connected for this conversation. Surfaced Notion connection card to Bryan. |

---

## 2. Working Branches & Commits

1. **PR #31 Blocker Branch (`codex/shinku-cheap-wins`) — Pushed:** `f1f4549946989ddf0e0c031f02d0fc92968c27ee` (`f1f4549`)
   - Exact diff: `data/src/test/java/tachiyomi/data/ExtensionReliabilityTest.kt` only (`import okio.Source` + `(compressed as Source).gzip()`).
   - Local tests: `ExtensionReliabilityTest` 2/2 PASS, `BackupFilenameTest` 1/1 PASS; `git merge-tree` vs `personal-main @ a8720f9ca` exited `0` (clean).
   - GitHub Actions run [`49178983607`](https://github.com/starwolf0007/InkCurl/actions/runs/49178983607): 102 XML suites, **731 tests executed, 727 PASSED, 0 errors, 0 skipped** (`ExtensionReliabilityTest` 2/2 PASS, `BackupFilenameTest` 1/1 PASS); only 4 failures are the 4 known designed sync baseline reds (`SyncHardeningManagerTest` T2/T4, `SyncHardeningStoreTest` T3).
2. **Colab AI Lab Branch (`antigravity/colab-ai-lab`) — Cut cleanly from `origin/personal-main @ a8720f9ca`:**
   - Contains ONLY `tools/inkcurl_colab_lab/` + `AG-STATUS.md`. Zero Android Kotlin/Gradle/sync/WebGPU production files touched.

---

## 3. Reproducible Colab Notebook & Fixtures

- **Notebook:** [`tools/inkcurl_colab_lab/InkCurl_AI_Lab.ipynb`](InkCurl_AI_Lab.ipynb) (`nbformat 4.5`, 11 cells, syntax-validated with `ast.parse` and `nbformat.validate`)
- **1-Click Launch URL:** `https://colab.research.google.com/github/starwolf0007/InkCurl/blob/antigravity/colab-ai-lab/tools/inkcurl_colab_lab/InkCurl_AI_Lab.ipynb`
- **Model Scope Check:** Aligns with Bryan's settled color decision — uses `MangaJaNai_V1_ONNX_fp16.7z` (`1200p`/`1600p`/`1920p`) for B&W and `IllustrationJaNai_V3_ONNX_fp16.7z` **`SPAN_S` (denoise + detail) only** (`FDAT_M` excluded). Enforces both archive and per-`.onnx` SHA-256 verification before execution.
- **Privacy & Content Safety:** 100% deterministic synthetic fixtures generated locally (`synthetic_fixtures.py`). Zero copyrighted pages, zero library metadata, zero user reading history.

---

## 4. Benchmark Results (Local CPU Sandbox) & Limitations

**Environment:** Headless Linux `6.18.65-x86_64`, Python `3.12.16`, 2 vCPU, NumPy `2.5.5`, Pillow `13.0.0`, Matplotlib `3.11.2`, SciPy (`ndimage`), ONNX Runtime `1.32.0` available (`CUDAExecutionProvider` unavailable in headless VM). Process peak RSS: `233.13 MiB`; full suite runtime: `33.49 s`.

> **CRITICAL LIMITATION:** Every latency and RSS figure below comes from headless CPU execution on synthetic PNG/JPEG pages. **Neither these CPU timings nor Colab T4 GPU runs establish physical latency, thermal throttling, or whole-app PSS on Bryan's Moto Razr Fold or 6 GB TCL NXTPAPER tablets.** Physical timings must come from on-device instrumentation (`Crosswalk #eq68i1`).

### 4.1 AI Image Enhancement & JaNai Policy / 6 GB Memory Analysis
*(Classical baselines measured on synthetic 0.5x degraded `392x572 -> 784x1144` pairs; live ONNX FP16 MangaJaNai + SPAN_S GPU crops execute in Colab T4 Cell 2–3.)*

| Page Fixture (2x Target `784x1144`) | Nearest | Bilinear | Bicubic | Lanczos | Unsharp-Lanczos |
|---|---|---|---|---|---|
| **B&W Screentone Manga** (PSNR / SSIM / Sharpness) | 15.12 dB / 0.7323 / 0.132 | 14.89 dB / 0.7043 / 0.013 | 15.44 dB / 0.7454 / 0.021 | 15.69 dB / 0.7626 / 0.022 | **17.24 dB / 0.8478 / 0.063** (82.4 ms CPU) |
| **Color Comic** (PSNR / SSIM / Sharpness) | 23.48 dB / 0.9380 / 0.290 | 23.41 dB / 0.9403 / 0.020 | 23.99 dB / 0.9434 / 0.027 | 24.19 dB / 0.9440 / 0.027 | **25.74 dB / 0.9437 / 0.067** (78.2 ms CPU) |

Visual grid saved to `outputs/enhancement_comparison.png`.

**JaNai Policy & Analytical Peak RAM Check (`JaNaiUpscalePolicy` mirror):**
- `784x1145` B&W (`MANGA_1200P`): **UPSCALE** — 24 tiles @256px (6 GB TCL, est. `231.2 MiB` delta) / 6 tiles @512px (Razr Fold, est. `286.0 MiB` delta).
- `784x1145` Color (`ILLUSTRATION_V3_SPAN_S_DENOISE`): **UPSCALE** — 24 tiles @256px (`158.2 MiB` est. delta, `0.85 MB` weights) / 6 tiles @512px (`213.0 MiB` est. delta). Note from `#newer-upscalers-audit`: `SPAN_S` is tiny on disk (`852 KiB`) yet compute-dense (`~1,170 GFLOP/MP`), so only actual device/T4 latency confirms practical turn-ahead preload margin.
- `1200x1800` & `1988x3057` pages: **SKIP** (`ALREADY_HIGH_RES`), protecting 6 GB TCL devices from ~97 MiB raw RGBA output pages.

### 4.2 Bubble Zoom Detection (12 Pages, 6 Categories, 36 GT Bubbles + Hard Negatives)
Visual grid: `outputs/bubble_zoom_comparison.png`

| Candidate | Precision | Recall | F1 | Matched IoU | Clean / Spiky | Broken Rim (3 px) | Dark Inverted | Tinted Gray | Hard Negatives FP | Median ms/pg (Py CPU) |
|---|---|---|---|---|---|---|---|---|---|---|
| **InkCurl Baseline (`BubbleZoom.kt`)** | 1.000 | 0.500 | 0.667 | 0.974 | 8/8, 8/8 | 0/6 | 0/6 | 0/6 | **0** (2/2 pos) | 229.5 ms |
| **V1: Baseline + Gap-Bridge** | 1.000 | 0.667 | 0.800 | 0.976 | 8/8, 8/8 | **6/6** | 0/6 | 0/6 | **0** (2/2 pos) | 842.8 ms |
| **V2: Dual-Polarity + Tinted** | **1.000** | **1.000** | **1.000** | **0.979** | 8/8, 8/8 | **6/6** | **6/6** | **6/6** | **0** (2/2 pos) | 1111.9 ms |

*Takeaway:* Zero-weight morphological gap-bridging + dual-polarity / tinted detection eliminates all 3 synthetic failure modes with `0` false positives across clouds, eyes, gloves, and specks. On Android Kotlin (`InkMap`), triggering gap-bridge only when baseline flood escapes reduces runtime cost dramatically.

### 4.3 Manga Panel Detection & Reading Order (8 Synthetic RTL/LTR Pages)
Visual grid: `outputs/panel_order_comparison.png`

| Algorithm | Mean Panel Recall | Exact Reading Order Pages | Mean Pairwise Concordance | Median ms/pg (Py CPU) |
|---|---|---|---|---|
| **`PanelZoom.kt` Baseline** | 0.625 | 2 / 8 | 0.450 | 66.3 ms |
| **V1: Polarity-Aware + Component DAG** | **0.938** | **4 / 8** | **0.700** | 76.5 ms |

*Findings & Honest Gaps:* Polarity detection fixed **both** black-gutter flashback pages (`0/4 -> 4/4` exact RTL & LTR) and lifted diagonal cut recall from `0.5` to `1.0`. Staggered multi-tier RTL/LTR pages hit 100% panel recall under both approaches, where column-first top-to-bottom traversal (`[0, 3, 1, 2, 4]`) was chosen over zigzag (`[0, 1, 2, 3, 4]`); diagonal polygon overlap swapped `#1/#2` due to bounding-box Y-overlap tie-breaking (centroid-Y sorting would resolve this cleanly); bleed + inset pages stay an open edge case (`1/2` recall).

### 4.4 Atmospheric Audio Scene Classification & Hysteresis
Visual plot: `outputs/audio_scene_summary.png`

- **Zero-weight (`0 B` APK delta) classifier on 30 pages (5 moods × 6):** `24 / 30` (**80.0%**) accuracy at `15.9 ms/pg` CPU (`rain_storm` 6/6, `city_night` 6/6, `quiet_slice_of_life` 6/6, `horror_suspense` 6/6; `action_battle` 0/6 misclassified into `quiet` because sparse 72-ray synthetic speedlines scored `edge_density < 0.16` above `mean_luma >= 185`).
- **Chapter Hysteresis (`dwell_pages = 2` on 15-page chapter arc):** Reduced jarring audio track transitions from **5 raw switches → 3 smooth transitions**, cleanly suppressing a 1-page flashback outlier.

---

## 5. Expected Operating Costs

- **Cloud Compute / Colab:** **$0/month** (free T4 GPU / CPU runtime).
- **Database / Storage:** **$0/month** (Neon PostgreSQL disregarded per Bryan's correction; Drive & GitHub within free/existing account limits; zero external paid APIs).
- **On-Device Model Storage:** `0 B` bundled in APK (`~101 MB` optional on-demand B&W pack + `~1.7 MB` optional `SPAN_S` color pair stored in user cache/files only when opted in).

---

## 6. Recommended Next Implementation Step & Authorizations Needed

### Recommended Next Engineering Step (after current `#i3mvmg` / `#xr7pvf` queue)
1. **Low-risk Android quick win (zero weights, zero APK bloat):** Port **Bubble Zoom V1/V2** (`broken_outline` gap-bridge fallback on flood escape + `dark_inverted` bubble support) and **PanelZoom border polarity detection** (`dark_gutter` border check) to Kotlin under `webgpuviewer/`, backed by unit tests on synthetic bitmaps + Bryan's validation on real pages.
2. **Next Lab Validation:** Bryan runs `InkCurl_AI_Lab.ipynb` once in Colab T4 GPU to generate real `MangaJaNai V1` + `IllustrationJaNai V3 SPAN_S` quality crops and T4 baseline numbers, then records physical Razr Fold & 6 GB TCL timing/PSS on v1.8.28+ (`#eq68i1`).

### What Needs Bryan's Decision / Action
1. **Connect Notion plugin** (card presented in chat) if direct Notion Journey Log updates are still wanted from Antigravity.
2. **Click the 1-click Colab URL** (`Runtime → T4 GPU → Run all`) for live GPU JaNai visual crops & timings.
3. **PR #31 merge decision** once Lemmy completes independent review of `f1f4549` / CI run `49178983607`.
4. **Coordinate device timing run (`#eq68i1`)** for real Razr Fold & 6 GB TCL ms/page and memory metrics.
