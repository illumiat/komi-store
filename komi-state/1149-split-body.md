Timestamp-only split of #1149, as requested.

## What this PR carries

- Stored `installedReleasePublishedAt` on the installed identity; the update window is preferred, the stored value covers a release the window no longer carries, and a window hit backfills it.
- `sameTagRebuild`: same tag, different bytes, later publish time decides an update before the name-based guard.
- Migration **20→21** only (`installedReleasePublishedAt`, `pendingInstallReleasePublishedAt`).
- Against #1137: `markAwaitingInstall` stores the parked digest together with release id, asset id and release timestamp.

## Review fixes

- Restored `a_newer_stable_tag_wins_over_a_bound_prerelease_timestamp` and `a_bound_nightly_still_sees_a_later_stable_release`.
- `resolveInstalledBinding` calls `setInstalledAssetDigest` directly, without `runCatching`.
- `confirmInstalledDigest` computes `shouldConfirmDigest` first and only then looks up the installed package.

## Not in this PR

Same-version settlement (`pendingInstallStartedAt`, `lastUpdateTime` settle/drop, same-version clear, 24h timeout) is deferred to a follow-up PR, with the four issues from the review fixed first.

Push was fast-forward; no force.