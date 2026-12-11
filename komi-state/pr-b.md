#998 started recording what a parked install points at (`pendingInstallReleaseId` / `pendingInstallAssetId` / digest) and what the device runs, but `installReachedTarget` never consulted those fields. It decided from the latest-release snapshot alone, so once the snapshot moved (a channel switch, a newer release) a parked row could never be considered reached: the "Install" state stayed on screen forever, even after the user installed the very build the park pointed at.

## What

- A park whose release id matches the installed release id settles immediately: the device already runs it.
- A semantic-version parked tag equal to the installed tag settles the same way.
- Rolling / unknown tags keep requiring a version code or the identity above, because one tag means different builds there.

```kotlin
private fun InstalledApp.parkedBuildAlreadyOnDevice(): Boolean {
    val sameRelease =
        pendingInstallReleaseId != null && pendingInstallReleaseId == installedReleaseId
    val parkedTag = pendingInstallVersion ?: latestVersion
    return sameRelease ||
        (parkedTag != null && !parkedTagIsAmbiguous() && VersionMath.isSameVersion(parkedTag, installedVersion))
}
```

## Testing

New cases in `PendingInstallResolutionTest`:

- `a_park_on_the_release_the_device_already_runs_converges`
- `a_park_on_the_version_the_device_already_runs_converges`
- `a_rolling_tag_with_the_same_name_still_keeps_the_park` (guard)

`core:domain:jvmTest` and `core:data:jvmTest` are green; `spotlessApply` and `detekt` too.
