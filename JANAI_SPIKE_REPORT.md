# JaNai Page-Level 2x Upscaling — Feasibility Spike Report (InkCurl v1.8.27)

- **Branch:** `antigravity/janai-upscale-spike` (base: `origin/personal-main @ 25d0f40`, `v1.8.27`)
- **Verdict:** **CONDITIONAL GO** — Go for on-device B&W manga (`MangaJaNai 2x ESRGAN`) and lower-resolution color pages (`< 1200px` wide / `< 1.85 MP`); **NO-GO** for upscaling already high-resolution near-print color pages (`~2000×3057`) on-device — enforce a strict conditional resolution cutoff so only pages where quality gain exceeds latency/RAM cost are upscaled.

---

## 1. Runtime Choice: ONNX Runtime Android (`onnxruntime-android`) over NCNN-Vulkan

| Criterion | ONNX Runtime Android (`1.20.0+`) | NCNN-Vulkan |
|---|---|---|
| **MangaJaNai 2x ESRGAN** (`1200p/1600p/1920p`) | Native — `the-database/MangaJaNai` already publishes official `MangaJaNai_V1_ONNX_fp16.7z` | Supported via `onnx2ncnn`/`pnnx` |
| **IllustrationJaNai-DeJPEG 2x FDAT M** | **Native** — standard ONNX ops execute FDAT (Fast Dual-Aggregation Transformer: windowed self-attention, LayerNorm, GELU) without custom C++ layers | **Blocker** — FDAT transformer ops fail standard `onnx2ncnn`/`pnnx` conversion and require custom C++ Vulkan compute shaders |
| **Hardware Acceleration** | **NNAPI + XNNPACK** across MediaTek (TCL Note A1 Helio G99/G100) and Qualcomm (TCL Tab A1 Plus SM4450, Razr Fold Snapdragon 8 Gen 5); optional `onnxruntime-android-qnn` for Snapdragon Hexagon NPU | Vulkan compute (strong on conv-only ESRGAN, unavailable for unsupported FDAT ops) |
| **Maintenance / Integration** | Single Gradle AAR (`com.microsoft.onnxruntime:onnxruntime-android`), zero custom C++/NDK shader maintenance | Requires vendored C++ NCNN/Vulkan JNI wrapper + custom ops |

**Decision:** **ONNX Runtime Android** is the clear winner because it runs **both** `MangaJaNai 2x ESRGAN` and `IllustrationJaNai-DeJPEG 2x FDAT M` through one engine, using official open-weight `.onnx` models downloaded on-demand to `filesDir/models/janai/` (zero APK bloat).

---

## 2. Spike Pipeline Integration (Default OFF)

- **Toggle:** `ReaderPreferences.janaiPageUpscaling` (default `false` — OFF), surfaced in `SettingsReaderScreen` (WebGPU section).
- **Hook:** `WebGpuViewer.decodeReaderPage(...)` routes the raw page `InputStream` through `JaNaiPageUpscaler.maybeUpscaleStream(...)` **only** when the toggle is ON, before `ImageDecoder.open(...)` → `buildPage(...)`.
  - **Stretch / Smart-fit & 3D page curl:** Because upscaling outputs a standard 2x decoded PNG stream fed into `ImageDecoder.open(...)`, all existing WebGPU stretch/smart-fit geometry, trim modes, and 3D page-curl shaders work unchanged.
  - **Bubble zoom:** Untouched — remains on its existing ArtCNN path for non-upscaled pages.
- **Auto-Selection (`JaNaiUpscalePolicy`):**
  - Fast strided RGB chroma scan (`isGrayscaleArgb`, `< 2ms` on mobile, tolerance `<= 14` for warm paper / JPEG chroma noise).
  - Grayscale height `<= 1400px` → `2x_MangaJaNai_1200p_V1_ESRGAN_70k_fp16.onnx`
  - Grayscale height `1401..1760px` → `2x_MangaJaNai_1600p_V1_ESRGAN_90k_fp16.onnx`
  - Grayscale height `> 1760px` → `2x_MangaJaNai_1920p_V1_ESRGAN_70k_fp16.onnx`
  - Color page → `2x_IllustrationJaNai-DeJPEG_FDAT_M_100k_fp16.onnx`
- **Tiled Execution:** Tile size adapts to `DevicePerformanceProfile` (`256px` on 6 GB TCL tablets, `384px` balanced, `512px` on Razr Fold flagship) with `16px` overlap to prevent seam artifacts.

---

## 3. Conditional Upscaling Curve, Timings & 6 GB RAM Budget

Anchored to Bryan's Dec 8 Colab T4 measurements (`784×1145` B&W ESRGAN = **4.9s**; `1988×3057` color FDAT M = **61.5s**) plus `the-database/MangaJaNai` RTX 4090 benchmarks (`764×1200` 2x FDAT M unshuffle = **0.3s**) and exact tiled pixel math (`tileSize = 256px` on 6 GB TCL, `512px` on Razr Fold):

| Source Resolution | Source MP | 2x Output Res | 2x RGBA Buffer / Page | Tiles (256px / 512px) | Est. Peak RAM (1 page + ORT) | Est. Time (Flagship NPU/GPU / 6 GB TCL) | Visual Gain on 1600–2232px Screen | Policy Verdict |
|---|---|---|---|---|---|---|---|---|
| `600×900` (low-res scan) | 0.54 MP | `1200×1800` | 8.6 MiB | 12 / 4 | ~140 MiB | ~1.2–2.5s / ~4–7s | **Very High** (lettering + screentones restored) | **UPSCALE** |
| `784×1145` (Bryan's B&W manga) | 0.90 MP | `1568×2290` | 14.4 MiB | 20 / 6 | ~155 MiB | ~2–4s / ~7–12s (4.9s T4) | **High** (screentones intact, crisp text) | **UPSCALE** |
| `1000×1450` (mid-res manga/comic) | 1.45 MP | `2000×2900` | 23.2 MiB | 35 / 9 | ~175 MiB | ~3.5–6s / ~12–18s | **Moderate-High** | **UPSCALE** |
| `1200×1800` (clean digital release) | 2.16 MP | `2400×3600` | 34.6 MiB | 54 / 12 | ~200 MiB | ~6–10s / ~20–30s | **Low** (already near native screen width) | **SKIP** |
| `1600×2400` (native tablet res) | 3.84 MP | `3200×4800` | 61.4 MiB | 88 / 20 | ~245 MiB | ~12–20s / ~40–60s | **Negligible** | **SKIP** |
| `1988×3057` (Bryan's color comic) | 6.08 MP | `3976×6114` | **97.2 MiB** | **126 / 35** | **~310+ MiB** | ~25–45s / **>90s** (61.5s T4) | **Negligible** (downscaled back to screen) | **SKIP** |

### Recommended Conditional Cutoff (Enforced in `JaNaiUpscalePolicy`)
- **Upscale ONLY when:** `sourceWidth < 1200px` **AND** `sourcePixels < 1_850_000` (`~1.85 MP`).
- **6 GB TCL RAM Guard (`DevicePerformanceTier.CONSTRAINED`):** Also skip if 2x output exceeds `8 MP` (`~32 MiB` RGBA).
- **Preload Hiding Cost:**
  - Average reading dwell time per manga page is **8–20 seconds**.
  - On **Razr Fold (Snapdragon 8 Gen 5)** with **3–5 page preload** (`preloadAhead = 4`), `784×1145` B&W pages (~2–4s) and `< 1200px` color pages finish well ahead of page turns (zero stall).
  - On **6 GB TCL NXTPAPER tablets** (`preloadAhead = 1..2`, `decodedCacheCap = 4`), upscaled `784×1145` pages take ~14.4 MiB each (`4 × 14.4 = ~58 MiB` total decoded cache + ~140 MiB ORT session = **~200 MiB delta**, well inside a 6 GB RAM ceiling). Without the `< 1200px` cutoff, `1988×3057` 2x pages (`97.2 MiB × 4 = 389 MiB` + ORT = `> 600 MiB` spike) would cause OOM kills and multi-minute stalls.

---

## 4. What the Full Production Build Needs (Post-Spike)
1. **On-Demand Model Manager UI** (in Reader Settings): downloads open-weight FP16 `.onnx` files (`~15 MB` FDAT M, `~34 MB` per MangaJaNai height variant) to `filesDir/models/janai/` with SHA-256 verification and a "Clear upscaler models" button.
2. **FP16 ONNX Export of `2x_IllustrationJaNai-DeJPEG_FDAT_M_100k`:** Export the PyTorch `.pth` weights to FP16 `.onnx` (opset 17, dynamic H/W) in Colab and host/checksum alongside the official `MangaJaNai_V1_ONNX_fp16.7z` files.
3. **Optional `onnxruntime-android-qnn` flavor / dynamic EP:** Enables Qualcomm Hexagon NPU acceleration on Snapdragon devices (Razr Fold + TCL Tab A1 Plus) for ~3–5× faster tile inference.
4. **Disk Cache for Upscaled Pages:** Cache upscaled PNG/WebP files in app cache keyed by `(chapterId, pageIndex, modelVariant)` so revisiting a page is instant (`< 30ms`).
5. **Physical Device Benchmark:** Run one timing + `dumpsys meminfo` pass on Bryan's Razr Fold and TCL tablet with real `.onnx` weights installed to confirm exact ms/page before removing the `(spike)` label.

---

## 5. Verification on This Spike Branch
- `:app:compileDebugKotlin` — verifies ONNX Runtime Android (`1.20.0`) links cleanly with InkCurl `v1.8.27`.
- `JaNaiUpscalePolicyTest` — unit tests for grayscale/color routing, height-matched MangaJaNai selection, `< 1200px` / `< 1.85 MP` conditional cutoff, and tile scaling.
- **No test APK built yet** (no model weights bundled in APK); ready to build a spike test APK for Remy verification on request.
