# UI: consume recovery notice, show unknown check state, and record forced selection

## Why this PR exists

The DB and Main PRs already provide the APIs for recovery notices, unknown check results, and forced selection recording. This PR wires them into the UI so users can actually see and benefit from them.

## Fork stack

This is the UI layer of the update-evidence stack in our fork. It replaces upstream PR #1295, which stays untouched. The branch base is the fork Main PR #4.

## Base

Stacked on #4 (`stack/update-evidence-main`). Do not merge before #4, which is stacked on DB PR #3.

## What this PR changes

### 1. Recovery notification

When a database conversion or recovery occurs, the user now sees a one-time dialog with:

- The source schema version
- The backup file path
- Whether the database was recreated (data may be lost)
- Which tables were dropped (for salvage-from-newer)

Files: `MainState`, `MainAction`, `MainViewModel`, `Main.kt`, `SharedModules`, new `DatabaseRecoveryDialog`.

### 2. Unknown check state display

When the update check cannot prove whether an app is up to date (missing evidence such as version, timestamp, or digest), the UI now shows "Check incomplete" instead of silently treating it as up to date.

- Library rows show the unknown state with a plain tone (not an update badge)
- Details header shows an Unknown status icon
- The update count badge is unchanged
- Unknown never produces an Update button

Files: `AppItem`, `AppItemMapper`, `AppsViewModel`, `LibraryAppRow`, `HeaderStatus`, `AppHeader`, `Header`, `RawDetailsState`, `DetailsState`, `RawDetailsStateMapper`, `DetailsViewModel`.

### 3. Forced selection recording

When the user selects a specific release and asset in Details, the selected pair is now recorded via `recordRefreshedRelease`. This ensures the library reflects the user's explicit choice, not a generic window resolution.

Covered paths: `SelectRelease`, `SelectDownloadAsset`, `SelectReleaseCategory`, `OnSelectInstalledApp`.

Files: `DetailsViewModel`.

### 4. String resources

13 new keys for recovery dialog and unknown state display. Only default English is included; locale files fall back to English.

### 5. Tests

- `UpdateCheckIncompleteTest`: 4 cases for the library unknown-state predicate
- `HeaderStatusTest`: 7 cases for the details header status priority

### 6. Stability baselines

Updated for `AppHeader` signature change (added `updateCheckIncomplete: Boolean` parameter) and new `DatabaseRecoveryDialog` composable.

## Review map

| Area | Files |
|---|---|
| Recovery notification | `MainState`, `MainAction`, `MainViewModel`, `Main.kt`, `SharedModules`, `DatabaseRecoveryDialog` |
| Unknown display (library) | `AppItem`, `AppItemMapper`, `AppsViewModel`, `LibraryAppRow` |
| Unknown display (details) | `HeaderStatus`, `AppHeader`, `Header`, `RawDetailsState`, `DetailsState`, `RawDetailsStateMapper`, `DetailsViewModel` |
| Forced selection | `DetailsViewModel` |
| Strings | `strings.xml` |
| Tests | `UpdateCheckIncompleteTest`, `HeaderStatusTest`, `LatestSelectionWriterTest` |
| Stability | `composeApp.stability`, `presentation.stability` (apps, details) |

## Tests

Run on `988e48599` after rebasing onto Main `fee0a2f77`:

```text
spotlessCheck
compileKotlinJvm
compileAndroidMain
:androidApp:compileDebugKotlin
jvmTest
detekt
:konsist-test:test
:androidApp:assembleDebug
lintDebug
lintAndroidMain
stabilityCheck
```

All green. 14 new test cases (4 apps + 10 details), all passing.

Local gates are green on `988e48599`, including Android lint and Compose stability.

## Stack follow-up and device verification

This branch is rebased onto Main `fee0a2f77`, which fixes a stale update label left after a rolling test build installed and also compares build identity when a rolling tag is settled. The exact settle path and the changed-digest counterexample have red/green regression tests in the Main PR.

Verified on tablet SM-X730:

```text
installed APK sha256   5132c5d7d26a433c544eca6b4429bb08f1200e18ab77f8af1c5dd0ac1ec16254
rebuilt 20261201a      hash matches
library                Up to date, no update label
self update flag       0
available updates      0
database               user_version 26, integrity_check ok
```

## Not in this PR

- Non-blocking startup gate (Preparing/Blocked pages): UI-2
- JS source adapters: JS PR
- DB schema or migration changes: DB PR #3
- Update verdict or store logic: Main PR #4
- Batch outcome API for library rows (N+1 query accepted)
- ViewModel-level tests for forced selection (requires coroutines-test dependency)

## Supersedes

None. This is new UI wiring on top of the existing stack.





