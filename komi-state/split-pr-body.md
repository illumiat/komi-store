## What

Adds the first instrumented-test harness to the app and four UI checks that run on Android 17 (API 37):

- predictive back pops the navigation stack instead of finishing the activity
- edge-to-edge content stays inside the reported system-bar insets (Manga)
- Classic personality keeps the same inset contract
- a deep-linked details screen returns to Explore on system back

The suite is gated with `assumeTrue` on API 37 **and** an app targetSdk >= 37, so it stays skipped until the targetSdk 37 change lands. This PR is the infrastructure for that change, not a behavior change now.

## Production-side footprint

Only test anchors:

- `testTag` semantics in the top/bottom bars, Explore/Details scaffolds, and the WhatsNew/RateLimit dismiss buttons
- `testInstrumentationRunner` in the application convention plugin (used for the test APK only)

Test dependencies live in `androidInstrumentedTest`; `releaseRuntimeClasspath` contains no `androidx.test` entries and `:composeApp:assembleRelease` passes.

## Why these versions

Espresso is pinned to **3.8.0-alpha01**: 3.7.0 reflects `InputManager.getInstance`, which Android 17 removed (`NoSuchMethodException` in every Compose test). UiAutomator drives the deep-link case so the details loading indicator cannot stall Compose idling.

## Deliberately absent

The foreground-service tests are not here: `DownloadForegroundService`, `DownloadNotificationFactory` and `DownloadForegroundController` live in an unmerged download PR. They will follow with that change (or with the targetSdk 37 PR).

## Verification

- `:composeApp:assembleDebugAndroidTest` — pass
- `:composeApp:assembleRelease` — pass
- `:composeApp:lintDebug` — no new issues
- `spotlessApply`, `detekt` — pass
- The four tests passed on Firebase Test Lab / Pixel 11 / API 37 when run against a targetSdk 37 build; with this PR's targetSdk 36 they skip by design.