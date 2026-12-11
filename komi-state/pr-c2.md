Reports on the signed test build showed a library row stuck on **Install** with **`No release found for Komi Store`**. Four faults, one per layer.

## 1. A cleared park kept its pointer

`clearPending()` cleared `isPendingInstall` but left `pendingInstallFilePath` (and the parked tag/asset next to it). The cards showed the button whenever the path was non-null, so the row offered "Install" forever.

Now the pointer goes with the flag, and the cards require `isPendingInstall` before showing "Install".

## 2. A fork install resolved an empty release window

The self entry of a fork install tracks the fork's repository, whose releases are pre-releases, but the row had `includePreReleases = false`. The check saw an empty window and the tap resolved nothing.

The self entry now includes pre-releases when it does not track the upstream repository, so a fork build keeps updating itself while upstream installs keep their setting.

## 3. A failed install wrote a permanent error

When the parked file was gone, Install fell back to `redownloadPendingApp`, and the resolution throw was written into the card state. Every tap repeated it.

`lookUpUpdateTarget` now throws a typed exception; both the update and re-download paths catch it and settle the row:

```kotlin
catch (e: NoReleaseFoundException) {
    settleMissingRelease(app, e)   // dismiss, discard the pointer, re-check, Idle
}
```

“No updates available” is reported once instead of a persistent error.

## 4. A pointer without the flag is discarded

On start, a self row with `pendingInstallFilePath` set while `isPendingInstall` is false is cleaned with `discardParkedInstall`.

## Verification on device

Constructed the exact fork state in the database and launched the fixed build:

```
repoOwner/repoName      illumiat/komi-store   (kept — a fork build tracks the fork)
includePreReleases      0 -> 1
pendingInstallFilePath  <path> -> null
latestVersion           resolved to testbuild-all-prs-20261020a
```

The phantom "Install" button and the "No release found" error are gone.

`core:domain:jvmTest` (new `clearing_a_park_drops_its_pointer`), `spotlessApply` and `detekt` are green.