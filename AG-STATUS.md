# AG-STATUS — Wave 2 #2: Performance Profiles & Searchable Grouped Settings

- **Branch:** `antigravity/performance-profiles` (base: `origin/personal-main @ 5ad0cd4`)
- **Owner:** Antigravity (implementation); Remy (verification); Bryan Hanbury (merge/ship)

## Done
- `app/src/main/java/eu/kanade/domain/base/BasePreferences.kt` — added `PerformanceProfile` (`STANDARD`, `LOW_RAM_POWER`, `EINK_NXTPAPER`), `performanceProfile`, and `reduceMotion` preferences.
- `app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/webgpu/PerformanceProfileResolver.kt` — pure deterministic resolver combining user `PerformanceProfile` with detected `DevicePerformanceBudget` (clamping tile size, preload, decoded cache, neural bake, and animation flags for `LOW_RAM_POWER` and `EINK_NXTPAPER`).
- `app/src/main/java/eu/kanade/presentation/more/settings/screen/SettingsPerformanceScreen.kt` — `SearchableSettings` screen showing detected hardware budget, active effective budget, selectable performance profile (syncing `reduceMotion`, `highQualityRenderer`, and `ReaderPreferences.pageTransitions` / `transitionAnimation`), and manual tuning switches.
- `app/src/main/java/eu/kanade/presentation/more/settings/screen/SettingsMainScreen.kt` — grouped settings into **Reading & display**, **Content & sync**, and **System & diagnostics** with an inline **Search settings** bar and the new **Performance & display profile** entry (preserving two-pane selection & MaterialTheme tokens, zero hardcoded hex, zero blur).
- `app/src/main/java/eu/kanade/presentation/more/settings/screen/SettingsSearchScreen.kt` — indexed `SettingsPerformanceScreen` so all performance/E-Ink/Low-RAM settings are searchable.
- `i18n/src/commonMain/moko-resources/base/strings.xml` — added 19 strings for performance profiles & settings groups.
- `app/src/test/java/eu/kanade/tachiyomi/ui/reader/viewer/webgpu/PerformanceProfileResolverTest.kt` — 3/3 passing.
- Checks: `:app:compileDebugKotlin` PASS (0 errors); `PerformanceProfileResolverTest` 3/3 PASS.

## Next
- Ready for Remy verification and Bryan review/merge.

## Blockers
- None.
