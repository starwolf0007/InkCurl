# AGENTS.md — InkCurl Development Protocol v1.0

This repository (`starwolf0007/InkCurl`) is Bryan Hanbury's personal manga, comic, and magazine reader app.
**Active development branch:** `personal-main` (never target or push to `main`). These rules apply to all contributors and coding agents.

## Start Here
- Read [PROJECT_MEMORY.md](PROJECT_MEMORY.md) for the last reviewed commit, project map and compatibility constraints. It is a dated reference, not proof that the current tree is unchanged.
- In an existing checkout, start with `git status --short`, fetch the current base and compare `HEAD` with the relevant reviewed SHA. Inspect only task-relevant files and open/overlapping PRs. Never discard someone else's changes.
- Coordinate ownership and use one focused branch per approved assignment; open a draft PR against `personal-main`. Keep unrelated fixes separate. Do not automatically merge or release.
- Follow the owner's latest approved product direction; preserve existing behavior unless changing it is explicitly in scope. Record material architecture, compatibility and confirmed findings in project memory with source/test evidence; never include credentials or private user data.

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
3. **Privacy & Opt-In Cloud Pipelines:** InkCurl is local-first and silent by default ("no telemetry we didn't choose"). Opt-in cloud pipelines — sanitized Crashlytics crash reporting, Google Drive OAuth for magazines/sync, and cloud AI backends — require independent, explicit, default-OFF user consent with zero implied cross-consent. **Family Mode hard-off stays absolute:** protected sessions never collect, retain, or upload crash reports or cloud telemetry (including after a later opt-in). The `foss` build type stays telemetry-free (zero Firebase/Google telemetry plugins or dependencies); opt-in Crashlytics is scoped strictly to the `personal` build type when `app/google-services.json` is present. Never add ad SDKs, behavioral analytics, tracking pixels, webhooks, or unconsented reading-history telemetry.
4. **Sync Safety:** Never change sync payload schemas or `LayoutPreferenceStore` formats during cleanup tasks.
5. **Dependency Injection:** This repo uses **Metro DI** (`@Inject`, `@SingleIn`, `@ContributesIntoMap`), not Hilt or Koin.

## Environment & Build Commands
- **Environment setup (Android SDK/NDK + Maven mirror, disposable Linux environment only after reviewing the script):** It overwrites `local.properties` and `~/.gradle/init.d/maven-central-mirror.gradle`. Back up existing files or use an isolated environment; see [CONTRIBUTING.md](CONTRIBUTING.md). CI uses JDK 25; local JDK 21 is not verified for the current wrapper.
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
- **Targeted unit tests (app module example):**
  ```bash
  bash gradlew :app:testDebugUnitTest --tests "<PackageOrClass>" -Dorg.gradle.isolated-projects=false --console=plain
  ```
- **Full CI-equivalent suite:**
  ```bash
  bash gradlew testDebugUnitTest :domain:test :core-metadata:test :source-api:test -Dorg.gradle.isolated-projects=false --console=plain --max-workers=2
  ```

## Regression Gates
The previously listed sync cases are no longer expected failures. At `eb19ffec2f4bb959ab58b8e05f627cd305badb6b`, [Unit Tests run 52221631677](https://github.com/starwolf0007/InkCurl/actions/runs/52221631677) logged `PASSED` for `SyncHardeningManagerTest` T2 and T4, and `SyncHardeningStoreTest` T3 read and write. Keep these tests intact. If one fails, investigate it as a regression; never skip, weaken or normalize it to a known red without current evidence and explicit owner approval.

## Discipline
- Read task-relevant source and tests; check dependency and shared-component callers when needed. Inspect the current diff rather than restarting a whole-repository audit.
- Verify external code's license and provenance before reuse; document adaptations. Respect Family Mode hard-offs, local-first privacy, backup/sync compatibility, the existing WebGPU/Dawn and ArtCNN paths, device performance and approved adaptive design.
- Distinguish source review, exact-head CI, emulator and physical-device evidence. Run appropriate regression tests; record commands, commit, results, skips, limitations and remaining device checks. Do not self-approve or equate green CI with device acceptance.
- If a build or test command fails twice with the same error, **stop** and report the error plainly — do not loop retries.
- Keep PR descriptions terse: what changed, which files were touched, and what checks passed.
