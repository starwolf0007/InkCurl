# Separate Manifest — `BuildInfo.kt` Compatibility Experiment

- **Target file:** `gradle/build-logic/src/main/kotlin/mihon/gradle/BuildInfo.kt`
- **Status:** **DO NOT apply to production InkCurl unless needed for older Gradle/Kotlin toolchains.**
- **Why this change existed:** During a manual AI Studio "Fix it" run, AI Studio's managed Android runner invoked system Gradle `9.3.1` (Kotlin `2.2.21`) instead of InkCurl's `./gradlew` (`9.8.0` / Kotlin `2.4.20`). Under Kotlin `2.2.21`, `kotlin.time.Clock` and `kotlin.time.Instant` require `@OptIn(kotlin.time.ExperimentalTime::class)`.
- **Observed outcome:** Adding `@file:OptIn(kotlin.time.ExperimentalTime::class)` resolved `:build-logic:compileKotlin` and `:build-logic:jar`, immediately exposing the deeper platform blocker: InkCurl's AGP `9.4.1` requires Gradle `>= 9.6.0` (`Minimum supported Gradle version is 9.6.0. Current version is 9.3.1.`).
- **Included artifacts:**
  - `BuildInfo.kt.patch` — 1-line unified diff
  - `BuildInfo.kt` — full file snapshot
  - `SHA256SUMS.txt` — checksums for both files
