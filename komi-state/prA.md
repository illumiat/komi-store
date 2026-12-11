Part 1 of the #1171 transplant onto latest main, rebased cleanly instead of merging the stale branch.

Scope: pending install proof only, DB 21 to 22.

- Adds `pendingInstallStartedAt` and `pendingInstallVersionCode`.
- A parked APK only settles with a store hand-off plus proof: parked version code + install time, or digest.
- `Keep` never settles.
- Expected hand-offs keep the binding; unexpected external installs are handled in part 2.
- Preserves #1199 signing behavior, #1176 and #1177 mainline changes.

Verified: core:data 143 tests, core:domain 349 tests, migration test across 1..22 to 23, detekt, spotless, assembleDebug. Part 2 (binding) is stacked on this branch.