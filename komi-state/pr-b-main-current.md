# Main: make update checks single-source and make install handoff safe

## Why this PR exists

The old update path had three separate problems:

1. A check could read the revision too late, so an older result could overwrite a newer one.
2. The update flag, skipped tag, metadata, and pending install fields could be written from several places with different rules.
3. 閳ユ凡e do not know閳?was flattened into 閳ユ笜o update閳? so the UI could not tell the difference.

This PR gives the update path one snapshot, one decision, one write path, and an explicit `Unknown` result. It is stacked on the DB PR.

## Fork stack

This is the Main layer of the update-evidence stack in our fork. It replaces upstream PR #1288, which stays untouched. The branch base is the fork DB PR #3.

## Base

Stacked on #3 (`stack/update-evidence-db`). Do not merge before #3. The UI PR is #5, stacked on this branch.

## What this PR changes

### 1. One snapshot before any decision work

```text
read app row + revision together
-> select release
-> judge evidence
-> commit under that revision
```

The app row and the fence revision are read in one transaction before network or file work. A late writer can no longer make a stale result look current.

### 2. One compare-and-set write path

- `UpdateStore.commit` advances the fence first, then writes state.
- A stale commit writes nothing.
- A lost CAS re-reads the snapshot and re-decides once; it does not retry the old selection.
- An unmatched window never retries a clear.
- If the user turns update checks off during a check, both commit and retry refuse to restore the update state.
- If the user turns prereleases off during a check, the retry filters effective prereleases, including tag-based ones.

### 3. All update-state writes go through the store

This includes:

```text
save installed app
full-row update
update installed version
clear install binding
skip release
disable checks
failed-check timestamp
pending install staging
parked install settlement
delete row + fence
```

Full-row writes still update normal app data, but they can no longer move the fence or overwrite a newer check.

### 4. Unknown is explicit and persisted

- `UpdateEvidenceAssessment` reports missing evidence only when the comparison truly cannot be made.
- If digest evidence already decides the case, a missing publish time does not force `Unknown`.
- `Unknown` is written to `updateCheckMetadataJson` without changing the stored release or skipped tag.
- Install, skip, disable, and unmatched paths reset or update metadata so an old `AVAILABLE` result cannot survive.
- `getUpdateCheckResult` reads the persisted result for the future UI.

### 5. Pending install lifecycle is restored

- First install handoff writes `pendingInstallStartedAt`, target version code, and target identity.
- A parked download does not start the 24-hour timeout; only the handoff does.
- Cancel and discard clear all pending fields and the pending notification.
- Failed park persistence fails the card instead of announcing a park that the database does not know.
- A proven system event settles the parked identity in one transaction.
- Proven install binding writes tag, release/asset ids, digest, published time, and `boundAt` together.

### 6. Forced selection stays honest

- The forced Details path uses only the stored binding.
- It performs zero APK reads or hashes.
- The page-selected release and asset stay the pair that is recorded.
- The older-window guard still prevents a generic stale window from moving the stored release backwards.

### 7. DB25 verdict parity

The DB25 verdict behavior is restored as a regression suite:

```text
88 cases; all 87 original cases present
```

This covers same-tag, same-release, filename rebuild, forced selection, unreadable installed file, timestamp tags, and skipped-tag supersession.

### 8. Naming is frozen before UI and JS work

The public vocabulary is:

```text
UpdateCheckResult
UpdateVerdict.Decision
UpdateCheckMetadataCodec
InstalledRelease / StoredRelease / MatchedRelease / BoundRelease
stageInstall / settleInstall / clearInstall / observeExternalInstall
```

The codec and field rename do not change the persisted JSON keys. The column rename itself is in DB PR #3, and the durable rules are in the repository root `DB-NAMING.md`.

## Review map

| Area | Main files |
|---|---|
| Pure decision | `UpdateVerdict`, `UpdateEvidenceAssessment`, `UpdateEvidence` |
| Snapshot and writes | `UpdateSnapshot`, `UpdateStore`, `UpdateGateway` |
| Metadata | `UpdateCheckMetadata`, `UpdateCheckResult`, `InstalledAppDao` update queries |
| Install lifecycle | `InstalledAppUpdates`, `DefaultDownloadOrchestrator`, `ParkedInstallSettler` |
| Event path | `PackageEventReceiver`, `SyncInstalledAppsUseCase`, `AutoUpdateWorker` |
| Repository | `InstalledAppsRepository`, `InstalledAppsRepositoryImpl` |
| Tests | `UpdateVerdictTest`, `UpdateStoreTest`, `InstalledAppsUpdateCheckWindowTest`, `SyncInstalledAppsUseCaseParkTest` |

Suggested review order: pure decision, snapshot and CAS, pending/install lifecycle, metadata and Unknown, receiver/sync, parity tests.

## What reviewers should check

- A stale check cannot overwrite a newer state.
- Turning checks off during a check wins.
- A lost CAS does not retry the old selection.
- `Unknown` does not clear the stored update state.
- A pending park does not expire before handoff.
- Cancel/discard removes identity, path, and notification.
- A proven install writes all binding fields together.
- Forced selection does not read the APK.
- An older generic window does not regress the stored release.
- The DB25 verdict cases are still present.

## Tests

Run on `fee0a2f77` on the DB base:

```text
spotlessCheck
compileKotlinJvm
compileAndroidMain
:androidApp:compileDebugKotlin
jvmTest
detekt
:konsist-test:test
:androidApp:assembleDebug
lintDebug
lintAndroidMain
stabilityCheck
```

All green. The run includes core domain/data, feature apps/details, konsist, and the Android debug build.
The run also covers the existing advanced asset filter paths in a dedicated test class: latest-release asset selection, fallback to an older matching release, and no fallback when the flag is off.

## Fixed: stale update label after install

The tablet kept a stale update label after installing a rolling test build. The installed and stored release, asset, digest, and tag were identical, but `isUpdateAvailable` remained 1.

`settleInstallFromSystem` recomputed the flag from `latestVersion` versus `installedVersionName` when `latestVersionCode` was null. A rolling tag and a semantic version name are not comparable, so the flag was written back to true after the pending install settled.

The first fix cleared the flag when the settled tag equalled the stored latest tag and no snapshot code was known. A follow-up review found that tag equality alone was too broad: the same rolling tag can name a rebuilt asset. The final logic compares the stored release/asset/digest against the settled installed identity through `VersionMath.assetBuildChanged`.

The resulting contract is:

```text
unknown code + same tag + unchanged build -> clear the update flag
unknown code + same tag + changed build   -> keep the update flag
known code or a different tag             -> existing comparison, unchanged
```

Digest comparison keeps its existing priority: equal digests suppress an asset-id-only difference.

Regression coverage now drives the real `pendingInstallResolution` entry before settlement:

```text
settling_the_installed_stored_tag_without_a_build_change_clears_the_flag   green
settling_the_stored_tag_with_a_new_digest_keeps_the_flag                   red before, green after
settling_the_stored_tag_trusts_the_digest_over_the_asset_id                green
a_zero_snapshot_code_still_counts_as_unknown_when_settling                 green
settleInstallFromSystemKeepsUpdateFlagWhenSnapshotNewer                    still green
```

The `InstalledAppUpdatesTest` suite has 57 tests, all passing. Full compile, JVM test, detekt, konsist, Android lint, assembleDebug, stability, and GitHub CI gates pass on `fee0a2f77`.

## Device verification

Verified on tablet SM-X730:

```text
reproduced row       installed == latest == testbuild-all-prs-20261201
                     identical releaseId / assetId / digest
                     isUpdateAvailable = 1, updateCheckMetadataJson = NULL
fixed APK sha256     5132c5d7d26a433c544eca6b4429bb08f1200e18ab77f8af1c5dd0ac1ec16254
installed hash       matches the rebuilt 20261201a APK
library state        Up to date, no update label
self flag            0
available updates    0
database             user_version 26, integrity_check ok
```

The exact pending-settle path is covered by the red/green regression test; the device check confirms the fixed artifact no longer shows the stale label.


## Not in this PR

- Schema, migrations, compat, and file operations: DB PR #3.
- Recovery notice, Unknown display, and forced-selection wiring: UI PR #5.
- Non-blocking startup gate and recovery screens: a later UI-2 PR.
- JS/source adapters: JS PR.
- Automated Android device instrumentation: not part of this PR; manual tablet verification is listed above.
- Same-version database merge: not a product path.

## Supersedes

This replaces the stale, unmerged update-stack PRs authored by this account: #1211, #1212, #1213, #1241, #1242. They are closed. No external contributor work is included.








