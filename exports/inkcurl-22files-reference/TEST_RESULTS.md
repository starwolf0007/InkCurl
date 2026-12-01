# InkCurl — Recorded Test & Build Results (22-File Reference Package)

All results below are exact, observed outputs recorded in this AI Studio environment prior to exporting these 22 files. Unverified steps are explicitly marked as **NOT verified**.

---

## 1. JVM Unit Tests on Full InkCurl Repo (Verified — PASSED)

- **Command executed:**
  ```bash
  ./gradlew :app:testDebugUnitTest --console=plain
  ```
- **Toolchain used:** InkCurl Gradle Wrapper `9.8.0` / Kotlin `2.4.20` / JDK 21 (`Temurin-21.0.13+9-LTS`)
- **Result:** `BUILD SUCCESSFUL in 53s` (`EXIT=0`)
- **Summary:** **28 / 28 tests passed** across **8 test suites** (`0 skipped`, `0 failures`, `0 errors`):

| Test Suite | Scope | Tests | Status |
|---|---|---:|---|
| `eu.kanade.presentation.util.AdaptiveWindowLayoutTest` | New — Razr Fold outer/inner/Book hinge, NXTPAPER tablet scaling, split-screen, column override, `tabletUiMode` | 7 | PASSED |
| `eu.kanade.tachiyomi.ui.library.LibraryHomeFilterTest` | New — Reading progress bounds, magazine partitioning & chip counts, category + offline filtering | 3 | PASSED |
| `eu.kanade.tachiyomi.ui.browse.source.globalsearch.GetNewStoriesDiscoveryTest` | New — `GetEnabledSources` last-used deduplication, pinned/local/alpha sort, Manga/Comics scoping | 2 | PASSED |
| `eu.kanade.domain.keep.KeepDownloadsTest` | New regression — per-title override, remembered default sync, unread download enqueue | 3 | PASSED |
| `eu.kanade.domain.source.interactor.GetSourceTagsTest` | New regression — normalized built-in matching, user overrides, mixed sources | 1 | PASSED |
| `eu.kanade.tachiyomi.ui.updates.UpdatesGroupingTest` | New regression — date/title separation, >3 chapter group collapse/expand & selection mode | 3 | PASSED |
| `eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferencesTest` | Existing baseline — crop-borders preference defaults & migration | 3 | PASSED |
| `mihon.core.migration.MigratorTest` | Existing baseline — schema migration version range logic | 6 | PASSED |

- **Kotlin compilation (`:app:compileDebugKotlin`):** Passed cleanly with zero errors during the `:app:testDebugUnitTest` run.
- **Formatting check (`:app:spotlessKotlin`):** Confirmed zero ktlint violations in the 22 new/modified files (unrelated pre-existing files touched during a global spotless run were reverted with `git checkout --` prior to running the passing unit tests).

---

## 2. AI Studio Managed Runner Compatibility Finding (`BuildInfo.kt`)

- **Observed failure in AI Studio managed runner (system `gradle` 9.3.1 / Kotlin 2.2.21):**
  1. Initial failure: `:build-logic:compileKotlin FAILED` on unmodified `gradle/build-logic/src/main/kotlin/mihon/gradle/BuildInfo.kt` lines 30, 86, 87 (`kotlin.time.ExperimentalTime` opt-in required under Kotlin 2.2.21).
  2. After testing the 1-line `@file:OptIn(kotlin.time.ExperimentalTime::class)` addition (archived separately in `buildinfo-fix-separate/`): `:build-logic:compileKotlin` and `:build-logic:jar` passed, immediately exposing the hard platform incompatibility:
     ```
     Failed to apply plugin 'com.android.internal.version-check'.
     Minimum supported Gradle version is 9.6.0. Current version is 9.3.1.
     ```
- **Conclusion:** Production InkCurl (`AGP 9.4.1`, wrapper `Gradle 9.8.0`) does **not** need `BuildInfo.kt` modified. The 1-line patch is preserved separately for audit transparency only.

---

## 3. Explicitly NOT Verified in This Package

- `:app:assembleDebug` on the full 16-module InkCurl repository was interrupted when the AI Studio container restarted/canceled during deployment; **no production InkCurl APK was produced or verified from these 22 files**.
- No physical device (Motorola Razr Fold / TCL NXTPAPER) or Android emulator runtime verification was performed.
- No WebGPU reader, page curl, extension runtime, or live screenshot capture was performed on the full InkCurl repository.
