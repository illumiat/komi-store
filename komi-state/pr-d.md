A repository that replaces an asset with a different name leaves the stored URL dead. The existing recovery only accepts a same-name asset in the same release (or the newest release carrying that name), so a rename or a wholesale release swap still ended in a 404 with no fallback.

## What

When the same-name refetch finds nothing, the orchestrator now asks the tracked-release resolver what the app should install now and retries once with that asset:

```kotlin
val refetched =
    assetSourceRefetcher.refetch(spec) ?: resolveTrackedReplacement(spec)
```

`resolveTrackedReplacement` reuses the app's filters, variant pins and rename handling, and skips the retry when the resolved URL is the one that just failed. It records the new URL, tag and asset id in the entry, so the rest of the flow (digest check, park, install) works unchanged.

If the resolver also finds nothing, the signed-in asset API and the original failure remain as before.

## Testing

New case in `DefaultDownloadOrchestratorAssetRefetchTest`: the same-name refetch returns null, the resolver returns the renamed asset, and the download finishes at its new URL with its own digest verified.

- `core:data:jvmTest` green (7 tests in that class)
- `spotlessApply` and `detekt` green