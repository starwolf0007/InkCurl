# AG-STATUS — JaNai Page-Level 2x Upscaling Spike

- **Branch:** `antigravity/janai-upscale-spike` (base: `origin/personal-main @ 25d0f40`, `v1.8.27`)
- **Owner:** Antigravity (spike); Remy (verification); Bryan Hanbury (go/no-go & merge)

## Done
- Runtime chosen: **ONNX Runtime Android (`com.microsoft.onnxruntime:onnxruntime-android:1.20.0`)** — runs both MangaJaNai 2x ESRGAN (official FP16 ONNX) and IllustrationJaNai-DeJPEG 2x FDAT M (transformer architecture unsupported in NCNN-Vulkan without custom shaders).
- Added default-OFF toggle `ReaderPreferences.janaiPageUpscaling` in `SettingsReaderScreen` (WebGPU section) & `WebGpuConfig`.
- Implemented `JaNaiUpscalePolicy.kt` (grayscale vs color detection, height-matched MangaJaNai 1200p/1600p/1920p vs IllustrationJaNai FDAT M, conditional cutoff `< 1200px` wide / `< 1.85 MP`, 6 GB TCL RAM guard).
- Implemented tiled ONNX `JaNaiPageUpscaler.kt` hooked into `WebGpuViewer.decodeReaderPage(...)` before `ImageDecoder.open(...)` so stretch/smart-fit and 3D page curl work unchanged and bubble zoom remains untouched.
- Added `JaNaiUpscalePolicyTest.kt` and full `JANAI_SPIKE_REPORT.md`.

## Next
- Wait for `:app:compileDebugKotlin` + `JaNaiUpscalePolicyTest`, push spike branch, post report to Handoff v2 + Crosswalk (`Muse`).

## Blockers
- Live physical-device ms/page timing requires running on Bryan's Razr Fold / TCL tablet once `.onnx` weights are placed in `filesDir/models/janai/`.
