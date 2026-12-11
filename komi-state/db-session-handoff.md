# DB session handoff

Generated: 2026-11-29 05:33 Asia/Shanghai

## Identity

- Worktree: `<workspace-root>/worktrees\komi-update-refactor`
- Branch: `refactor/update-evidence-v2`
- HEAD: `4c4056c328c9b526d7fb3bf8b1bede585a0deb48`
- Session role: DB-scoped fixes only
- Ownership file: `docs/design/session-ownership.md`

DB files changed:

- `core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/compat/**`
- `core/data/src/jvmMain/kotlin/zed/rainxch/core/data/local/db/compat/**`
- `core/data/src/jvmMain/kotlin/zed/rainxch/core/data/local/db/initDatabase.kt`
- DB compat tests
- `core/data/detekt-baseline.xml` (stale DB/receiver baseline cleanup)

No main update logic, UI, or JS was modified in this session.

## Completed in this session

| Commit | Change | Verification |
|---|---|---|
| `d6664b56c` | Older DBs go to Room before required-contract checks, so a valid DB17/DB21 is not recreated and deleted | Planner tests, full gate |
| `c9cd61003` | `replace()` keeps the live DB until the source is proven movable; rollback via `.previous` | Replace success/missing-source tests |
| `b1d0081bc` | Unreadable DB is `Unreadable`, not `CORRUPT`; conversion blocks without backup/delete/Room open | Inspector, planner, conversion tests |
| `cb848aefe` | JVM inspector opens the database read-only via `SQLITE_OPEN_READONLY` | Compat tests, full gate |
| `4c4056c32` | Removed two stale `onPackageInstalled` detekt baselines after the receiver split | `:core:data:detekt` |

Earlier DB convergence fixes already in history:

- `10a628408`: version-zero non-empty DB is recreated, not sent to Room
- `ce1f228d5`: backup directory reuse and sidecar name sharing
- `c00e2d83f`: table copy transaction and shared column reads
- `133c786b3`: copied/skipped tables surfaced in conversion result

## Current behavior

```text
DB file missing              -> NoConversion, Room creates it
Current schema               -> NoConversion
Older schema                 -> backup, Room migration
Newer compatible schema      -> backup, copy shared tables, replace
Newer incompatible schema    -> backup, delete, fresh DB
Backup failure               -> Blocked, live DB untouched
Inspection/open failure      -> Blocked(UNREADABLE_DATABASE), live DB untouched
Integrity check failure      -> Recreate(CORRUPT), backup first
```

## Tests

Latest gate on this HEAD:

```text
spotlessCheck                              BUILD SUCCESSFUL
compileKotlinJvm + compileAndroidMain      BUILD SUCCESSFUL
detekt                                     BUILD SUCCESSFUL
:core:domain:jvmTest                       BUILD SUCCESSFUL
:core:data:jvmTest                         BUILD SUCCESSFUL
:feature:apps:presentation:jvmTest         BUILD SUCCESSFUL
:feature:details:presentation:jvmTest      BUILD SUCCESSFUL
:androidApp:assembleDebug                  BUILD SUCCESSFUL
:konsist-test:test                         BUILD SUCCESSFUL
```

OCR verification report:

`<workspace-root>/komi-state\ocr-verification-report.md`

Counts: 61 comments, 50 still present at the reviewed tree, 7 already fixed, 2 stale-line, 1 false positive, 1 unverifiable.

## Still open

### DB-owned

- `#37`: Android UI thread can wait on `DatabaseBootstrap.openBlocking()` if a UI consumer resolves `AppDatabase` before the background warm-up. Needs a readiness gate or async provider design; do not move `runBlocking` blindly.
- Backup retention/pruning is not implemented.
- Recovery outcome is logged only; no persisted or user-visible recovery notice.
- Android backup-root fallback and Android SQLite adapter are compile-verified, not instrumentation-tested.

### Main-session owned

- `#29`: full-row writes bypass the revision fence.
- `#48`: single-instance listener gap.
- Final PR split and PR body.
- Remaining UI/JS work.

## Important history note

`2f4a09568` (`refactor(update): remove redundant revision and dead install helper`) was created by another session and is the parent of the current DB fixes. It was not authored by this DB session. Review it in the main session before final PR assembly.

## Merge warning

The current branch is still a mixed implementation branch. Do not submit it as the final PR until the DB commits are separated from main-logic commits and the DB PR is reviewed with the shared ownership file.
