# Main PR draft

## Title

Refactor the update pipeline around canonical evidence and a single gateway

## Summary

This change replaces the scattered update-check inputs with one evidence model, one gateway, and an
auditable decision/write path. It also lands the DB26 schema and compatibility gate needed by that
path.

## What changed

- Canonical update value types and a typed `UpdateCheckOutcome`.
- `UpdateVerdict` takes one `UpdateVerdict.Evidence` input.
- All checks go through `UpdateGateway`; `UpdateStore` owns the revision CAS and its side effects.
- `updateStateRevision` fences writes; a stale writer re-reads and re-decides rather than overwriting.
- `Unknown` is produced for genuinely missing evidence and persisted in `updateMetadataJson` without
  clearing the previous update flag.
- Pending install handoff records `pendingInstallStartedAt` and `pendingInstallVersionCode`; system
  install time can settle a park that version fields cannot prove.
- External install events and sync now share the same binding/rebuild semantics.
- Per-app `detectAssetRebuildsInRelease` is honoured.
- DB26 adds direct `21 -> 26` and `25 -> 26` migrations plus one conversion entry:
  inspect -> plan -> backup -> Room migration / import+replace / recreate.
- Conversion is lazy and runs on IO; the Android eager warm-up is removed.

## Not included

- No UI/ViewModel/string/stability changes.
- No JS/source module.
- No same-version merge; the product has no such flow.
- No server changes.

## Verification

```text
spotlessCheck
compileKotlinJvm + compileAndroidMain
detekt
:core:domain:jvmTest
:core:data:jvmTest
:feature:apps:presentation:jvmTest
:feature:details:presentation:jvmTest
:androidApp:assembleDebug
:konsist-test:test
```

Device verification is still required for Android backup-root and startup behaviour.

## Known remaining risk

- `#29`: full-row writes can carry an old `updateStateRevision`; a DB-owned SQL/trigger fix is needed
  before declaring the fence absolute.
- `#37`: a UI consumer that resolves `AppDatabase` before the background warm-up can wait on the
  startup thread; UI should gate first composition on readiness.
- Android instrumentation for the conversion adapters is not present.
- Recovery outcome is logged only; no persisted notice yet.

## Review map

Keep the DB commits and the update-logic commits as separate review groups. The final branch should
be rebuilt as:

```text
DB PR
  └── Main PR (this change)
        ├── UI PR
        └── JS PR
```

Do not submit the current mixed implementation branch as a single review unit.
