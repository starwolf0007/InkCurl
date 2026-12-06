# AG-STATUS — Wave 1 #4: Source Health & Local Diagnostics

- **Branch:** `antigravity/source-health-diagnostics` (base: `origin/personal-main @ 9a51957`)
- **Owner:** Antigravity (implementation); Remy (verification); Bryan Hanbury (merge/ship)

## Done
- **Checkpoint 1 — Core domain & data diagnostics (`7e30983`)**:
  - `domain/src/main/java/tachiyomi/domain/diagnostics/DiagnosticRedactor.kt` — strips credential headers, Bearer/Basic tokens, URL credentials/queries/fragments, API keys/JWTs, emails, and local storage paths.
  - `domain/src/main/java/tachiyomi/domain/diagnostics/SourceHealthModels.kt` — `SourceHealthCategory`, `SourceProbeOutcome`, `SourceHealthClassifier` (`OFFLINE` and `CLOUDFLARE_BLOCKED` are non-failures).
  - `app/src/main/java/eu/kanade/tachiyomi/data/diagnostics/SourceHealthProber.kt` — Metro `@Inject @SingleIn(AppScope::class)`, strips `CloudflareInterceptor`, disables cookies/cache, 15s timeout, 16 MiB cap, `Semaphore(3)` concurrency, `OFFLINE` non-failure.
  - `app/src/main/java/eu/kanade/tachiyomi/data/diagnostics/AppDiagnosticsCollector.kt` — local-only redacted Markdown diagnostics combining `DevicePerformanceProfile`, `InkCurlWindowState` posture snapshot, `ReaderSessionSnapshotStore`, `WebGpuDiagnosticRingBuffer.shared.snapshot()`, and `SourceProbeOutcome`s. Zero Crashlytics, zero webhooks, zero telemetry.
- **Checkpoint 2 — Dead Source Scanner & Local Diagnostics UI**:
  - `app/src/main/java/eu/kanade/tachiyomi/ui/diagnostics/SourceHealthViewModel.kt` — Metro `@Inject @ViewModelKey` ViewModel scanning installed online sources with progress/cancel, affected library title counts via `GetFavorites`, and redacted Markdown export.
  - `app/src/main/java/eu/kanade/tachiyomi/ui/diagnostics/SourceHealthScreen.kt` & `app/src/main/java/eu/kanade/presentation/more/diagnostics/SourceHealthScreenContent.kt` — InkCurl `MaterialTheme.colorScheme` tokens only (no hardcoded hex, no `Modifier.blur()`), offline non-failure notice, failing/dead sources grouped first with one-tap **Migrate** (`MigrateMangaScreen(sourceId)`), and one-tap **Copy redacted diagnostics**.
  - `app/src/main/java/eu/kanade/presentation/more/settings/screen/SettingsAdvancedScreen.kt` — wired `SourceHealthScreen()` entry right below `DebugInfoScreen()`.
  - `i18n/src/commonMain/moko-resources/base/strings.xml` — added strings for Source Health & Diagnostics.
- **Checks**:
  - `:app:compileDebugKotlin` — PASSED (0 errors).
  - Targeted unit tests — 14/14 PASSED (`DiagnosticRedactorTest` 3/3, `SourceHealthClassifierTest` 6/6, `SourceHealthProberTest` 5/5).

## Next
- Ready for Remy verification and Bryan review/merge.

## Blockers
- None.
