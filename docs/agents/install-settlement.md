# Install settlement: pure two-phase kernel, low coupling, and single coordinator port

Local install verification lives in a pure domain kernel (`zed.rainxch.core.domain.settlement`)
backed by a single IO coordinator (`zed.rainxch.core.data.settlement.InstallSettlementCoordinator`),
strictly decoupled from the 50-field `InstalledApp` row projection and from the remote update
verdict pipeline (`zed.rainxch.core.domain.update`). Read this contract before changing pending
install settlement, external install unbinding, parked APK cleanup, or self-update reconciliation.

## Three-tier governance: physical invariants vs evolvable forms

### Class A: immutable physical and structural invariants

Konsist (`InstallSettlementCouplingRulesTest`) and unit tests enforce these invariants:

1. **Pure settlement kernel (`core.domain.settlement`)**:
   - Except for `*Port.kt` interfaces, files in `zed.rainxch.core.domain.settlement` import zero
     IO, network, database, DI, Android, or coroutine frameworks, declare zero `suspend` functions,
     and never read wall-clock APIs (`System.currentTimeMillis`, `Clock.System.now`).
   - `core.domain.settlement` never imports `InstalledApp`, `InstalledAppEntity`, or any symbol in
     `zed.rainxch.core.domain.update.*`.
   - Unidirectional DAG inside `core.domain.settlement`:
     `SettlementModels.kt (L0) -> InstallSettlementJudge.kt (L1) -> InstallSettlementPort.kt (L2)`.
2. **Physical parked-file sovereignty & proven digest preservation**:
   - When an on-disk parked APK exists and is readable, its SHA-256 is the sole physical target
     truth. A stale `pendingInstallAssetDigest` from an earlier release snapshot never short-circuits
     or overrides a matching `installedApkSha256 == parkedFileSha256` proof.
   - When `Landed(provenDigest)` commits, `provenDigest` takes precedence over stale metadata
     `pendingInstallAssetDigest`, and a stale `latestAssetDigest` on the same release with
     `settledAssetId >= latestAssetId` is aligned before projecting `isUpdateAvailable`.
   - When `SupersededByExternal(observedInstalledDigest)` unbinds a row into `LocalDigestOnly`,
     it atomically clears cloud binding IDs and pending install identity in the same transaction
     while preserving `observedInstalledDigest` for zero-IO digest matching on the next check.
3. **Orphan file isolation & out-of-lock byte probing**:
   - When `!isPendingInstall && !hasPendingIdentity`, a retained `pendingInstallFilePath` from a
     prior `ParkedFileDisposal.Survived` retry only invokes out-of-lock `ParkedFileCleanup` and
     never re-enters `InstallSettlementJudge`.
   - Byte probing (`File.length()` O(1) pre-filter + streaming SHA-256 + post-hash drift check)
     always executes outside SQLite `immediateTransaction` write locks; row mutations commit
     exclusively through `UpdateStore.rewriteRow`.
4. **Separation of post-install cloud snapshot projection**:
   - `PostInstallSnapshotProjection.kt` never imports `core.domain.settlement`.
   - `InstalledAppUpdates.kt` stays slim (`<= 320` lines) and never accumulates bespoke IO or
     multi-step pending settlement heuristics.
5. **Single reconciliation entry point**:
   - Application startup (`GithubStoreApp`), broadcast receivers (`PackageEventReceiver`), sync
     (`SyncInstalledAppsUseCase`), window checks (`InstalledAppsWindowCheckRunner`), orchestrator
     reconciliation (`DefaultDownloadOrchestrator`), and ViewModels delegate reconciliation through
     `InstallSettlementPort` instead of re-implementing APK hashing or pending-install decisions.

### Class B: evolvable engineering forms

- Extending `SettlementModels` with additional strongly typed local observation fields (for example
  multi-APK split bundle hashes or signature transparency proofs) or adding new `ProbeReason` /
  `AbandonReason` variants.
- Splitting helper functions inside `InstallSettlementJudge` or `InstallSettlementCoordinator`
  within the same DAG rank as new platform installation mechanisms appear.
- Adjusting the default pending handoff timeout (`DEFAULT_PENDING_INSTALL_TIMEOUT_MS`).

### Class C: anti-slop triggers (fix at the source, never patch downstream)

- Importing `InstalledApp` or `UpdateArbiter` into `core.domain.settlement` to peek at cloud state.
- Adding caller-origin flags (`fromSelfUpdate`, `fromBroadcast`) to `InstallSettlementJudge`.
- Writing a stale UI-cached `sourceAsset.digest` over an orchestrator-refetched `(releaseId,
  assetId, assetDigest)` triple and then adding downstream workarounds to ignore it.
- Running disk SHA-256 hashing inside a Room `immediateTransaction` write lock.
