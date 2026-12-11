Test builds reuse one versionCode and one versionName, and a tag like `testbuild-all-prs-20261020c` has no scheme. A park can therefore never prove it landed through the version rules:

```
versionCode >= target      -> 22 >= null / 22, never changes
versionName == parked tag  -> "1.9.3" vs "testbuild-...c", never equal
```

The library card stays on "ready to install" from the same tag to the same tag, and nothing can dismiss it.

## What

A park now records the SHA-256 of the file it just downloaded — the verify step already hashed those bytes — and the update check settles the row when the installed APK hashes to the same value:

```kotlin
val digestMatch = parkedDigest != null && installedHash != null &&
    normalizeDigest(parkedDigest) == normalizeDigest(installedHash)
// Parks written before the digest column existed only have the file itself.
val fileMatch = parkedDigest == null && hashOrNull(parkedPath) == installedHash
```

- `markAwaitingInstall()` carries the digest into `pendingInstallAssetDigest`
- `parkForUser()` hashes the downloaded file before parking
- `checkForUpdates()` settles the row, adopts the installed identity and clears the pointer

Digests are normalized (prefix and case) before comparing, and a park with no file at all is cleared.

## Testing

- New domain test: settling a park the device already runs clears the pointer.
- `core:domain:jvmTest`, `core:data:jvmTest`, `spotlessApply` and `detekt` are green.
- Device check follows on the build that carries this PR.