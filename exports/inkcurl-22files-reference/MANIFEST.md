# InkCurl — Exported 22-File Reference Package (AI Studio Preservation)

- **Exported:** 2026-12-01 (Pacific Time)
- **Origin baseline:** `https://github.com/starwolf0007/InkCurl` — branch `personal-main`, commit `d93f4a9992919f3d7547c920328eb306376dd638`
- **GitHub status:** **NOT pushed or synced.** `personal-main` and `main` untouched.
- **Purpose:** Preserved read-only reference archive of the 22 UI/adaptive-layout/localization/unit-test files authored in AI Studio prior to pivoting this workspace to the isolated **InkCurl Design Lab** single-module Android prototype.
- **Separate build-fix note:** The 1-line `gradle/build-logic/src/main/kotlin/mihon/gradle/BuildInfo.kt` compatibility test edit is stored **separately** in `buildinfo-fix-separate/` (it is NOT required on production InkCurl's Gradle 9.8.0 wrapper).

## Preserved Files (22 total)

### Modified Existing Files (13)
1. `app/src/main/java/eu/kanade/presentation/theme/InkCurlTokens.kt` — Matte-editorial palette (`MaterialTheme.inkCurl`), spacing/radius/typography tokens, and reusable UI primitives (`matteCard`, `coverHairline`, `InkCurlFilterChip`, `InkCurlSectionHeader`, `InkCurlProgressBar`, `InkCurlSkeletonBlock`, `InkCurlEmptyPanel`).
2. `app/src/main/java/eu/kanade/presentation/util/WindowSize.kt` — Live `AdaptiveWindowLayout`-backed `isTabletUi()` and `rememberTabletUiMode()` respecting `UiPreferences.tabletUiMode`. *(Review carefully against global tablet-detection guidance before integration.)*
3. `app/src/main/java/eu/kanade/tachiyomi/ui/home/HomeScreen.kt` — Matte navigation bar/rail surfaces (`inkCurl.elevatedSurface` / `cardSurface`) + live rail/bar switching.
4. `app/src/main/java/eu/kanade/presentation/library/components/LibraryHomeContent.kt` — Redesigned Library Home: matte inline filters (`All`, `Manga`, `Comics`, `Offline` + categories), adaptive Continue Reading spotlight (Hero + rail on Razr outer; hinge-safe two-pane Hero + quick-resume list on unfolded Razr/tablets/Book posture), natural-ratio covers (`MangaCoverNatural`), progress bars, metadata outside covers, inline search empty state, and `private` `@Preview`-only `(Sample)` fixtures.
5. `app/src/main/java/eu/kanade/presentation/library/components/LocalComicsGuide.kt` — Matte empty-library guide with two-pane unfolded/tablet layout and `"Browse sources"` shortcut.
6. `app/src/main/java/eu/kanade/tachiyomi/ui/library/LibraryTab.kt` — Live `rememberAdaptiveWindowLayout`, persistent `homeGridState`, inline search, category/offline filter bindings, `explicitUserColumns` handling, `"Browse sources"` action.
7. `app/src/main/java/eu/kanade/tachiyomi/ui/library/LibraryViewModel.kt` — Home-mode filter state (`homeCategoryId`, `homeDownloadedOnly`, `homeCounts`, `hasHomeLocalFilters`), `isHomeColumnsExplicitlySet`, Home-aware `selectAll()`/`invertSelection()`.
8. `app/src/main/java/eu/kanade/presentation/browse/GetNewStoriesScreen.kt` — Redesigned Get New Stories: recessed matte search bar, live source progress, `"With results"` toggle, `All / Manga / Comics` scope chips with real configured source counts, adaptive two-pane discovery (`Your sources` + `Jump back in`), natural-ratio cover cards with direct `Keep`/`Kept` pills, skeletons, empty states, per-source `Retry` error cards, and `private` `@Preview`-only `(Sample)` fixtures.
9. `app/src/main/java/eu/kanade/tachiyomi/ui/browse/source/globalsearch/GetNewStoriesTab.kt` — Adaptive layout wiring, persistent scroll states, full Keep dialog flow (`KeepSheet`, `DuplicateMangaDialog`, `ChangeCategoryDialog`, `MigrateMangaDialog`), snackbar confirmation.
10. `app/src/main/java/eu/kanade/tachiyomi/ui/browse/source/globalsearch/GetNewStoriesViewModel.kt` — Real configured discovery sources (`discoverySources`, `domainSourcesById`), cover aspect cache, and full Keep workflow wiring.
11. `app/src/main/java/eu/kanade/tachiyomi/ui/browse/source/globalsearch/SearchViewModel.kt` — Added `clearSearch()` and `retrySource(source: Source)`.
12. `app/src/main/java/eu/kanade/tachiyomi/ui/browse/BrowseTab.kt` — Wired `onOpenSourcesTab` into `getNewStoriesTab`.
13. `i18n/src/commonMain/moko-resources/base/strings.xml` — Added 28 localized strings for Library Home & Get New Stories.

### Newly Added Production Files (3)
14. `app/src/main/java/eu/kanade/presentation/util/AdaptiveWindowLayout.kt` — Pure Kotlin adaptive window/fold posture calculations (`WindowWidthBand`, `WindowHeightBand`, `FoldPosture`) + `rememberAdaptiveWindowLayout` using `LocalWindowInfo` and Jetpack `WindowInfoTracker` / `FoldingFeature`.
15. `app/src/main/java/eu/kanade/tachiyomi/ui/library/LibraryHomeFilter.kt` — Pure Kotlin filtering, category/offline counts, magazine partitioning, and reading progress math.
16. `app/src/main/java/eu/kanade/tachiyomi/ui/browse/source/globalsearch/GetNewStoriesDiscovery.kt` — Pure Kotlin deduplication of `GetEnabledSources` last-used duplicates, pinned/local/alpha ordering, and scope counts.

### Newly Added JVM Unit Tests (6)
17. `app/src/test/java/eu/kanade/presentation/util/AdaptiveWindowLayoutTest.kt` (7 tests)
18. `app/src/test/java/eu/kanade/tachiyomi/ui/library/LibraryHomeFilterTest.kt` (3 tests)
19. `app/src/test/java/eu/kanade/tachiyomi/ui/browse/source/globalsearch/GetNewStoriesDiscoveryTest.kt` (2 tests)
20. `app/src/test/java/eu/kanade/domain/keep/KeepDownloadsTest.kt` (3 regression tests)
21. `app/src/test/java/eu/kanade/domain/source/interactor/GetSourceTagsTest.kt` (1 regression test)
22. `app/src/test/java/eu/kanade/tachiyomi/ui/updates/UpdatesGroupingTest.kt` (3 regression tests)

## Verification Recorded Prior to Export
- Command: `./gradlew :app:testDebugUnitTest --console=plain` (Gradle 9.8.0 wrapper)
- Result: **BUILD SUCCESSFUL in 53s — 28/28 unit tests passed across 8 suites** (`KeepDownloadsTest` 3, `GetSourceTagsTest` 1, `AdaptiveWindowLayoutTest` 7, `GetNewStoriesDiscoveryTest` 2, `LibraryHomeFilterTest` 3, `ReaderPreferencesTest` 3, `UpdatesGroupingTest` 3, `MigratorTest` 6).
- Checksums: See `SHA256SUMS.txt` (`sha256sum -c SHA256SUMS.txt` from `files/`).
- Not verified in this package: `:app:assembleDebug` (interrupted by AI Studio container rebuild), physical device / emulator runtime, WebGPU runtime.
