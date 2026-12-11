Applied the OCR review (DeepSeek Flash, 35 files, 27 findings, verified before acting).

Correctness:
- the parked identity is adopted wholesale; the four fields can no longer mix two builds
- tag adoption also refreshes the release identity when the digest is proven equal, and refuses an asset-id mismatch when the digest is absent
- failed binding drops/rebinds are logged instead of swallowed
- the receiver no longer clears the parked pointer when the discard was retained
- details writes the timestamp only when the identity is known, and details-parked rows now carry a pending identity + `startedAt`
- every `markPending` caller records `startedAt`

Installer attribution removed as a trust signal:
- `installedBySelf` misreads Shizuku/Dhizuku/third-party installs (they report shell or the attribution package) and would unbind installs this app performed
- binding drops now use `PackageManager.lastUpdateTime > recorded lastUpdatedAt`, which is installer-agnostic
- `installedBySelf`, `apkSize` and the dead `setInstalledAssetDigest` were removed

Tests: timeout window, digest branch of `sameTagRebuild`, timestamp adoption, `installedAfterPark` boundary/null, `publishedAtOrNull` trim.