The same tag/identity mismatch had two separate causes; both are fixed in this PR now.

## 1. Self-update erased its own proof

The pending identity (`pendingInstallReleaseId/AssetId/Digest/PublishedAt`) was cleared before the package broadcast could settle it: `updatePendingStatus(false)` → `clearPending()`, and sync cleared a park whose file was already gone. The app kills its own process while installing, so nothing ever wrote the new identity.

- `clearPending()` still clears everything for real failures/abandons.
- sync no longer drops a park that still carries an identity.
- `PACKAGE_REPLACED` / `MY_PACKAGE_REPLACED` now settles the parked identity directly: the event itself proves the parked file landed.

## 2. Same-version installs looked like "no change"

Every detector compared `versionCode`/`versionName`, so a rebuilt package (test builds, republished same version) was invisible.

- A park records `pendingInstallStartedAt`.
- `PackageManager.lastUpdateTime >= pendingInstallStartedAt` proves the system installed our file even when the version did not move; the parked identity is written back.
- A foreign installer instead drops the untrusted binding (#998), with no hash.
- The tag and the four identity fields are written by one statement, and tag adoption refuses a contradicted identity.

## Verification

- `core:domain:jvmTest` (311 tests), `core:data:jvmTest`, `konsist`, `detekt`, `spotless`, debug compile: green.
- Schema is now v22 with `MIGRATION_21_22` adding `pendingInstallStartedAt`.
- Test package `testbuild-all-prs-20261021b` published; device verification of the v22 migration and a real self-update is pending (both devices dropped off USB).