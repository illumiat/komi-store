## What

AGP **8.13.2 → 9.0.1**. Gradle stays at 9.4.1; `compileSdk`/`targetSdk` stay at 36; no dependency changes.

Only four files change:

- `gradle/libs.versions.toml`: `agp = "9.0.1"`
- `gradle.properties`: `android.builtInKotlin=false`, `android.newDsl=false`
- `AndroidCompose.kt`, `KotlinAndroid.kt`: `CommonExtension` is no longer generic, and the DSL lambda blocks moved off it, so the convention plugins use the option builders' property access (`buildFeatures.compose`, `compileOptions.*`, `lint.*`)

## Why the two opt-outs

AGP 9 enables built-in Kotlin and the new DSL by default. The Kotlin Multiplatform plugin with `androidTarget()` is compatible with neither:

> The `org.jetbrains.kotlin.multiplatform` plugin with `androidTarget()` enabled is not compatible with AGP's 9.0 new DSL. Solution: move the usage of `com.android.application` into a separate subproject and migrate this KMP subproject to `com.android.kotlin.multiplatform.library`… Or set `android.newDsl=false` to temporarily bypass this issue.

This PR takes the documented bypass, so the app keeps compiling with the current module layout. **This is transitional: AGP 10 removes the opt-out.** The structural migration is a separate change:

1. add a plain Android application module, move `com.android.application` out of `:composeApp`
2. switch the KMP library modules to `com.android.kotlin.multiplatform.library`
3. remove both flags
4. then AGP 9.4.1 + `compileSdk 37` (the libraries held in #1097 need it); `targetSdk 37` stays deferred until a real Android 17 device is available

## Verification

- clean `:composeApp:assembleDebug` — pass
- `:composeApp:assembleRelease` (R8) — pass
- `:composeApp:lintDebug` — no new issues (baseline filters 3 errors / 3 warnings)
- `spotlessApply`, `detekt`, `:core:domain:jvmTest`, `:core:data:jvmTest`, `konsist-test` — pass
- device smoke test: installed the debug APK on an Android 16 tablet, launches, home renders, no crash/migration errors

## Scope

No `compileSdk`/`targetSdk` change, no library upgrades, no source changes. Other open PRs are unaffected in text (this PR touches only build files), but #1140 and #1138 touch the same build files and should be rebased after this lands.