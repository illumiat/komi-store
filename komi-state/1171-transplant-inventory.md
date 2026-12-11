# #1171 transplant inventory (summary)

Full analysis of `8a2c7c542..2d6434410` against latest main `fc65863bd`.
`git merge-tree` is clean: there is no textual conflict, only semantic/compile/test risks.

## Scope
- 32 files, +3834/-134.
- ~2775 added lines are schema JSON; ~1059 are code/tests.
- Main DB version: 21. Branch: 24 (`21→22 pendingInstallStartedAt`, `22→23 boundAt`, `23→24 pendingInstallVersionCode`).
- The migration order is P→B→P; a 2-layer split must renumber:
  - layer 1: `21→22` adds both pending columns
  - layer 2: `22→23` adds `boundAt`

## High-risk files (treat as redesign, not cherry-pick)
1. `PackageEventReceiver.kt`
   - goAsync + per-package Mutex + handleTrackedInstall + same-version branch.
   - No tests on main or branch.
   - #1199 also edits `handleExternalInstall`; the same-version transaction lacks #1199's signer refresh.
2. `InstalledAppUpdates.kt`
   - P and B share the same `copy()` blocks.
   - `confirmInstall` conflicts semantically with #1199's signer fallback.
   - `resolvePendingFromProvenEvent` duplicates `withSettledInstallIdentity` with different adoption rules.
3. `SyncInstalledAppsUseCase.kt`
   - Largest branch matrix; `syncVersion`'s `current` alias changes which object later lines use.
4. `InstalledBindingAdoption.kt`
   - New, zero tests; `boundAt` means "store asserted now", weaker than "bytes verified".
5. `InstalledAppsRepositoryImpl.kt`
   - Adoption/rebind receive a stale `app` snapshot; two paths can stamp `boundAt` in one check.
6. `InstallationManagerImpl.kt`
   - Row replacement; overlaps #1199's constructor and signer fallback; no tests.

## Must not copy blindly
- `PackageEventReceiver.kt`: branch lacks #1199's signer write.
- `InstalledAppUpdates.kt`: branch lacks `signingFingerprint ?: this.signingFingerprint`.
- `InstallationManagerImpl.kt`: branch has 4-arg constructor, no `packageMonitor`.
- `InstalledAppDao.kt` / `InstalledAppsRepositoryImpl.kt`: branch lacks `updateSigningFingerprint`.
- Test fakes: main has #1199 signer overrides and #1176 `onAppResumed`.
- `AppsViewModel.kt`: main added `appScope`; take only the two new lines.
- `schemas/22.json` and `23.json`: commit-sequence artifacts; regenerate for the 2-layer plan. Only `24.json` is portable for an all-at-once landing.

## Recommended 2 layers
### Layer 1: pending-proof, DB 21→22
- Schema: pending columns only.
- `SystemPackageInfo`, P parts of `InstalledAppUpdates`, DAO pending queries.
- `SyncInstalledAppsUseCase` pending proof only.
- `DefaultDownloadOrchestrator` without `boundAt`.
- `PackageEventReceiver` without `installedAfterBinding`.
- `AppsDownloadMirror`, `AppsViewModel`, `InstallationManagerImpl` pending fields only.
- P tests.

### Layer 2: binding-provenance, DB 22→23
- `boundAt` schema, DAO/identity writes.
- `InstalledBindingAdoption`, `InstalledReleaseBinding`, `UpdateVerdict`.
- B parts of `InstalledAppUpdates`, sync/receiver/orchestrator/details.
- B tests.

## Inseparable hunks
1. `InstalledAppUpdates.resolvePendingFromSystem` / `resolvePendingFromProvenEvent`: `lastUpdatedAt` and `boundAt` in one copy.
2. `DefaultDownloadOrchestrator.adoptUntrackedDownload`: one constructor writes P and B.
3. `InstallationManagerImpl.saveNewInstalledApp`: pending fields + boundAt + #1199 signer fallback.
4. Migration chain: P/B/P order must be renumbered and JSONs regenerated.
5. `SyncInstalledAppsUseCase.syncVersion`: B condition changes the object used by P-relevant lines.
6. `PackageEventReceiver.settlePendingFromEvent`: P settle calls a B-stamping function.
7. Shared fixtures/tests: split by test function, not file.

## Coverage gap
No tests on: `PackageEventReceiver`, `AutoUpdateWorker`, `InstallationManagerImpl.saveNewInstalledApp`, `ParkedInstallSettler.settleIfInstalled`, `adoptTagWhenProven`, `rebindProvenIdentity`, `identityContradicts`, or the new verdict flag.

## Port order
T1 schema atom → T2 domain rules → T3 adoption atom → T4 repo check → T5 sync → T6 orchestrator/UI → T7 receiver → T8 details → T9 tests.
