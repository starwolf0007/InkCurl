# InkCurl — Improvements Worth Retaining (Handoff Notes for Antigravity & Owner)

This document highlights which ideas, architecture patterns, and code pieces from the 22 preserved files are strongest for future production integration (once the independent evaluation closes and an integration branch is authorized), alongside areas that warrant careful review or selective adoption.

---

## High-Value Improvements Worth Retaining

### 1. Matte-Editorial Design Tokens (`InkCurlTokens.kt`)
- **What it improves:** Establishes a cohesive, low-glare paper-and-ink visual system (`InkCurlPalette` exposed via `MaterialTheme.inkCurl`, plus `InkCurlSpacing`, `InkCurlRadius`, `InkCurlTypography`) tuned specifically for extended reading on matte displays (TCL NXTPAPER) and OLED foldables (Motorola Razr Fold) across both Light and Dark themes.
- **Why retain:** Replaces ad-hoc card styling and heavy contrast/glare chrome with reusable, calm primitives (`Modifier.matteCard`, `Modifier.coverHairline`, `InkCurlFilterChip`, `InkCurlSectionHeader`, `InkCurlProgressBar`, `InkCurlSkeletonBlock`, `InkCurlEmptyPanel`) while keeping legacy `MaterialTheme.paperBackground`, `Modifier.glassChrome`, and `inkSelectedChipColors()` backward-compatible so untouched screens do not regress.

### 2. Pure-Kotlin Foldable & Hinge-Aware Layout Engine (`AdaptiveWindowLayout.kt` + 7 Unit Tests)
- **What it improves:** Computes `WindowWidthBand` (`Compact` / `Medium` / `Expanded`), `WindowHeightBand`, `FoldPosture` (`Flat` / `Book` / `Tabletop`), hinge-safe pane spacing, and adaptive bookshelf column counts from live window bounds (`LocalWindowInfo.current.containerSize`) and Jetpack `WindowInfoTracker` / `FoldingFeature`.
- **Why retain:**
  - Keeps pure layout math decoupled from Compose so it is fast and directly JVM-testable (`AdaptiveWindowLayoutTest`).
  - Handles Motorola Razr Fold narrow outer screen (2 cols, single-pane), unfolded inner screen & Book hinge posture (two-pane with `paneGap >= hingeWidth + margin`), NXTPAPER landscape tablets (5–6 natural columns without stretching covers), and split-screen resize downgrades gracefully.
  - Respects explicit user column overrides (`isHomeColumnsExplicitlySet`) instead of fighting user preferences.

### 3. Pure-Kotlin State & Filtering Helpers (`LibraryHomeFilter.kt` & `GetNewStoriesDiscovery.kt` + 5 Unit Tests)
- **What it improves:**
  - `LibraryHomeFilter.kt` cleanly encapsulates Home chip counts (`All`, `Manga`, `Comics`, `Offline`), category + offline combined filtering, magazine partitioning, and clamped reading-progress math (`readCount / totalChapters`).
  - `GetNewStoriesDiscovery.kt` solves a real upstream Mihon/InkCurl edge case: `GetEnabledSources.subscribe()` emits duplicate entries for the last-used source with `Pin.Unpinned`; `GetNewStoriesDiscovery.build()` deduplicates by `source.id` while preserving the true `Pin.Actual` flag and deterministic Pinned → Local → Alphabetical ordering.
- **Why retain:** Both are tiny, dependency-free pure Kotlin modules with unit tests that can be dropped directly into InkCurl regardless of final visual polish.

### 4. Art-Forward Library Home UX (`LibraryHomeContent.kt`, `LocalComicsGuide.kt`, `LibraryTab.kt`, `LibraryViewModel.kt`)
- **What it improves:**
  - **Continue Reading continuity:** Adapts from a thumb-friendly Hero Resume card + horizontal `Recently read` rail on Razr outer screens into a balanced hinge-safe two-pane spread (Hero + Quick-Resume queue) on unfolded foldables and tablets.
  - **Respecting cover art:** Uses `MangaCoverNatural` with hairline framing and keeps titles, progress bars, unread counts, and offline indicators cleanly **outside** the artwork (zero badge clutter over covers).
  - **Ergonomics & state continuity:** Keeps search inline inside `LibraryHomeContent` with a `"Search sources for …"` handoff on zero matches, preserves `homeGridState` across fold/unfold, supports multi-select (`selectAll`/`invertSelection`) in Home mode, and upgrades `LocalComicsGuide` to a calm two-pane onboarding screen with a direct `"Browse sources"` CTA.

### 5. Actionable Get New Stories & Unmistakable `Keep` Flow (`GetNewStoriesScreen.kt`, `GetNewStoriesTab.kt`, `GetNewStoriesViewModel.kt`, `SearchViewModel.kt`, `BrowseTab.kt`)
- **What it improves:**
  - Replaces passive source browsing with an adaptive two-pane discovery landing (`Your sources` + `Jump back in` on wide screens; single-column on compact) built strictly over real configured sources (`GetEnabledSources` + `GetSourceTags`) — zero fake catalogs.
  - Makes the **`Keep` / `Kept`** pill unmistakably discoverable on every result card and wires it directly to InkCurl's real Keep flow (`KeepSheet`, `DuplicateMangaDialog`, `ChangeCategoryDialog`, `MigrateMangaDialog`, `KeepDownloads`, snackbar confirmation).
  - Adds `clearSearch()` and per-source `retrySource(source)` to `SearchViewModel`, paired with matte loading skeletons and per-source error recovery cards so one failing extension never blocks the rest of discovery.

### 6. Regression Unit Tests for Protected InkCurl Behaviors (3 New Suites)
- `KeepDownloadsTest.kt` (3 tests)
- `GetSourceTagsTest.kt` (1 test)
- `UpdatesGroupingTest.kt` (3 tests)
- **Why retain:** These lock in critical non-UI InkCurl invariants required by the handoff brief (`KeepDownloads` per-title override vs remembered default, `GetSourceTags` normalization/user overrides, and `Updates` >3-chapter collapsing) with zero production edits to those classes.

---

## Items Requiring Explicit Review Before Production Integration

1. **`WindowSize.kt` & `HomeScreen.kt` (Global Chrome / Tablet Detection):**
   - `WindowSize.kt` was updated so `isTabletUi()` reads live `AdaptiveWindowLayout` while honoring `UiPreferences.tabletUiMode`, and `HomeScreen.kt` adopted matte navigation bar/rail surfaces.
   - Because the shared handoff document cautions *"No gratuitous global tablet-detection rewrites"*, Antigravity should audit every call site of `isTabletUi()` across InkCurl before adopting `WindowSize.kt` globally (or scope `AdaptiveWindowLayout` strictly to `HomeScreen`, `LibraryTab`, and `GetNewStoriesTab`).
2. **Compose UI / Visual Validation on Real Hardware:**
   - These 22 files were verified by Kotlin compilation and JVM unit tests (`28/28`), not on a physical Motorola Razr Fold or TCL NXTPAPER tablet. Touch targets, hinge gutter width, staggered-grid scroll smoothness on 500+ title libraries, and light/dark contrast should be validated on-device by Antigravity after integration.
3. **Separate `BuildInfo.kt` Patch (`buildinfo-fix-separate/`):**
   - **Do NOT integrate into production InkCurl** unless building on older Gradle `< 9.6.0` / Kotlin `2.2.x` toolchains. InkCurl's wrapper (`Gradle 9.8.0` / `Kotlin 2.4.20`) compiles `BuildInfo.kt` cleanly without it.
