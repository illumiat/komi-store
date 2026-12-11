Stacked on the #1171 base (`stack/1171-pending-binding`, DB 24).

Replaces the lastCheckedAt CAS from #1187 with a real data-version CAS:

- DB 24→25: `updateStateRevision INTEGER NOT NULL DEFAULT 0`
- `updateVersionInfo` writes `updateStateRevision = expected + 1` only where the stored revision still equals the checked snapshot.
- Old/stale checks update 0 rows and leave the newer result untouched.
- A successful detail refresh advances the revision; the library receives the new flag through the existing Room flow.
- Focused tests: current revision accepted/incremented, stale revision rejected with no changes, migration default 0.

Review guide: this PR is only the revision layer; pending/binding is the base PR. When #1171 is merged, retarget this PR to main and the base diff disappears.