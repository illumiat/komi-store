# Dependency upgrades: what each one buys us, and how we might sequence them

Hi [Name] — this is a follow-up to the earlier note about `compileSdk 37`. Rather than ask
for a blanket bump, we went through every candidate upgrade and wrote down what it
actually buys us, what it costs, and what we are unsure about. Sharing it so we can
decide together.

Nothing here is urgent. The goal is simply to make the trade-offs visible, so whatever we
choose is a deliberate choice rather than a default.

---

## 1. Short version

| Upgrade | What it buys | What it costs |
|---|---|---|
| **Coil** 3.3.0 → 3.6.3 | Fixes cached-failure recovery — the closest match to a user-reported symptom we have | Kotlin ≥ 2.4.10 (highest floor of any upgrade) |
| **Ktor** 3.4.0 → 3.6.0 | Less coroutine dispatching and allocation while reading response bodies (OkHttp engine) | Kotlin ≥ 2.3.21 |
| **Koin** 4.1.1 → 4.2.2 | Parallel module loading at startup, resolver performance work | Kotlin ≥ 2.3.20; must land on 4.2.2, not 4.2.0 |
| **Compose MP** 1.10.3 → 1.13 | Lazy cache window / prefetch, including a staggered-grid implementation | `compileSdk 37` + AGP 9.1 → blocked by app-module shape |
| **coroutines** 1.10.2 → 1.11.0 | Bug fixes under R8; one deprecation to migrate | Kotlin ≥ 2.2.20 (cheapest) |
| **androidx** (room, work, datastore, core-ktx, activity-compose) | Routine maintenance; no measurable performance claim we could verify | `core-ktx` caps at 1.18.0 on `compileSdk 36` |

The one-line version: **Coil and Ktor carry the concrete wins; Compose carries the one
we cannot back-port ourselves but which is the hardest to land; the rest is hygiene.**

---

## 2. Each upgrade in detail

### 2.1 Coil 3.3.0 → 3.6.3 — the one that matches a symptom

Sources: [Coil CHANGELOG](https://github.com/coil-kt/coil/blob/main/CHANGELOG.md)

| Version | Change |
|---|---|
| 3.4.0 | Cache eligible non-2xx responses (e.g. `404`) by default; stop caching non-cacheable ones (e.g. `500`) |
| **3.5.0** | **Fix `CacheStrategy` being unable to refresh cached failure responses** (e.g. an expired cached `404`) |
| 3.6.0 | `allowPartialImage` — whether `StaticImageDecoder` accepts partial images |
| 3.6.0 | Size the memory cache from `Runtime.maxMemory()` instead of assuming 512 MB |

Why we think this one matters most: while looking into an "images stop loading" report we
found the app's connections being closed, and separately that a failed load had no cheap
recovery path. *"An expired failure stays cached and cannot be refreshed"* is exactly that
shape of bug, and 3.5.0 addresses it upstream.

**Constraint:** Coil's declared Kotlin floor rises quickly.

| Coil | Declared `kotlin-stdlib` |
|---|---|
| 3.3.0 (current) | 2.2.0 |
| 3.4.0 | **2.3.10** ← equals our current Kotlin |
| 3.5.0 | 2.4.0 |
| 3.6.3 | **2.4.10** |

So Coil 3.4.0 is reachable today; the cache-refresh fix needs Kotlin 2.4.x. That single
dependency is what makes the Kotlin bump worth discussing at all.

### 2.2 Ktor 3.4.0 → 3.6.0 — hot-path allocation work

Sources: [Ktor 3.6.0 release notes](https://github.com/ktorio/ktor/releases/tag/3.6.0)

| Issue | Change |
|---|---|
| [KTOR-9870](https://youtrack.jetbrains.com/issue/KTOR-9870) | OkHttp: reduce coroutine dispatching and allocations while reading response bodies |
| [KTOR-9778](https://youtrack.jetbrains.com/issue/KTOR-9778) | `ktor-http` hot paths: boxed `Set<Char>` lookups and per-symbol encoder allocations |
| [KTOR-9488](https://youtrack.jetbrains.com/issue/KTOR-9488) | Nonce and hex function performance |

Our HTTP engine is OkHttp, and both API calls and image fetches go through it, so the
first item lines up with the paths we actually exercise.

**Constraint:** Kotlin ≥ 2.3.21.

### 2.3 Koin 4.1.1 → 4.2.2 — startup and resolver

Sources: [Koin 4.2.0 release](https://github.com/InsertKoinIO/koin/releases/tag/4.2.0),
[Koin 4.2.2 release](https://github.com/InsertKoinIO/koin/releases/tag/4.2.2)

| Version | Change |
|---|---|
| 4.2.0 | **Lazy Modules — parallel loading at startup for improved performance**, with benchmarks |
| 4.2.0-beta2 | Performance optimisation in scope resolution and thread safety |
| 4.2.0 | `CoreResolverV2` resolver rewrite |
| 4.2.1 / 4.2.2 | Fix resolver regressions, an ABI break, and scope issues introduced by that rewrite |

One scheduling note: the 4.2.0 resolver rewrite brought regressions that 4.2.1 and 4.2.2
fix. The release notes for 4.2.2 say plainly: *"Anyone hitting resolver issues on
4.2.0/4.2.1 should upgrade to 4.2.2."* So if we take this, we should land directly on
**4.2.2**, not on an intermediate.

**Constraint:** Kotlin ≥ 2.3.20.

### 2.4 Compose Multiplatform 1.10.3 → 1.13 — real, but narrow

Between foundation 1.10 and 1.13, 445 classes were added. Filtering them by area:

| Area | Added classes | Effect on the bottlenecks we measured |
|---|---|---|
| `Modifier.style {}` (new styling DSL) | 203 | none — new API surface |
| Text | 112 | none — **no text-measurement changes** |
| Scroll | 45 | partial |
| Lazy (cache window / prefetch) | 24 | **the one relevant addition** |
| Semantics / accessibility | 3 | none — **no accessibility-tree changes** |
| Recomposition / Image / Focus | 0 | none |

Two smaller items worth naming, both from the
[1.13 release notes](https://github.com/JetBrains/compose-multiplatform/releases):
no stack-trace allocation when internal coroutines are cancelled on a hot path, and a fix
for frame drops during the back gesture.

To be straight with you about the limits: the two most expensive things we measured were
first-time text layout when items enter the viewport (~16 ms frames) and the
accessibility semantics pass (~13 ms frames). **Neither is addressed by this upgrade.**
The cache window helps a different scenario — re-visiting content already seen — which is
worth having, but narrower than "the scrolling gets faster".

**Cost:** `compileSdk 37` + AGP 9.1, and a structural question (see §4).

### 2.5 kotlinx-coroutines 1.10.2 → 1.11.0 — maintenance

Source: [coroutines 1.11.0 release](https://github.com/Kotlin/kotlinx.coroutines/releases/tag/1.11.0)

There are **no performance entries** in the release notes. What is there:

- `CoroutineDispatcher` is deprecated as a coroutine context key; use
  `ContinuationInterceptor`. Needs a quick audit of our code.
- Fix: `shareIn`/`stateIn` coroutines could be garbage-collected under R8.
- Fix: an RxJava integration memory leak.

**Constraint:** Kotlin ≥ 2.2.20 — the cheapest of the set.

### 2.6 androidx group — hygiene

Release notes for these live on `developer.android.com`, which we could not reach from
this environment, so the evidence below comes from the published artifacts themselves:

| Library | Version | What the artifact shows |
|---|---|---|
| activity-compose | 1.12.4 → 1.13.0 | **0 new classes** — behaviour/bug-fix release |
| core-ktx | 1.16.0 → 1.18.0 | 6 new classes (`ContinuationBroadcastReceiver`, `ParcelKt`, …) |
| work-runtime | 2.11.1 → 2.12.0 | +39 / −13 classes: event-listener API, network constraint controllers split by SDK level. No performance claim we could verify |
| room | 2.8.4 → 2.8.5 | Artifact diff incomplete — **known gap** |
| datastore | 1.2.0 → 1.2.1 | No AAR metadata constraints |

**One cap worth noting:** `core-ktx 1.19.1` requires `compileSdk 37` + AGP 9.1. On
`compileSdk 36` the ceiling is **1.18.0**.

---

## 3. What we verified by building, not by reading

We did not want to propose a Kotlin bump on theory, so we tried it.

| Combination | Result |
|---|---|
| Kotlin 2.4.21 + AGP 8.13.2 + Compose MP 1.10.3 + `compileSdk 36` | **Builds successfully** |

Two things came out of that.

**A placeholder leaked into a source file.** This one is worth a quick look regardless of
what we decide about versions:

```kotlin
// core/data/src/androidMain/.../createDataStore.kt
context.filesDir.resolve(
    _root_ide_package_.zed.rainxch.core.data.local.data_store.dataStoreFileName
).absolutePath
```

`_root_ide_package_` is an IDE placeholder, not valid Kotlin. Kotlin 2.3 accepted it;
2.4 rejects it. It is the only occurrence in the repo, and the constant is in the same
package, so the sibling `jvmMain` file already refers to it by the plain name. We fixed it
locally to get the build through.

**AGP 8.13.2's R8 cannot parse Kotlin 2.4 metadata.** The build emits:

```
D8: An error occurred when parsing kotlin metadata. This normally happens when using a
newer version of kotlin than the kotlin version released when this version of R8 was
created.
```

Debug builds are unaffected (no shrinking). **We have not yet validated a release build**,
and we would rather flag that than discover it later. If it turns out to matter, then the
Kotlin bump and the AGP bump stop being separable — which is the main reason we are
raising both in one conversation.

---

## 4. The one thing we cannot decide alone

AGP 9.1 supports Kotlin Multiplatform **for library modules only**. Inspecting the AGP
9.1.1 artifacts:

```
KotlinMultiplatformAndroidLibraryTarget        present
KotlinMultiplatformAndroidLibraryExtension     present
KotlinMultiplatformAndroidApplicationTarget    ABSENT
```

`composeApp` is KMP plus `com.android.application`, and that combination has no supported
path on AGP 9. With Kotlin 2.4.21 the failure is concrete:

```
ClassCastException: ApplicationExtensionImpl cannot be cast to
com.android.build.gradle.BaseExtension
```

Everything else in the migration is done and verified on our side (Gradle 9.3.1, AGP
9.1.1 applying, SDK 37.0 installed, Compose 1.13 compiling our sources with zero code
changes). This is the only open item, and it is a shape-of-the-project question rather
than a version conflict.

Two ways it could go, both fine by us:

- **Split `composeApp`** into a plain Android application module plus a KMP module. Larger
  change, unblocks everything.
- **Defer** the Compose move and take only the module upgrades that fit today. We would
  cap `core-ktx` at 1.18.0 and leave a comment in the build files so the next person does
  not have to rediscover why.

---

## 5. How we would sequence it

### Phase 0 — no toolchain change

coil 3.4.0, coroutines 1.11.0, immutable 0.5.2, room 2.8.5, datastore 1.2.1, work 2.12.0,
activity-compose 1.13.0, core-ktx 1.18.0, material-icons-core 1.7.8.

Nothing here needs `compileSdk 37` or a new Kotlin. Verification: build, plus our
device-independent work counts (recompositions per frame, `StaticLayout` count, per-switch
recompositions) to confirm nothing regresses, and a check that the icon/image path keeps
its current numbers.

### Phase 1 — Kotlin 2.4.21

Unlocks coil 3.6.3, ktor 3.6.0, koin 4.2.2, kermit 2.2.0, serialization 1.11.0.

Before landing: fix the placeholder, audit the `CoroutineDispatcher` deprecation, and
**run one release build** to settle the R8 question.

### Phase 2 — AGP 9 / `compileSdk 37`

Gated on the app-module decision above. This is what unlocks Compose 1.13 and
`core-ktx 1.19.1`.

---

## 6. Where we are less than certain

Listing these so the picture is not more confident than it should be:

| Item | Status |
|---|---|
| R8 on AGP 8.13.2 handling Kotlin 2.4 metadata | Warning observed; release build not yet run |
| `room` 2.8.5 benefits | Artifact diff incomplete |
| androidx release notes | `developer.android.com` unreachable here; conclusions rest on artifact diffs |
| Whether a declared `kotlin-stdlib` floor equals a hard compiler requirement | Not verified one by one; Coil 3.4.0 sitting exactly at 2.3.10 is the only edge case |

---

## 7. What would help

1. A steer on the `composeApp` split (§4) — that is the only thing blocking Phase 2.
2. A view on whether Phase 1 is worth doing before the split, or whether it is tidier to
   do both together. We are genuinely torn: doing Kotlin 2.4 first gets the Coil fix out
   sooner, but if the R8 warning turns out to be real, the two become one change anyway.
3. If Phase 0 looks reasonable to you, we are happy to prepare it as a small, independent
   change while the above is being discussed.

Whichever way it goes, we will measure before and after rather than assume the numbers
move. Happy to split or reshape this however is most convenient for review.
