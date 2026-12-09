# AG-STATUS — antigravity/janai-upscale-full (#oq4ukc)
Done: Part 1 (catalog, downloader, SHA-256, 7z extractor); Part 2 (ORT pipeline, disk cache, coordinator, EP fallback, missing-weights notice, viewer hook). Toggle default OFF.
Verified: :app:compileDebugKotlin PASS; upscale.* unit tests PASS.
Next: Colab notebook for FP16 ONNX export + real SHA-256 into JaNaiModelCatalog; Settings model-download UI check.
Blockers: ms/page + RAM on Razr Fold / TCL 6 GB need Bryan/Remy device run (logcat "JaNai 2x ... in Xms"; dumpsys meminfo).
