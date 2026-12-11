# B normalization plan

Status: planned, not started. Apply to both `db/pr` and `pr/main-update`; both merge together.

## 1. Acceptance gates

A B change is accepted only when all of these are true:

```text
1. Revision is read before or with the row snapshot, never after evidence work.
2. A lost CAS never retries the stale selection and never clears a newer winner.
3. Forced selection never reads/hashes the installed APK.
4. Every update-state write advances the fence through one Store path.
5. Older generic windows cannot regress the stored release.
6. Delete removes the row and fence atomically.
7. DB PR has no update decision logic; Main PR has no schema/migration/compat changes.
8. Both branches pass the combined gate.
9. Every commit compiles on its own; no broken intermediate tree.
```

## 2. Verification matrix

### DB PR

| Check | Fixture | Expected |
|---|---|---|
| 21 -> 26 | DB21 empty fence | fence exists, revision 0, no old column |
| 25 -> 26 backfill | 0 / 1 / many rows, zero revision, existing fence row | fence seeded correctly; installed rows preserved; old column gone |
| migration failure | failing migration | rollback leaves DB intact |
| fence CAS | ensure/revision/advance/delete | one winner; full-row save does not move revision |
| schema contract | 26.json vs Room | exact columns/indexes; fence optional |
| rebuild safety | index/trigger fixture | rebuild preserves or explicitly rejects non-Room objects |

### Main PR

| Check | How | Expected |
|---|---|---|
| revision-before-snapshot | fake store advances fence between row load and evidence | check loses, no overwrite |
| CAS loss on `Clear` | concurrent writer advances before commit | no clear, return refreshed stored outcome |
| stale retry | CAS fails then retry | retry re-reads row/evidence; old selection not reused |
| forced no file read | forced check with unreadable file | no hash/read; stored binding only |
| install write fence | `updateAppVersion` / full-row `updateApp` / receiver | fence advances; concurrent check loses |
| delete atomicity | delete row + fence | both gone; in-flight check cannot resurrect fence |
| old window guard | older generic window after newer stored release | stored release kept |
| parity | 15 DB25 cases | all pass, 88 total |
| shared fake | domain/data tests | one in-memory builder, one fake repo per module |

## 3. Fix order

### Phase 1: DB seam first

1. Freeze the fence API to the documented contract:
   - `revisionOf` returns `0` for absent, no `ensure` call at read sites.
   - single `advance` CAS; install-event bump gets a named `advanceForInstall` or a typed intent,
     documented in the boundary file.
   - `delete` included in the contract.
2. Remove `updateStateRevision` from the 25 schema exports and backfill tests for 0/1/many rows.
3. Make migration rebuild explicit about indexes/triggers: assert none exist, or replay them.
4. Replace ad-hoc test builders with `DatabaseTestFixtures.inMemoryDatabase()`.
5. Rename `COLUMN_NAME` constants after `PRAGMA table_info` columns.

### Phase 2: Main snapshot and write path

1. Introduce one read snapshot:
   `UpdateSnapshot(app, revision)` loaded before any network/binding work.
2. Pass the snapshot's revision into `UpdateStore`; remove late `revisionOf` reads.
3. Seal write intents:
   `Known`, `Unverified`, `Unmatched`, `InstallEvent`.
   Store owns fence advance and row write in one transaction.
4. On CAS loss: return refreshed outcome; never retry stale `Selection.Clear`.
5. Move install-completion and full-row update paths onto the same Store helper.
6. Make delete row + fence one transaction.
7. Restore the older-window guard before selection.

### Phase 3: Forced selection

1. Forced path uses `storedInstalledBinding` only; `canReadInstalledFile=false` means no read call.
2. Remove forced UI wiring from Main PR; keep repository/domain API and tests.
3. Put `DetailsViewModel` / `feature/details/CLAUDE.md` in UI PR.

### Phase 4: Style normalization

1. Replace `Boolean?` flags with explicit sealed/enum states.
2. Remove dead `timestampWouldReport || distinctTagPublishedLater` operand.
3. Use injected logger with throwable, not `${e.message}`.
4. One fake repository per test module; no per-test copied stubs.
5. Return typed outcomes instead of `recorded: Boolean`.
6. Squash/reorder commits so every tree compiles.

## 4. Four-quality mapping

- Elegance: `UpdateSnapshot`, sealed `UpdateWrite`, one CAS helper.
- Tidiness: no dead operands, no duplicated fakes, no stale doc seam.
- Manageability: DB owns durable fence; Main owns decision/timing; all writes one path.
- Readability: revision in the snapshot name, explicit CAS loss result, no nullable-as-flag.

## 5. Rejection rules

Do not ship if:

```text
- revision is read after evidence
- a CAS loss retries the old selection
- forced path still resolves the installed file
- a write path bypasses Store
- DB PR changes verdict/gateway or Main PR changes schema/migration
- only one branch is green
```

## 6. Execution sequence

```text
1. DB Phase 1 + tests, commit on db/pr
2. Rebase pr/main-update
3. Main Phase 2/3 + tests, commit
4. Style Phase 4
5. Combined gate
6. Re-run double-axis review
7. OCR only after the review is clean
```
