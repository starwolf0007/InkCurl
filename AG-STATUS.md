# AG-STATUS — Wave 2 #1: Muse Library Stage B ("Try page fit" Preview)

- **Branch:** `antigravity/muse-stage-b-page-fit` (base: `origin/personal-main @ 5ad0cd4`)
- **Owner:** Antigravity (implementation); Remy (verification); Bryan Hanbury (merge/ship)

## Done
- Created `app/src/main/java/eu/kanade/presentation/library/components/PageFitPreviewSheet.kt`:
  - Pure `PageFitPreviewSpec` & `computePageFitPreviewSpec(...)` mapping all 6 `ReaderPreferences.ImageScaleType` modes, Smart Fit target height (`60%..100%`), and `ReaderPreferences.TrimMode` (`OFF` / `SAFE` / `AGGRESSIVE`).
  - Live interactive `PageFitPreviewSheet` (`ModalBottomSheet`) using InkCurl `MaterialTheme.colorScheme` tokens only (no hardcoded hex, no blur), adaptive viewport aspect (`9:16` compact / `4:3` two-pane), live cover preview, scale chips, Smart Fit slider, margin trim chips, **Apply & resume** and **Save for reader** CTAs.
- Injected `ReaderPreferences` into `app/src/main/java/eu/kanade/tachiyomi/ui/library/LibrarySettingsViewModel.kt`.
- Wired `PageFitPreviewSheet` into `app/src/main/java/eu/kanade/tachiyomi/ui/library/LibraryTab.kt`, replacing the Stage A `TODO(Stage B)` snackbar stub for both modal and inline-pane `SeriesDetailSheet`.
- Added 5 strings to `i18n/src/commonMain/moko-resources/base/strings.xml`.
- Added `app/src/test/java/eu/kanade/presentation/library/components/PageFitPreviewSpecTest.kt` (4/4 passing).
- Checks: `:app:compileDebugKotlin` PASS (0 errors); `PageFitPreviewSpecTest` 4/4 PASS.

## Next
- Ready for Remy verification and Bryan review/merge.
- Moving immediately to Wave 2 #2: Performance Profiles + Searchable Grouped Settings on `antigravity/performance-profiles`.

## Blockers
- None.
