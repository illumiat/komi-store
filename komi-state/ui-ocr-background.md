# UI PR #1295 Background

## Scope

Wire recovery notice, unknown check state, and forced selection into the UI.

- Recovery notification: consume DatabaseRecoverySource.notice in MainViewModel, show one-time DatabaseRecoveryDialog
- Unknown display: show "Check incomplete" in library rows and details header when UpdateCheckResult.availability is Unknown
- Forced selection: recordRefreshedRelease when user selects release+asset in Details

## Key contracts

- UpdateCheckResult is NOT passed into Compose (Boolean + ImmutableList<enum> projections only, for stability)
- Unknown never produces an Update button or changes update count badge
- recordRefreshedRelease uses stored binding only, zero APK reads
- Recovery notice is consumed once (consumeRecoveryNotice)
- setUpdateCheckEnabled does NOT clear metadata, so UI must gate on updateCheckEnabled

## Out of scope

- Non-blocking startup gate (UI-2)
- JS adapters
- Batch outcome API (N+1 query accepted)
- ViewModel-level tests (requires coroutines-test dependency)
