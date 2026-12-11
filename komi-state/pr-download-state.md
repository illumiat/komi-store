Fixes two download/install state bugs that both come from state being keyed by package alone.

## 1. Stable and pre-release shared one progress bar

The orchestrator keeps one entry per package, and the details screen mirrored whichever entry it observed. Switching the release channel therefore kept painting the other channel's progress on the visible card.

The observer now derives the entry's channel from its release tag:

```kotlin
val entryCategory =
    if (allReleases.firstOrNull { it.tagName == entry.releaseTag }
            ?.isEffectivelyPreRelease() == true) PRE_RELEASE else STABLE
if (showingCategory != ALL && entryCategory != showingCategory) return@collect
```

A channel switch also resets the progress fields first, so nothing stale survives the toggle.

## 2. The card fell back to "Update" after the installer opened

`AppsViewModel` cleared `pendingInstallFilePath` unconditionally right after `installer.install(...)` returned. With a delegated install (system prompt / third-party installer) that is wrong: the APK is still parked and uninstalled, so the card lost its pointer, reverted to "Update", and the next tap re-ran the verify/install pipeline (a progress phase that is not a download).

The outcome is now captured and only `COMPLETED` clears the pointer:

```kotlin
val installOutcome = installer.install(filePath, ext)
if (installOutcome == InstallOutcome.COMPLETED) {
    installedAppsRepository.setPendingInstallFilePath(app.packageName, null)
}
```

`DELEGATED_TO_SYSTEM` keeps the parked file, so the card keeps offering "Install" until `PackageEventReceiver` proves the new version landed (that path already exists and clears it).

## Testing

- `assembleDebug`, `spotlessApply`, `detekt`, `lintDebug` and `debugStabilityCheck` are green on this branch.
- Not device-verified yet: no device was attached while preparing this PR. The intended manual checks are (a) start a stable download, switch to pre-release and back, and confirm the progress only shows on the downloading channel; (b) update from the library, cancel the system installer, and confirm the card stays on "Install" instead of "Update".
