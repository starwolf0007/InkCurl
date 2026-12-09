# AG-STATUS — Storefront 1b Integration & Build-Lane Verification (`#rk5uin`)

- **Branch:** `antigravity/storefront-1b-integration` (integrates `codex/storefront-slice-1b @ 8adf2bbc` on `origin/personal-main @ 25d0f40`, `v1.8.27`)
- **Owner:** Antigravity (integration & build-lane checks); Remy (verification); Bryan Hanbury (merge/ship)

## Done
- Integrated `codex/storefront-slice-1b @ 8adf2bbc74a53307b78fdca0d484e30940e06362` unchanged (`GetNewStoriesScreen.kt`, `GetNewStoriesViewModel.kt`, `StorefrontFeed.kt`, `strings.xml`, `StorefrontFeedTest.kt`).
- Extended `app/src/test/java/eu/kanade/tachiyomi/ui/browse/source/globalsearch/StorefrontFeedTest.kt` with 3 app-target tests covering `StorefrontFeed.load`:
  - Queries `getLatestUpdates` only for `supportsLatest = true` sources and isolates per-source failures.
  - Excludes owned titles on both popular and latest passes.
  - Propagates `CancellationException` on quick source-filter switching.
- Build-lane check results (`#rk5uin`):
  1. Real Android `:app` Gradle compile & Storefront tests: `:app:compileDebugKotlin` **PASS** (0 errors); `StorefrontFeedTest` **7/7 PASS**.
  2. Eligible vs. no-latest source + failure isolation: **PASS** (verified by `StorefrontFeedTest` with `CatalogueSource` fakes).
  3. Offline start: **code-verified** (`GetNewStoriesViewModel:105-108` emits `StorefrontState(loading = false, offline = true)` before any network call; `GetNewStoriesScreen` displays offline message + Retry + `Jump back in` recent history).
  4. Quick source-filter change: **verified** (`distinctUntilChanged()` + `flatMapLatest` in `GetNewStoriesViewModel:96-102` cancels prior `StorefrontFeed.load` cleanly via `CancellationException`).
  5. Fold/unfold layout: **code-verified** (`AdaptiveContentContainer(maxContentWidth = 960.dp)`, `rememberSaveable` on `genre`, `AdaptiveGridMath.computeColumns` 2–5 columns, `bottomClearance` above `LocalFloatingNavHeight`, uncropped covers).

## Next
- Physical device verification (live extension calls, fold/unfold UI check, offline toggle on device) pending Bryan / Remy on Razr + TCL, then Bryan merge to `personal-main`.

## Blockers
- Live extension network & physical fold/unfold interaction cannot run on the cloud VM (verified via unit tests and code inspection).
