Stacked on #1212 binding (DB 23). Rebased from the old #1190 branch and renumbered to 23→24.

- Adds updateStateRevision, sets expectedRevision+1 with a WHERE revision = expected CAS.
- Stale checks update 0 rows and leave the newer result.
- Migration 23→24 only; 24.json regenerated. 22/23 schemas untouched.
- Preserves #1212 binding and #1199 signing behavior.
- Tests: accept/increment, stale reject, migration 1..23→24.