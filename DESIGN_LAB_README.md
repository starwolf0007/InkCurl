# InkCurl Design Lab (Isolated AI Studio Android Prototype)

- **Package / Application ID:** `app.inkcurl.designlab` (completely isolated from production `app.foldchiyomi`)
- **Purpose:** Interactive native Jetpack Compose design exploration & visual refinement for **InkCurl** following the art-forward, foldable-first, tablet-first principles in the shared Design & Development Handoff document.
- **Data policy:** All titles, sources, and reading metrics are **explicitly labeled `(Sample)` prototype data** with custom on-device vector cover art preserving authentic print aspect ratios (`0.58:1` tall strip, `0.65:1` US issue, `0.68–0.70:1` manga tankōbon, `0.76:1` European BD album, `1.26:1` landscape monograph). Zero network/cloud/Firebase/AI dependencies.

## Preserved Production InkCurl Export (Read-Only Reference)
All 22 previously modified/added production InkCurl files plus the separate 1-line `BuildInfo.kt` change manifest are preserved untouched under:
- `exports/inkcurl-22files-reference/` (unpacked tree + `MANIFEST.md` + `SHA256SUMS.txt` + `buildinfo-fix-separate/`)
- `exports/inkcurl-22files-reference.tar.gz` (SHA-256: `39285c67d755d02672ce2e598cec9d1f0674d63906d54392856a5d8caa5e353d`)
- `exports/inkcurl-22files-reference.zip` (SHA-256: `877a28ae24eda2df81fc48aa6a5f939ed33468c3a216b9b99232f993a184b3f9`)

## What to Explore in InkCurl Design Lab
Tap the top-right **Lab pill** (`Live · ...dp`) at any time to switch:
1. **Hardware Viewports:** `Live Window`, `Razr Fold Outer (360×780)`, `Razr Fold Inner Book (780×820 + 28dp hinge)`, `NXTPAPER Tablet (1140×760)`, `Split-Screen (340×640)`.
2. **Matte Themes:** `Archival Paper` (warm rag paper light), `Matte Obsidian` (low-glare dark), `NXTPAPER Paper` (AAA high-contrast matte e-paper).
3. **User Preferences & Edge States:** `Tablet UI Mode (Auto / Always Rail / Bottom Bar)`, explicit shelf column overrides, Book hinge guide, Empty Library guide, Loading skeletons, and Per-Source Error + Retry card.
4. **4 Interactive Screens:**
   - **Library Home** (Stage A & B)
   - **Get New Stories** (Stage B — including live `Keep` bottom sheet that adds titles directly into Library Home)
   - **Reading Canvas** (Stage C concept sandbox — explicitly prototype-only, not production WebGPU)
   - **Design System** (Stage A color, typography, touch-target, and whole-cover aspect-ratio specimen)
