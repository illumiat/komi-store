The update verdict reads the installed release's `publishedAt` from the freshly fetched window:

```kotlin
releasePublishedAt = installedReleaseId?.let { id -> releases.firstOrNull { it.id == id }?.publishedAt }
```

When that release is **deleted upstream**, or rotated out by newer releases, the lookup returns null and a same-tag re-release has nothing to compare against.

## What

The binding now carries the timestamp:

- `installedReleasePublishedAt` (new column) is written when a release is installed
- `pendingInstallReleasePublishedAt` (new column) is parked with the download and adopted when the park settles, so tag-only builds without a usable versionCode keep their timestamp too
- the verdict prefers the **fetched window** and falls back to the stored value; a window hit backfills the stored value
- a **same-tag** stable release is an update only when its bytes differ **and** its timestamp is later; cross-version stable decisions still use the version comparison (no backport false positives)
- a stored timestamp only counts while it parses, so a corrupt value cannot suppress updates

## Edge cases covered

| Case | Behaviour |
|---|---|
| Release deleted upstream | stored timestamp is the baseline |
| Release rotated out of the window | stored timestamp is the baseline |
| Same tag, same bytes | same-file short-circuit wins, no update |
| Same tag, different bytes, later time | update (re-release) |
| Same tag, different bytes, no/older time | no update |
| Different version (backport published later) | version comparison decides, no downgrade |
| Stored value corrupt | ignored, window fallback |
| External install (no release info) | timestamp null, backfilled on the next check |

## Schema

Version 21 adds the two nullable columns (`MIGRATION_20_21`, `21.json` exported).

## Testing

- New tests: republished same-tag with new bytes / same bytes / older time; `confirmInstall` records the timestamp; a settled park adopts the parked timestamp; `publishedAtOrNull` rejects junk.
- `core:domain:jvmTest`, `core:data:jvmTest`, `konsist-test:test`, `spotlessApply`, `detekt` are green.

## Merge note

This touches the same files as #1132 (verdict binding) and #1137 (park digest). It is written against current `main`; whichever of those lands first, I will rebase and resolve.