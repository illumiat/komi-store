## DO NOT MERGE YET

This is a **stacked draft** for review visibility. It is intentionally based on the integration branch and currently includes prerequisite PRs. It must not be merged before the prerequisites land.

## What is in here

### 1. Detail first paint / performance
- header painted before sections;
- latest release short read;
- asset area skeleton and unified skeleton;
- latest read after header with timeout;
- sections written independently as they arrive.

Depends on:
- #1217 detail theme toggle
- #1218 detail deferred sections

### 2. Detail refresh -> Library sync
- detail refresh persists the exact selected release/asset;
- same-tag guard when no installed identity;
- unified checkAgainstWindow / InstalledAppUpdateWrites writer;
- distinct unknown/timestamp tags ordered by publish time;
- Library re-reads rows when returning from Details.

Depends on:
- #1211 pending install DB
- #1212 boundAt DB
- #1213 revision CAS / DB24

### 3. In-release asset rebuild detection
- DB 24 -> 25 per-app detectAssetRebuildsInRelease (default ON);
- same release + newer asset id + different bytes reports a rebuild even with equal publishedAt;
- same tag filename version is only a tertiary ordering hint;
- advanced per-app toggle.

Depends on:
- #1241 same-release asset rebuild fix
- the sync stack above

## Why this PR is dirty

GitHub requires the PR base branch to exist in the target repository. The prerequisite heads (#1217, #1218, #1213, ...) live on illumiat/komi-store, so a clean upstream stack cannot be created yet. This draft therefore carries the prerequisite commits.

## Merge plan

1. Merge prerequisites in order (#1211 -> #1212 -> #1213, #1215 -> #1216, #1217, #1218, #1223, #1241).
2. Rebase this branch onto main:
   git rebase --onto main <old-base> <branch>.
3. Resolve conflicts, mainly:
   - DetailsViewModel.kt
   - Header.kt
   - SmartInstallButton.kt
   - DB migration numbering if main changes.
4. Split into clean PRs:
   - detail performance
   - update sync
   - DB25 per-app toggle
5. Only then request review.

## Tests run on the integration tree

`	ext
core:domain  374
core:data    157
feature:apps  20
spotless / detekt / assembleDebug
`

Latest upstream main overlay (19eb74474) currently fails to compile in core/presentation because the reviews merge overlaps; that is part of the deferred conflict work.