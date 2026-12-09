# AG-STATUS — Defect #o9q7c1: Continue Reading Scroll-Collapse & Updates Compact Tuck

- **Branch:** `antigravity/library-collapse-updates-tuck` (base: `origin/personal-main @ 25d0f40`, `v1.8.27`)
- **Owner:** Antigravity (implementation); Remy (verification); Bryan Hanbury (merge/ship)

## Done
- **Library Home Scroll-Collapse (Grid mode; Shelf untouched):**
  - `app/src/main/java/eu/kanade/presentation/library/components/ContinueReadingCollapseState.kt` — deterministic scroll-collapse reducer (`>= 48dp` collapse, `< 16dp` hysteresis, manual `Mini boxes` / `Expand` override, 0-item hide, selection-mode suppression).
  - `app/src/main/java/eu/kanade/presentation/library/components/LibraryHomeContent.kt` — docked warm-paper header (`MaterialTheme.paperBackground`) + animated pinned horizontal mini-box strip (`ContinueReadingMiniBoxStrip`, `ContinueReadingMiniBoxCard` with small uncropped `HomeCover`, title, chapter/page subtitle, bottom vermilion progress bar, and `Expand` pill) + crisp `1dp` `HorizontalDivider` above the grid (Issue #8 safe, zero blur, zero overlays on covers). Added `Mini boxes` pill on `ContinueReadingRail`. Preserved `LibraryOpenAnimationOverlay` and Shelf floating glass header.
- **Updates Compact Tuck:**
  - `app/src/main/java/eu/kanade/presentation/updates/UpdatesTuckState.kt` — deterministic tuck reducer (`>= 48dp` tuck, `< 16dp` untuck, selection-mode suppression) and `filterTuckedUpdatesUiModels(...)`.
  - `app/src/main/java/eu/kanade/presentation/updates/UpdatesScreen.kt` & `UpdatesUiItem.kt` — hoisted `LazyListState`, tucked grouped update cards into compact single-row headers on scroll while keeping one-tap `Download all` and tapping a tucked card to expand its chapter rows in place.
- **Strings & Targeted Unit Tests:**
  - `i18n/src/commonMain/moko-resources/base/strings.xml` — added `action_mini_boxes`, `action_expand`, `updates_tap_to_expand`.
  - `app/src/test/java/eu/kanade/presentation/library/components/ContinueReadingCollapseStateTest.kt` (6/6 PASS).
  - `app/src/test/java/eu/kanade/presentation/updates/UpdatesTuckStateTest.kt` (3/3 PASS).
- **Checks:** `:app:compileDebugKotlin` PASS (0 errors); 9/9 targeted unit tests PASS.

## Next
- Ready for Remy verification (including full suite / device check) and Bryan review/merge into `personal-main`.

## Blockers
- None.
