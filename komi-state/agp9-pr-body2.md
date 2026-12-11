## What

AGP **8.13.2 → 9.4.1** and Gradle wrapper **9.4.1 → 9.6.0**. AGP 9.4.1 requires Gradle 9.6.0, so both move together. `compileSdk`/`targetSdk` stay at **36**; no dependency changes.

The PR contains two commits:

1. AGP 9.0.1 structural migration (convention plugins)
2. AGP 9.0.1 → 9.4.1 and Gradle 9.4.1 → 9.6.0

## Convention plugin changes

- `CommonExtension` is no longer generic
- the DSL lambda blocks moved to the concrete extensions, so the plugins use the option builders' property access (`buildFeatures.compose`, `compileOptions.*`, `lint.*`)

## Two opt-outs (transitional)

AGP 9 enables built-in Kotlin and the new DSL by default, and the Kotlin Multiplatform plugin with `androidTarget()` is compatible with neither:

> … move the usage of `com.android.application` into a separate subproject and migrate this KMP subproject to `com.android.kotlin.multiplatform.library` … Or set `android.newDsl=false` to temporarily bypass this issue.

So `gradle.properties` keeps `android.builtInKotlin=false` and `android.newDsl=false`. **AGP 10 removes the opt-out**, and the structural migration is a separate change:

1. add a plain Android application module, move `com.android.application` out of `:composeApp`
2. switch the KMP library modules to `com.android.kotlin.multiplatform.library`
3. remove both flags
4. then (separately) raise `compileSdk` to 37; `targetSdk 37` waits for a real Android 17 device

## Verification

- clean `:composeApp:assembleDebug` — pass
- `:composeApp:assembleRelease` (R8) — pass
- `:composeApp:lintDebug` — no new issues (3 errors / 3 warnings filtered by the baseline)
- `spotlessApply`, `detekt`, `:core:domain:jvmTest`, `:core:data:jvmTest`, `konsist-test` — pass
- device smoke test (AGP 9.0.1 build): installed and launched on an Android 16 tablet; the 9.4.1 build is host-verified only, to avoid changing the device's database schema

## Notes

- the Gradle wrapper checksum is pinned to the official `gradle-9.6.0-bin.zip` SHA-256
- AGP 9.4 deprecates the lint html/xml/sarif report switches; they still compile and can be cleaned up with the refactor
- other open PRs touch no build files except #1140 / #1138; rebase them after this lands