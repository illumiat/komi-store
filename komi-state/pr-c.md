Three symptoms reported on the signed test build, one cause each.

## 1. The library kept offering "Install" after the park was reset

``clearPending()`` cleared ``isPendingInstall`` but left ``pendingInstallFilePath`` (and the parked tag/asset next to it). The cards show the button whenever the path is non-null, so the row offered "Install" forever. Tapping it resolved a release that no longer existed and failed with ``No release found for Komi Store``.

``````kotlin
fun InstalledApp.clearPending(): InstalledApp =
    copy(
        isPendingInstall = false,
        pendingInstallFilePath = null,
        pendingInstallVersion = null,
        pendingInstallAssetName = null,
        ...
    )
``````

The cards now also require ``isPendingInstall``, so a stale pointer can never paint a phantom button.

## 2. A fork build resolved an empty release window

The self entry of a fork install (a test release installed through the app) tracks the fork's repository; those releases are pre-releases, and that row had ``includePreReleases = false``. The check saw an empty window and reported "No release found".

The self entry now includes pre-releases when it does not track the upstream repository, so a fork build keeps updating itself while upstream installs keep their setting.

## 3. A pointer without the flag is discarded

On start, a self row whose ``pendingInstallFilePath`` is set while ``isPendingInstall`` is false is cleaned with ``discardParkedInstall``.

## Verification on device

Constructed the exact fork state in the database, launched the fixed build:

```
repoOwner/repoName   illumiat/komi-store   (kept — a fork build tracks the fork)
includePreReleases   0 -> 1
isPendingInstall     0
pendingInstallFilePath  <path> -> null
latestVersion        resolved to testbuild-all-prs-20261020a
```

The phantom "Install" button and the "No release found" error are gone.

``core:domain:jvmTest`` (new ``clearing_a_park_drops_its_pointer``), ``spotlessApply`` and ``detekt`` are green.