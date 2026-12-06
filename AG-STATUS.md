# AG-STATUS — Wave 1 #4: Source Health & Local Diagnostics

- **Branch:** `antigravity/source-health-diagnostics` (base: `origin/personal-main @ 9a51957`)
- **Owner:** Antigravity (implementation); Remy (verification); Bryan Hanbury (merge/ship)

## Done
- Checkpoint 1: Core domain & data diagnostics layer
  - `domain/src/main/java/tachiyomi/domain/diagnostics/DiagnosticRedactor.kt` — strips credential headers, Bearer/Basic tokens, URL credentials/queries/fragments, API keys/JWTs, emails, and local storage paths.
  - `domain/src/main/java/tachiyomi/domain/diagnostics/SourceHealthModels.kt` — `SourceHealthCategory`, `SourceProbeOutcome`, `SourceHealthClassifier` (`OFFLINE` and `CLOUDFLARE_BLOCKED` are non-failures).
  - `app/src/main/java/eu/kanade/tachiyomi/data/diagnostics/SourceHealthProber.kt` — Metro `@Inject @SingleIn(AppScope::class)`, strips `CloudflareInterceptor`, disables cookies/cache, 15s timeout, 16 MiB cap, `Semaphore(3)` concurrency, `OFFLINE` non-failure.
  - `app/src/main/java/eu/kanade/tachiyomi/data/diagnostics/AppDiagnosticsCollector.kt` — local-only redacted Markdown diagnostics combining `DevicePerformanceProfile`, `InkCurlWindowState` posture snapshot, `ReaderSessionSnapshotStore`, `WebGpuDiagnosticRingBuffer.shared.snapshot()`, and `SourceProbeOutcome`s. Zero Crashlytics, zero webhooks, zero telemetry.
  - Targeted unit tests passing (`DiagnosticRedactorTest`, `SourceHealthClassifierTest`, `SourceHealthProberTest`).

## Next
- Checkpoint 2: Dead Source Scanner & Local Diagnostics UI (`SourceHealthViewModel`, `SourceHealthScreen`, `SourceHealthScreenContent`, `SettingsAdvancedScreen` entry, i18n strings), fix `runBlocking<Unit>` on offline test in `SourceHealthProberTest`, run `:app:compileDebugKotlin` + targeted tests, push, and post crosswalk return.

## Blockers
- None.
