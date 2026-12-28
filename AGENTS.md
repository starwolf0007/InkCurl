# AGENTS.md — InkCurl Working Rules (Jules & GitHub Agents)

This repository (`starwolf0007/InkCurl`) is Bryan Hanbury's personal manga, comic, and magazine reader app.
**Active development branch:** `personal-main` (never target or push to `main`).

## Role for Cleanup Agents (Jules)
- Keep tasks **small, isolated, and low-risk**: unused-code cleanup, compiler warning fixes, typo fixes, dead-string pruning, and targeted unit tests.
- Do **not** redesign UI, refactor architecture, change navigation, or touch core reader/sync flows unless explicitly requested in the task prompt.
- **Bryan Hanbury is the sole owner of merges and releases.** Never merge, tag, or push directly to `personal-main` or `main`.

## Design & Development Guidelines
- Follow Google's Material 3 Expressive design guidelines.
- Use Kotlin and Jetpack Compose for development.
- Support dynamic colors and system-wide dark mode.
- Prioritize one-handed usability on tall smartphones.
- Avoid unnecessary third-party dependencies.
- Run relevant build and lint checks before marking a task complete.

## Hard Product Fences (Never Break)
1. **Palette & Visuals:** Use InkCurl's existing `MaterialTheme.colorScheme` / archival paper tokens only (warm paper `#FBF7F2`, deep ink `#100F12`, vermilion `#D93A1E`). Never hardcode random hex colors. Never add stacked `Modifier.blur()` (must stay smooth on 6 GB RAM TCL NXTPAPER tablets).
2. **Covers:** Book, comic, and magazine covers must remain **true-shape and uncropped**, with **zero overlays** on cover art.
3. **Privacy & Opt-In Crash Reporting:** Opt-in Firebase Crashlytics is permitted when `app/google-services.json` is present and controlled by the user's on-device Crash reporting toggle (default OFF until opted in). Never add ad SDKs, behavioral analytics, tracking pixels, webhooks, or unconsented reading-history telemetry.
4. **Sync Safety:** Never change sync payload schemas or `LayoutPreferenceStore` formats during cleanup tasks.
5. **Dependency Injection:** This repo uses **Metro DI** (`@Inject`, `@SingleIn`, `@ContributesIntoMap`), not Hilt or Koin.

## Environment & Build Commands
- **Environment setup (Android SDK/NDK + Maven mirror):**
  ```bash
  bash .agents/setup.sh
  ```
- **Compile check (fast gate):**
  ```bash
  bash gradlew :app:compileDebugKotlin -Dorg.gradle.isolated-projects=false --console=plain
  ```
- **FOSS APK build:**
  ```bash
  bash gradlew assembleFoss -Pdist=foss --no-daemon
  ```
- **Targeted unit tests (pass task names as separate colon-prefixed args with `--continue`):**
  ```bash
  bash gradlew :domain:testDebugUnitTest :app:testDebugUnitTest --tests "<PackageOrClass>" --continue -Dorg.gradle.isolated-projects=false --console=plain
  ```

## Known Designed Test Reds (Leave Alone)
Do **not** "fix" or alter these four intentionally red tests:
- `SyncHardeningManagerTest` — `T2`, `T4`
- `SyncHardeningStoreTest` — `T3-read`, `T3-write`

## Discipline
- Read only the files your task touches.
- If a build or test command fails twice with the same error, **stop** and report the error plainly — do not loop retries.
- Keep PR descriptions terse: what changed, which files were touched, and what checks passed.
