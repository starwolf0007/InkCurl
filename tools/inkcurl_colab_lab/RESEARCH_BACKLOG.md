# InkCurl — Future Research Backlog (Documentation Only)

**Scope:** Research concepts documented without Android implementation. No app code, Gradle dependency, sync payload, or release is modified here.

All future AI features remain gated by InkCurl's non-negotiables:
- **6 GB TCL NXTPAPER & Moto Razr Fold safety** (strict RAM ceiling, fake-glass tinting, zero stacked blur).
- **Offline-first & zero telemetry** (no reading history, covers, or images sent to external cloud APIs unless user-opted; never bundle heavyweight models inside the base APK).
- **License gate** (explicitly exclude AGPL-3.0 weights such as Ultralytics YOLO11/YOLO26 and unverified-license dumps without owner sign-off).

---

## 1. Smart Panel Navigation
- **Problem:** Classical `PanelZoom.panelOrder` works well on clean white-gutter grids, but struggles on black-gutter flashbacks, staggered/L-shaped panels, diagonal cuts, and borderless bleed spreads.
- **Measured Gap (from Colab Lab synthetic benchmark):** See `outputs/benchmark_results_local_cpu.json` (`panelzoom_baseline` vs `v1_polarity_dag`).
- **Low-Risk Path:** Add border-polarity auto-detection + topological connected-component DAG sorting on `InkMap` first (`0 B` weights, MIT/repo-owned, <10 ms on mobile CPU). Hold neural segmentation (`opencomic-ai-panels` CC BY 4.0, ~2.49 MB) as a Razr-only research trial later after measuring actual NPU/GPU latency (~290 GFLOP/page rules out 6 GB Helio G99/SD4 Gen 2 live inference).

## 2. Manga OCR & Translation
- **Problem:** Non-translated raw Japanese/Korean/Chinese chapters need isolated, per-bubble OCR + lightweight dictionary/gloss lookup without streaming full pages to a remote cloud service.
- **On-Device Constraints:**
  - *Stage A (Text box detection):* Only extract text inside an explicitly user-tapped Bubble Zoom region (never full-page continuous OCR), bounding inference crop to ~256–512 px.
  - *Stage B (Recognition):* Candidate compact weights include quantized Manga-OCR / PaddleOCR mobile INT8 (~4–14 MB, Apache-2.0) downloaded on-demand like JaNai models.
  - *Stage C (Translation):* Compact offline NMT (e.g., Marian/OPUS-MT INT8 quantized or ML Kit per-language pack on-demand, keeping base APK untouched) or optional user-supplied Gemini BYO-key pass inside `GeminiApi`.
- **Gate:** Never decode or retain OCR models in memory unless user opens an explicit "Translate Bubble" action; unload immediately on reader exit.

## 3. Intelligent Library Categorization
- **Problem:** Large local CBZ/archive libraries accumulate uncategorized downloads lacking uniform `ComicInfo.xml` genre/era tags.
- **Zero-Weight First Pass:** Deterministic metadata classifier combining source tags, title keywords, page count, aspect ratio, color-vs-grayscale ratio (`JaNaiUpscalePolicy.isGrayscaleArgb`), and `ComicInfo.xml` schema mapping -> auto-proposes tags (`Manga`, `Western Comic`, `Webtoon/Long-strip`, `Classic <2010`, `B&W`, `Full Color`) locally in SQLite during manual library refresh.
- **Neural Stage (Deferred):** Tiny frozen text+cover embedding head run strictly inside WorkManager while charging on Wi-Fi, never during scrolling on UI thread; strictly opt-in and local-only (zero Drive sync payload changes unless approved).

## 4. Semantic Vibe Search
- **Problem:** Keyword title search cannot answer natural queries like *"rainy cyberpunk alley with lonely detective"* or *"quiet slice-of-life bookstore"*.
- **Architecture Sketch:**
  - Multimodal tiny vision-language embedder (e.g., MobileCLIP-S0 / SigLIP-tiny INT8, quantized in Colab) precomputes 256–512-d `float16`/`int8` embeddings per **series cover + description** (NOT every page, keeping storage < 2 MB for 1,000 titles) inside local SQLite / binary index.
  - Strictly on-device vector dot-product search; **no remote vector database or cloud query logging**.
- **Colab Benchmark Need:** Measure cover+blurb retrieval recall@5 against synthetic/licensed descriptions and test INT8 quantization accuracy drop before touching Android code.

## 5. Personalized Recommendations
- **Problem:** Help Bryan discover what to read next inside *his own* existing library & Storefront cached shelves without external tracking profiles.
- **Privacy-Safe Design:** 100% on-device lightweight collaborative + content hybrid over local read-completion ratio, bookmarks, and re-read frequency vs local catalog tags & Storefront cached JSON rankings (`ttl_seconds: 21600`).
- **Hard Guardrail:** Reading history, completion timestamps, and genre weights NEVER leave the device (not even to Storefront trend endpoints).

## 6. Atmospheric Audio Scene Detection
- **Current Lab Prototype Status:** Built in `inkcurl_algorithms.py` using `<5 KB` classical luminance, dark-ink, cool-chroma, and Sobel orientation features + 2-page hysteresis (`ChapterAudioHysteresis`) to suppress abrupt track switching on single flashback/impact pages.
- **Integration Alignment (`#rigbib` / `#je07zm`):**
  - Default **OFF** globally, forced **OFF** on `LOW_RAM_POWER` and `EINK_NXTPAPER`.
  - Audio controller must live in `ReaderViewModel` (surviving Moto Razr Fold fold/unfold transitions), obey `AudioFocusRequest`, `ACTION_AUDIO_BECOMING_NOISY`, Silent/DND checks, and stream loops from disk/user SAF folder (`<1.5 MB` APK impact if any minimal CC0/Apache-2.0 loop is bundled).
- **Colab Next Step:** Evaluate a `<500 KB` INT8 MobileNetV3/ShuffleNet mood classifier vs the zero-weight classical heuristic on real CC0 comic samples once Bryan provides/approves a loop & page sample set.

## 7. Lightweight On-Device AI Optimization
- **Focus Areas Benchmarked in Colab Lab:**
  1. **Model Choice by Compute (GFLOP/page), Not Disk Size:** A `0.85 MB` `SPAN_S` net has high FLOP/pixel (~1,170 GFLOP/MP) vs lighter pixel-shuffle nets (`Anime4K-2x-L` / `ArtCNN`), so file size alone misleads mobile battery & latency estimates.
  2. **FP16 vs Dynamic INT8 ONNX Quantization:** Explore INT8 weight packing cleanly in Colab (`onnxruntime.quantization`) and test NNAPI / QNN (Hexagon NPU on Snapdragon 8 Gen 5 & SM4450) vs XNNPACK CPU fallback, remembering WebGPU/GL shaders dislike integer quantized ops (`ConvInteger` fallback pitfall observed in `#ogkalu` audit).
  3. **Tile & Arena Reuse:** Quantify 256×256 (`CONSTRAINED_6GB`) vs 512×512 (`FLAGSHIP`) tile scheduling, ORT `IntraOpNumThreads`, and 8 MP output ceiling protection.
