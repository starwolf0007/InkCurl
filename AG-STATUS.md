# AG-STATUS — antigravity/janai-upscale-full (#oq4ukc)
Done: Part 1 (catalog, downloader, SHA-256, 7z extractor); Part 2 (ORT pipeline, disk cache, coordinator, EP fallback, missing-weights notice, viewer hook). Toggle default OFF.
Verified: :app:compileDebugKotlin PASS; upscale.* unit tests PASS.
Next: Colab notebook for FP16 ONNX export + real SHA-256 into JaNaiModelCatalog; Settings model-download UI check.
Blockers: ms/page + RAM on Razr Fold / TCL 6 GB need Bryan/Remy device run (logcat "JaNai 2x ... in Xms"; dumpsys meminfo).
Update: catalog already pins official FP16 ONNX packs with real sizes/SHA-256 (V3 color pack size verified live) -> no export needed. Colab benchmark/hash script: tools/janai_colab/janai_benchmark.py.
Open: Settings download/clear-models UI missing (only the toggle exists) -> board subtask.
Update (Dec 9 PM, Bryan decision): FDAT_M dropped. Color = SPAN_S only: V3denoise (default for color pages) + V3detail (selectModelVariant(colorDetail=true)). Downloader fetches only each ~0.8 MB model via HTTP Range from the upstream 3.0.0 *_onnx.zip (raw-DEFLATE slice SHA-256 + inflated .onnx SHA-256 both verified; non-206 responses rejected). POLICY_VERSION 2; cache variant id 4 retired. upscale.* tests 72/72 PASS.
Open: Settings Download/Clear models UI; whether users get a denoise/detail choice (Bryan); device ms/page+RAM.
