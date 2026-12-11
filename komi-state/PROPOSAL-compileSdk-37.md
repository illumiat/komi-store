# Proposal: raise `compileSdk` to 37 and align the dependency floor with AGP 9.1

**Status:** draft for review
**Scope:** build configuration, toolchain, and module dependency versions
**Related:** the ongoing scroll / tab-switch performance investigation

---

## 1. Summary

We propose raising `compileSdk` from 36 to 37, moving to AGP 9.1, and taking the
dependency upgrades that this unblocks in the **same** change rather than spread over
several.

The short version of the argument: `compileSdk 37` is no longer an optional, isolated
setting. It is the floor that current releases of `androidx` already require, and it is
the same floor that gates several of the library versions we want anyway. Splitting this
into a sequence of small "safe" bumps produces a project that declares `compileSdk 36`
while half its dependency graph wants 37, with every subsequent update forcing another
round of the same analysis. One coordinated change is cheaper than five partial ones.

**This proposal is not just about a version number.** It also carries the one blocker we
found (§5) that needs a decision from the maintainers.

---

## 2. Why now

This came out of a performance investigation, not from routine hygiene. Two user-visible
problems were measured on a Galaxy Tab S9 FE (120 Hz):

- switching bottom tabs costs a **~100–380 ms** hitch, paid on every re-entry;
- fast scrolling drops frames, with the worst frames at **16–20 ms p50** against an
  8.33 ms budget.

The investigation ended in two conclusions that point at the toolchain:

1. The cost is **work count**, not scheduling: the main thread is preempted for only
   **0.33 %** of a frame, CPU frequency is *higher* on janky frames, and binder traffic
   differs by only **1.19×** once normalised. What tracks jank is recomposition —
   **~2 recompositions per frame** continuously, and **36–81 per tab switch**.
2. We are missing infrastructure that upstream Compose has since added: **lazy layout
   cache windows and prefetch scheduling**, including a staggered-grid-specific
   implementation that did not exist in 1.10.

We are not asking for an upgrade on the theory that "newer is faster". §6 separates the
two questions: what Compose adds that we cannot back-port, and what the module upgrades
carry independently of Compose. The latter turns out to be the more concrete part.

---

## 3. What changes

### 3.1 Toolchain

| Item | Current | Proposed | Constraint source |
|---|---|---|---|
| `compileSdk` | 36 | **37** | required by the libraries below |
| AGP | 8.13.2 | **9.1.1** | `minAndroidGradlePluginVersion=9.1.0` in those AARs |
| Gradle | 8.14.3 | **9.3.1** | AGP 9.1.1 refuses anything below 9.3.1 |
| Kotlin | 2.3.10 | **2.4.21** | orchestrated with the Compose compiler plugin and KSP |
| Android SDK Platform | — | **`platforms;android-37.0`** | verified installable via `sdkmanager` |
| `targetSdk` | 36 | 36 (unchanged) | no behaviour change intended |
| `minSdk` | 26 | **26 (unchanged)** | see §4 |

### 3.2 Modules

All targets are the latest stable release as of 2026-10-18.

| Module | Current | Proposed |
|---|---|---|
| Compose Multiplatform | 1.10.3 | 1.13.0-alpha02 |
| `material3` | 1.11.0-alpha03 | 1.13.0-alpha02 |
| **`androidx.core:core-ktx`** | 1.16.0 | **1.19.1** |
| `androidx.activity:activity-compose` | 1.12.4 | 1.13.0 |
| `androidx.room` | 2.8.4 | 2.8.5 |
| `androidx.work` | 2.11.1 | 2.12.0 |
| `androidx.datastore` | 1.2.0 | 1.2.1 |
| `material-icons-core` | 1.7.3 | 1.7.8 |
| Coil | 3.3.0 | 3.6.3 |
| kotlinx-coroutines | 1.10.2 | 1.11.0 |
| kotlinx-serialization | 1.10.0 | 1.11.0 |
| kotlinx-collections-immutable | 0.4.0 | 0.5.2 |
| Ktor | 3.4.0 | 3.6.0 |
| Koin | 4.1.1 | 4.2.2 |
| Kermit | 2.0.8 | 2.2.0 |
| KSP | 2.3.5 | 2.3.12 |

Two notes on the table:

- **KSP no longer tracks the Kotlin version.** It moved from
  `2.2.21-2.0.5`-style coordinates (Kotlin-bound) to standalone `2.3.x` releases, so
  Kotlin 2.4.21 does not force a KSP coordinate change. This is what makes the Kotlin
  bump tractable at all.
- **`material-icons-extended` is declared in the version catalog but referenced by no
  module.** It can be dropped from the catalog as part of this change. The 770 `Icons.*`
  usages all resolve through `material-icons-core`, so there is no APK-size impact
  hiding here.

---

## 4. Compatibility: no device is lost

`compileSdk` is a compile-time reference level; it does not restrict which devices can
install the app. The number that does is `minSdk`, and it is unchanged.

Verified SDK floors:

| Artifact | Its `minSdk` | Our `minSdk` |
|---|---|---|
| Compose foundation 1.10.0 (current) | 23 | 26 |
| Compose foundation 1.12.1 | 23 | 26 |
| Compose foundation 1.13.0-beta01 | **24** | **26** |

Every candidate library sits at or below our floor, so the supported device range is
identical before and after. `targetSdk` is left at 36, so no runtime behaviour change is
intended either.

---

## 5. The blocker (this is where we need a decision)

Everything above compiles **except one thing**, and it is structural rather than a
version conflict.

AGP 9.1.1 replaces the old `androidTarget()` integration with its own KMP plugin,
`com.android.kotlin.multiplatform.library`. Inspecting the AGP 9.1.1 artifacts shows
exactly what it supports:

```
KotlinMultiplatformAndroidLibraryTarget        present
KotlinMultiplatformAndroidLibraryExtension     present
KotlinMultiplatformAndroidDeviceTest           present
KotlinMultiplatformAndroidApplicationTarget    ABSENT
```

**AGP 9 supports Kotlin Multiplatform for library modules only.** Our app module,
`composeApp`, is `org.jetbrains.kotlin.multiplatform` **plus**
`com.android.application`, and that combination has no supported path on AGP 9. KGP
2.4.21 fails on AGP 9 with:

```
ClassCastException: ApplicationExtensionImpl cannot be cast to
com.android.base.BaseExtension
```

because `BaseExtension` was removed and KGP still reaches for it.

Everything else is done and verified:

| Step | Result |
|---|---|
| Compose 1.13.0-alpha02 over our sources | **compiles with zero source changes** |
| `CommonExtension` un-genericised (2 files) | done |
| `buildFeatures` / `compileOptions` lambda DSL → property assignment (2 files) | done |
| `"coreLibraryDesugaring" { }` → `add(...)` (Gradle 9 no longer parses it) | done |
| `android.builtInKotlin=false` (AGP 9 registers a `kotlin` extension that collides with KMP) | done |
| Gradle 9.3.1, AGP 9.1.1 applying | verified |
| SDK Platform 37.0 | installed |

So the migration is not blocked by our code. It is blocked by the shape of the app
module.

---

## 6. What this upgrade does *not* fix — and what it does

To keep the proposal honest and avoid a "newer must be faster" argument, we read the
release notes rather than assuming. The results split cleanly in two.

### 6.1 Compose itself: one relevant addition

Between foundation 1.10 and 1.13, 445 classes were added:

| Area | Added classes | Effect on our measured bottleneck |
|---|---|---|
| `Modifier.style {}` (new styling DSL) | 203 | none — new API surface |
| Text | 112 | none — **no text-measurement improvement** |
| Scroll | 45 | partial |
| Lazy (cache window / prefetch) | 24 | **the one relevant addition** |
| Semantics / a11y | 3 | none — **no accessibility-tree improvement** |
| Recomposition / Image / Focus | 0 | none |

The two most expensive things we measured — first-time text layout on item entry
(~16 ms frames) and the accessibility semantics pass (~13 ms frames) — are **not**
addressed by this upgrade. The cache window helps a different scenario (re-visiting
content already seen), which is real but narrower.

CMP 1.13 does carry two smaller wins worth naming, both from its release notes:

- no stack-trace allocation when internal coroutines are cancelled on a hot path;
- a fix for frame drops during the back gesture.

### 6.2 The module upgrades carry real hot-path work

These are independent of Compose and would justify part of the change on their own.

**Ktor 3.6.0** — our HTTP engine is OkHttp, and both API calls and image fetches go
through it:

| Issue | What changed |
|---|---|
| KTOR-9870 | OkHttp: **reduce coroutine dispatching and allocations** while reading response bodies |
| KTOR-9778 | `ktor-http` hot paths: boxed `Set<Char>` lookups and per-symbol encoder allocations removed |
| KTOR-9488 | nonce and hex function performance optimisations |

**Coil 3.4 → 3.6** — this one maps onto a symptom we actually chased:

| Version | Change |
|---|---|
| 3.4.0 | cache eligible non-2xx responses by default (`404`), stop caching non-cacheable ones (`500`) |
| 3.5.0 | **fix `CacheStrategy` being unable to refresh cached failure responses** (e.g. an expired cached `404`) |
| 3.6.0 | `allowPartialImage` — whether `StaticImageDecoder` accepts partial images |
| 3.6.0 | size the memory cache from `Runtime.maxMemory()` instead of assuming 512 MB |

While investigating an "images stop loading" report we found the app's own network
connections being closed, and separately that a failed load had no cheap recovery path.
"An expired failure stays cached and cannot be refreshed" is that shape of bug, and 3.5.0
fixes it upstream.

**kotlinx-coroutines 1.11.0** — release notes contain deprecations and bug fixes
(`shareIn`/`stateIn` coroutines being collected under R8), but **no performance entries**.
We list it as maintenance, not as a speed-up.

### 6.3 Conclusion

The Compose move buys the cache window and little else for our measured cases. **The
module upgrades are where the concrete hot-path wins are**, and they are the part of this
proposal that does not depend on resolving §5.

---

## 7. Options

**Option A — do it now, with the app-module restructuring.**
Migrate the 35 library modules from `com.android.library` + `androidTarget()` to
`com.android.kotlin.multiplatform.library` + `androidLibrary {}` (concentrated in six
convention-plugin files, since no module declares `androidTarget` directly), and split
`composeApp` into a plain Android application module plus a KMP module.

Cost: the split is architectural, not mechanical.
Benefit: current `androidx`, current Compose, and the cache-window work.

**Option B — upgrade everything except Compose, stay on `compileSdk` 36.**
Take the module upgrades that do not require 37 (Coil, coroutines, Ktor, Koin, Room,
Work, DataStore, activity-compose, `core-ktx` capped at **1.18.0**). Defer the toolchain
move.

Cost: minimal. Benefit: keeps the dependency graph current without touching the app
module shape.

**Option C — take `core-ktx` to 1.19.1 and stop there, on AGP 9.**
Not viable for the reason in §5: AGP 9 is what 1.19.1 requires, and AGP 9 is what our
app module cannot use. This is exactly why holding `core-ktx` at 1.18.0 under Option B is
a *consequence* of deferring, not a preference.

---

## 8. On `core-ktx` specifically

The question that motivated this document deserves a direct answer.

If we adopt `compileSdk 37` and AGP 9.1 — as §3 proposes — then `core-ktx 1.19.1` comes
along at no additional cost. Its constraints (`minCompileSdk=37`,
`minAndroidGradlePluginVersion=9.1.0`) are *exactly* the ones the toolchain move
satisfies. There is no reason to hold it back inside that change.

The 1.18.0 cap only appears under Option B, where we deliberately stay on
`compileSdk 36`. In other words:

> Pinning `core-ktx` to 1.18.0 is not a recommendation. It is the visible symptom of
> deferring AGP 9.

And the symptom will recur. `activity-compose 1.13.0` still accepts `compileSdk 36`;
`core-ktx 1.19.1` has already crossed. The next androidx release we want will cross too,
and each crossing costs another analysis like this one.

---

## 9. What we are asking for

1. **Confirmation that `compileSdk 37` + AGP 9.1 is the intended direction**, so the
   change is not treated as a one-off exception.
2. **A decision on §5**: is splitting `composeApp` into an Android-application module plus
   a KMP module acceptable? Nothing else in this proposal is blocked, but Compose 1.12+
   and the cache-window work are.
3. If the split is not acceptable for now: **approval for Option B** as an interim step,
   with `core-ktx` explicitly capped at 1.18.0 and a note in the build files explaining
   why, so the next person does not have to rediscover it.

We have the verification harness in place (device-independent work counts per tab switch
and per frame, plus paired frame-timing captures). Whichever option is chosen, the
change will be measured before and after rather than assumed to be an improvement.
