## Summary

Application icons were resolved inside composition, on the main thread: every card
showing an installed app called `PackageManager.getApplicationIcon(...).toBitmap()`,
and pending-install cards parsed the APK archive, in a `remember` block. Those are disk
reads, and the result died with the composable.

The change introduces a process-wide `AppIconCache`, makes composition a reader of it,
and warms it before the library screen composes.

```diff
 InstalledAppIcon
-  remember(packageName, apkFilePath, packageManager) {
-    resolveInstalledIcon(...) ?: apkFilePath?.let { resolveApkIcon(...) }
-  }
+  cache.observe(key)
```

```text
core/presentation/src/
├── commonMain/…/AppIconCache.kt              # expect: Key, get, observe, prefetch
├── androidMain/…/AppIconCache.android.kt     # impl
├── jvmMain/…/AppIconCache.jvm.kt             # NoOp; desktop has no icon resolution
└── androidMain/…/InstalledAppIcon.android.kt # consumer

composeApp/…/app/components/AppIconWarmup.kt  # warms at the composition root
```

## Design

```text
InstalledAppIcon (composition)
  cache.observe(key)
    stateFor(key)        -> per-key MutableStateFlow, seeded from cache (null if absent)
    request(key, state)  -> starts a resolve unless cached or already running
  collectAsState(initial)

resolve(), Dispatchers.IO
  resolveInstalledIcon  -> getApplicationIcon().toBitmap()
    ?: resolveApkIcon   -> re-read the APK at apkFilePath
  publish: cache[key] = bitmap; state.value = bitmap
```

**Cache.** `LinkedHashMap` with access order, bounded by `ICON_CACHE_SIZE`, keyed by
`Key(packageName, apkFilePath)`. The path is part of the key because a pending-install
tile and an installed tile for the same package can carry different icons, and reading
one out of an archive is a different lookup from asking the package manager.

**Watch channel: one `MutableStateFlow` per key.** An observer must be able to obtain
the current value at the moment it attaches, independent of when the resolve finishes.
A shared `SharedFlow` cannot give that — without replay, a value published before a
subscriber attaches is lost and the observer has nothing left to correct it. A
`StateFlow` always has a current value, so "subscribe before or after the resolve" is
not a question the observer has to answer. It also keeps observers independent: a
change to one key wakes only its own watchers.

**Single flight.** `request` returns early if the key is cached or present in
`inFlight`. Twenty-two cards composing in one frame ask for their icons in the same
frame; without this they would race on the same package and each read the same file.

**Concurrency contract.** `cache`, `inFlight` and `generations` are guarded by one lock
and are only meaningful together — what is cached, what is being resolved, and which
package generation each of those belongs to. Registration, the generation capture and
the cleanup all happen inside it, and cleanup only mutates the cache if the recorded
job is still its own.

**Invalidation.** `ACTION_PACKAGE_REPLACED` / `REMOVED` / `ADDED` drops the affected
entries, then re-requests them. Two properties the design depends on:

- the affected set spans `cache ∪ inFlight ∪ states`. A key can be in a third place —
  mid-resolve, or held only by a watcher after the LRU evicted its entry — and missing
  either leaves that key showing its old icon (or nothing) for as long as a composable
  stays composed.
- each package carries a generation that the invalidation bumps. A resolve captures the
  generation it started under and publishes only if that is still current, so a lookup
  that was reading the pre-update package state cannot re-seat a stale bitmap. The
  per-key flow is reset to `null` inside the same critical section, so a replacement
  bitmap cannot land and then be overwritten by the placeholder.

**Rasterisation target.** Icons are rasterised at 64 dp — the largest size any caller
draws them at — rather than the drawable's intrinsic size. An adaptive icon's intrinsic
canvas is 108 dp, about 432×432 here, so this cuts decode time and resident memory by
roughly ten for no visible difference, since every call site downscales on draw anyway.
One shared target size also keeps a single cache entry per package, which is why the
size is not part of `Key`. A drawable reporting no intrinsic size is rasterised into the
target box instead of being dropped: shape and colour icons legitimately report `-1`.

**Warm-up.** `observe` can only serve what is already resolved, so warming from inside
the library screen cannot fix its first frame — the grid subcomposes its tiles in the
same frame the tiles ask for their icons. The warm-up therefore lives at the composition
root, which is composed from launch and outlives every tab. It mirrors the keys the
tiles compose (including `pendingInstallFilePath`) and re-warms on every list emission,
since the list starts empty and fills in after a sync. `prefetch` publishes into the
cache without minting a `MutableStateFlow` per warmed key — it has no watcher, and a
later `observe` seeds itself from the warm cache.

## Evidence

Paired on-device measurement (SM-X730, SDK 36), same session, same procedure, an
identical probe on both sides logging package, thread name, and whether the thread is
`main`.

**Step 1 — resolution leaves the main thread.** `54a807c7` vs base `3351dd8d`:

| | base | this branch |
|---|---|---|
| `RESOLVE` calls | 28 | 24 |
| on `main` | **28** | **0** |
| on `DefaultDispatcher-worker` | 0 | **24** |
| distinct packages | 14 | 23 |
| resolves per package | 2.00 | 1.04 |

Main-thread resolution is eliminated, and repeated visits to the same list no longer
re-resolve each icon. Absolute call counts are not comparable — the two runs composed a
different number of distinct packages — so the normalised figures carry the claim.

**Step 2 — resolution happens before the first frame.** Cold start, 15 s on the start
tab before opening the library, twice, on the final tree:

| | run 1 | run 2 |
|---|---|---|
| resolves before the library opens | 24 | 24 |
| resolves after it opens | 3 | 3 |
| of those, on the main thread | 0 | 0 |

24 is `WARMUP_ICON_LIMIT`; the 3 remaining are tiles past that limit.

**Correctness** was checked by extracting the cache's state transitions
(`cache` / `inFlight` / `generations`) into a pure model and exhaustively searching all
interleavings: 52 runs, 4.8 M reachable states, 19.2 M transitions, every "green"
reporting how many times it was actually exercised so vacuous passes stay visible. That
verified the design, not the implementation — the model assumes `synchronized` and
`ConcurrentHashMap` are atomic, and it does not cover `PackageManager`, broadcast
delivery, or Compose's collector timing.

The final tree differs from the tree three review models saw by four fixes they
surfaced: the warm-up key path, the `states` half of the affected set, the `prefetch`
state allocation, and the intrinsic-size fallback. Each was reported independently by
two or three models and verified against the source before being applied.

## Merge Danger

**Door:** two-way — confined to how one component obtains its icons; reverting restores
the old synchronous path, with no data migration and no persisted state.

**Blast Radius:** icon rendering on one screen

Observable behaviour:

- **A card's first paint can still show the placeholder, then the icon** for tiles past
  the warm-up limit, or in a library that is still empty at launch.
- **Icons refresh on package events.** A replace / remove / add drops the cached entry
  and re-resolves.

Known limitations, documented at each site:

- `states` keeps one entry per key ever watched, and a `MutableStateFlow` holds its value
  strongly, so the memory ceiling is "keys ever watched", not `ICON_CACHE_SIZE`.
  Subscription counting cannot bound it: `observe` hands the flow to the caller, so "in
  use" begins when it returns, while collection may start later — a collector that has
  not started yet is indistinguishable from an idle key, and dropping its entry strands
  the caller on a flow the writer no longer holds.
- an app update delivers three broadcasts (REMOVED / ADDED / REPLACED), so one update
  runs the invalidation cycle three times and the tile can flash the placeholder.
  Collapsing them needs `EXTRA_REPLACING` semantics, which was not confirmed against an
  authoritative source and so was left alone.
- a key that can never resolve (package gone, APK missing) is retried once per
  subscription; a transient failure would become permanent under a negative cache.
- a library that is still empty at launch cannot be warmed, so its first visit resolves
  cold.
