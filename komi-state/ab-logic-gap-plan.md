# A+B logic-gap repair plan

Status: planned, no code started. Both PRs are a stacked pair; apply A fixes first, then B.

## 1. Startup and recovery (A)

### Why it happened

`DatabaseProbe.Unreadable` was introduced to separate "cannot open" from "integrity failed", but the
conversion path was left throwing `DatabaseConversionBlockedException` before any backup. At the same
time the current-version fast path skips integrity checks, so a corrupt current DB proceeds to Room
and fails there.

### Sequence

```text
truncated/locked DB
-> probe fails (Unreadable)
-> DatabaseConversion throws before backup
-> DatabaseBootstrap.openBlocking throws
-> Koin AppDatabase single fails
-> every launch crashes; no .bak
```

For a current-version corrupt file:

```text
user_version == 26
-> fast path returns NoConversion
-> Room open fails
-> no recovery, no backup
```

### Result

Permanent startup failure. The user cannot enter the app, cannot reach recovery, and the file is not
copied even when bytes are readable.

### Fix

One state machine:

```text
DatabaseGateState
  Preparing
  Ready(AppDatabase)
  Recoverable(reason, backupPath?)
  Blocked(reason, backupPath?)
```

Policy:

```text
probe unreadable
  -> copy raw .db/-wal/-shm to backup if possible
  -> Recoverable(UNREADABLE, backupPath)
  -> never delete or recreate

Room open fails on current version
  -> run integrity_check once
  -> integrity failed -> backup + recreate(CORRUPT)
  -> still unreadable -> Recoverable(UNREADABLE)

backup fails
  -> Blocked(BACKUP_FAILED)
  -> live DB untouched

older version
  -> probe version only; backup + Room migration
```

`DatabaseConversion.convert` returns a result; it does not throw for expected recovery outcomes.
`DatabaseBootstrap` exposes `StateFlow<DatabaseGateState>`, a suspend `open()`, and retry. Koin does
not create `AppDatabase` before Ready. UI PR consumes the state; B/DB must not call
`openBlocking()` from the UI thread.

Tests:

```text
unreadable -> backup attempted, no delete, Recoverable
corrupt current -> backup + recreate, no crash
backup fail -> Blocked, live bytes intact
Room open failure -> recovery probe only
fast path current -> no full inventory; Room failure still recoverable
process restart -> retry reaches Ready after file becomes readable
```

## 2. Ownership and schema seam (A)

### Why

DB needed schema columns and a read projection field, but the ownership file still says DB must not
touch `model/installation/**`; the boundary doc claims a narrower fence API than the code.

### Fix

Declare the seam once:

```text
A owns: fence table, schema, migrations, update projection columns, UpdateFenceDao
B owns: decision, Store write order, snapshot revision, all update-state writes
A does not call verdict/gateway/store.
B does not write schema/migration/compat.
```

Update `session-ownership.md` and `update-fence-boundary.md` to name these exact files and the actual
DAO contract. No hidden ownership.

## 3. Snapshot and CAS (B)

### Why

`UpdateGateway` read revision after row load, settle, network and binding work. A writer landing in
that gap advanced the fence; the check then read the new revision and its stale evidence passed CAS.

### Fix

One read step before any evidence work:

```kotlin
data class UpdateSnapshot(
    val app: InstalledAppEntity,
    val revision: Long,
)
```

`UpdateStore.snapshot(packageName)` reads row+fence in one read transaction.

`UpdateStore.commit(snapshot, write)`:

```text
advance(snapshot.revision) first, in one immediateTransaction
  lost -> return Lost, write nothing
  won  -> write row fields
```

Gateway on Lost:

```text
re-read snapshot
re-run selection and verdict once
commit with the new snapshot revision
if lost again -> return stored outcome
```

No retry with the old selection. `Selection.Unmatched` never retries a clear.

### Result currently

A stale check can overwrite a newer result; CAS failure can clear a newer winner's flag.

### Tests

```text
revision advanced between row read and evidence -> commit loses
lost CAS writes nothing
retry re-selects from fresh snapshot
unmatched lost CAS leaves winner flag
depleted retries -> stored outcome
```

## 4. Every update-state write (B)

### Why

The fence was added to Store, but `updateAppVersion`, full-row `updateApp`, `saveInstalledApp`
REPLACE, install-event writes and failed-check `lastCheckedAt` still wrote directly or without the
fence.

### Fix

One writer intent, exhaustive:

```kotlin
sealed interface UpdateWrite {
    data class Known(...)
    data class Unverified(...)
    data class Unmatched(...)
    data class InstallEvent(...)
}
```

`UpdateStore` owns:

```text
updateAppVersion
updateApp
updateInstalledVersion
saveInstalledApp/REPLACE when row exists
clearInstallBinding
setSkippedReleaseTag
disabled-check clear
failed-check lastCheckedAt
parked-install settler
delete row + fence
```

`failed-check lastCheckedAt`: if CAS is lost, do not touch the winner; return stored outcome.
No blind DAO update.

Tests: one per path; row+fence atomicity; deleted row cannot be recreated by a late writer.

## 5. Pending lifecycle (B)

### Why

`confirmInstall` and `updatePendingStatus(true)` stopped writing `pendingInstallStartedAt`; the
timeout now requires it. The receiver and sync kept separate settlement trees, so a null value was
routed differently.

### Sequence

```text
Details installs 2.0 deferred
-> installed=2.0, pending=true, startedAt=null
-> user cancels installer
-> sync sees no 2.0; startedAt null so no stale clear
-> pendingFilePath exists so no-file branch misses
-> row permanently claims 2.0 installed and pending
```

### Fix

One domain function:

```kotlin
PendingSettlement.evaluate(
    app,
    systemInfo,
    now,
    pendingFilePath,
): PendingSettlement
```

Used by both `SyncInstalledAppsUseCase` and `PackageEventReceiver`.

Rules:

```text
pendingInstallStartedAt is preserved by confirm/updatePending(true)
legacy null -> effective start = pendingInstallStartedAt ?: installedAt ?: boundAt
never treat null as immediately stale
cancel/discard -> clear all pending identity in one transaction
park persist failure -> abort announcement and keep prior state
proven event -> adopt and clear pending identity
```

Tests:

```text
Details deferred + cancel -> clears pending, keeps real installed version
legacy null startedAt -> timeout uses fallback, not immediate clear
receiver and sync produce identical settlement
proven event clears identity once
failed park persist does not announce/clear
```

## 6. Proven identity and forced selection (B)

### Why

DB25 adopted release+asset+digest+publishedAt+boundAt in one write. B only wrote the digest and a tag,
so `boundAt` was never stamped and `installedAfterBinding` could not invalidate a foreign install.

Forced selection was implemented as an API but wired only in tests; UI wiring was removed from the
main PR, so production cannot reach it.

### Fix

```text
proven check -> UpdateStore.adoptBinding(snapshot, release, asset, now)
  write releaseId, assetId, digest, publishedAt, boundAt together
  advance fence once
```

Forced path:

```text
storedInstalledBinding only
canReadInstalledFile=false means no file read, no hash
UI wiring stays in UI PR; main PR owns API + tests and does not claim production reachability
```

Restore DB25 older-window guard before selection.

Tests: binding fields all written; foreign install invalidated; forced path performs zero file reads;
older generic window cannot regress stored release.

## 7. Quality normalization (A+B)

- A: one in-memory DB fixture; no duplicated backup/replace implementation; one conversion graph
  factory; fence contract exactly as documented.
- B: exhaustive `when` over `UpdateWrite`; one `storedOutcome` mapper; `VariantReport` not nullable
  flag; injected `KomiStoreLogger` with throwable; no dead operand; no copied fake repos.
- Every commit compiles; no intermediate broken tree.

## 8. Acceptance gates

```text
A DB:
  unreadable/corrupt/backup-fail/room-open-failure tests
  21/25 backfill 0/1/many + existing fence
  migration rollback
  schema contract
  full A gate

B Main:
  snapshot race, CAS loss, retry freshness
  every write path fence
  pending cancel/legacy/proven event
  forced no file read
  older window guard
  DB25 88 verdict tests
  full B gate

Combined:
  A then B rebase
  both branches green
  A has no verdict/gateway; B has no schema/migration/compat
```

No implementation starts until this plan is accepted.
