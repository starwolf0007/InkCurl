# Contributing to InkCurl

InkCurl is Bryan Hanbury's personal, local-first fork of [Foldchiyomi](https://github.com/GarrettKK/Foldchiyomi), built on [Mihon](https://github.com/mihonapp/mihon). See [README](README.md) for credits and feature overview.

- Report InkCurl bugs and ideas in [InkCurl Issues](https://github.com/starwolf0007/InkCurl/issues/new/choose), not to upstream maintainers. Include version, device, posture, renderer if relevant, steps, expected/actual behavior and sanitized logs or images.
- Extensions and source-provider issues are not maintained here. If a bug also reproduces upstream, report only that upstream issue there.
- Read [AGENTS.md](AGENTS.md) and [PROJECT_MEMORY.md](PROJECT_MEMORY.md). Work from the current `personal-main` in a scoped branch; open a draft PR against `personal-main`. Never push directly to it or to `main`, merge, tag or publish without Bryan's approval. Bryan owns merges and releases.

## Building and testing

The current GitHub Actions workflows use Temurin **JDK 25**; match this for reproducibility. JDK 21 was previously documented, but is not verified with the current Gradle wrapper. The Java compilation target in the version catalog is a separate setting. Use the checked-in Gradle wrapper and Android SDK/NDK versions from [gradle/mihon.versions.toml](gradle/mihon.versions.toml). Set up the SDK on your machine, or use the Linux agent helper in an isolated workspace.

**Setup caution:** [`.agents/setup.sh`](.agents/setup.sh) writes (overwrites) `local.properties` and `$HOME/.gradle/init.d/maven-central-mirror.gradle`, installs SDK components and accepts Android SDK licenses. It may replace existing user Gradle repository settings. Read it first, back up relevant local files, and do not run it blindly in a shared workspace. Do not commit local configuration, passwords or keystores. If the Maven mirror fails, diagnose repository reachability and the actual Gradle configuration; do not blindly retry or alter the committed setup script.

```sh
# Fast compilation
bash gradlew :app:compileDebugKotlin -Dorg.gradle.isolated-projects=false --console=plain
# CI-equivalent unit suite
bash gradlew testDebugUnitTest :domain:test :core-metadata:test :source-api:test \
  -Dorg.gradle.isolated-projects=false --console=plain --max-workers=2
# Local FOSS APK
bash gradlew assembleFoss -Pdist=foss --no-daemon
```

Use [Unit Tests](.github/workflows/unit-tests.yml) for branch CI; it runs on pull requests targeting `personal-main` (any head branch, including `cursor/**`), on pushes to `personal-main`, and on manual dispatch. The [CI relay](docs/ci-relay.md) posts one reviewer notice per opted-in PR head after that suite finishes. For a test APK, manually run [Build Foldchiyomi test APK](.github/workflows/build-apk.yml) from Actions with the intended branch selected. Its command is `./gradlew assembleFoss --stacktrace`. It does **not** automatically run on ordinary `personal-main` or feature-branch pushes. Download the `foldchiyomi-test-apk` artifact from that exact successful run. Local FOSS APKs are under `app/build/outputs/apk/foss/`.

A test APK signed with a different key cannot update an installed release. Confirm package, signer, versionCode and digest before sending an install-over build; do not advise clearing storage or uninstalling a working installation to bypass a mismatch. Use synthetic data or a disposable install when the signing key differs. Report exact-head test results and skips separately from physical-device acceptance.

## Releasing (owner only)

This checklist describes the existing [release workflow](.github/workflows/release.yml); it is **not** permission to release.

1. Resolve review findings, verify exact candidate/combined-tree CI, and obtain Bryan's physical-device acceptance for relevant folded/unfolded Razr and tablet flows (including install-over, progress/library retention and updater behavior).
2. Prepare and review release notes; preserve [CHANGELOG.md](CHANGELOG.md) history. Increment `versionCode` and set the intended `versionName` in [app/build.gradle.kts](app/build.gradle.kts). The approved candidate must retain application ID `app.foldchiyomi.foss.dev`, update support and the existing release signing identity.
3. Bryan authorizes and performs the merge into `personal-main`. Only after validating the intended commit may Bryan create/push the matching `v<versionName>` tag on it. A `v*` tag push triggers the release workflow, which checks tag/version matching, builds and signs the FOSS APKs and publishes the GitHub release. Do not manually publish a competing release or tag an unapproved commit.
4. The workflow expects four repository signing secrets (names documented in the workflow). Keep their values private. Verify successful release workflow and five expected APKs: universal, arm64-v8a, armeabi-v7a, x86 and x86_64, plus `SHA256SUMS.txt`. Check each asset and digest, matching signing certificate, package and increasing versionCode. If any fail, stop and report; do not claim release success.
5. Verify the [GitHub Release](https://github.com/starwolf0007/InkCurl/releases), notes, updater offer, and same-signer in-place upgrade on the intended devices, with reading state retained. The published release and owner acceptance are distinct from a test APK and green CI.
