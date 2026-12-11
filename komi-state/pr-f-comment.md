Ran a one-round review of `19b92027f` (26 files, +1217/−26) with Open Code Review + DeepSeek Flash: 10 findings, 2m26s. Each one was verified against the tree before acting.

Fixed in `221b81775`:

- **pending timestamp lifecycle** — `confirmInstall` / `clearPending` / `markPending` now set or clear `pendingInstallReleasePublishedAt`, so a timestamp cannot outlive its park or be promoted from an earlier attempt
- **external install** — `observeExternalInstall` clears `installedReleasePublishedAt` with the other installed identity fields
- **receiver pass-through** — `PackageEventReceiver` passes the settled timestamp into `updateAppVersion` instead of letting the default drop it
- **stale digest** — `markAwaitingInstall` clears `pendingInstallAssetDigest`, so an old digest cannot settle against the new release identity
- **park timestamp source** — `parkForUser` only borrows `latestReleasePublishedAt` when the row's `latestReleaseId` matches the release being downloaded
- **dead code** — removed the unused backfill helper
- **park test coverage** — the fake records `releaseId` / `assetId` / `releasePublishedAt`, with cases for a matching release and for a row whose latest release is a different one

Not changed:

- the `sameTagRebuild` branch is redundant on today's `main` (the existing `decideBound` already reports a later timestamp); it becomes the deciding branch only after #1132 lands, which is the intended merge order
- the same-version verdict test cannot discriminate the new branch on this base for the same reason; it will once #1132 is in