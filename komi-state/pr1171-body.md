## What this changes

Two coupled install-identity layers:

- **Pending install proof** — a parked APK is an intent, not an install. Settlement now requires a store hand-off plus proof (parked version code + install time, or digest).
- **Binding provenance** — the DB identity is a store-authored claim and the anchor for the update verdict. External installs invalidate it; expected hand-offs keep it.

## Current scope

- 32 files, +3834/-134.
- DB 21→22→23→24:
  - 21→22: `pendingInstallStartedAt`
  - 22→23: `boundAt`
  - 23→24: `pendingInstallVersionCode`
- Migrations and exported schemas 22/23/24 included.
- Signature baseline is **not** here: #1181 was closed and superseded by merged #1199.
- Revision CAS is **not** here: it is stacked in #1190.

## Key invariants

1. A park without a store hand-off never settles.
2. `Keep` means "not proven" and never settles.
3. A pending row never holds an installed version.
4. Expected hand-offs (system, Shizuku, third-party installer) keep the binding.
5. An unexpected external install unbinds, clears the stale update flag, then re-checks.
6. `boundAt == NULL` on a legacy row keeps the binding.
7. A store install or a proven digest may rebind; version-code equality alone may not.

## Status

- All checks green (Build/Test, Spotless/detekt, Android Lint, CodeQL, Compose stability).
- Blocked only by `REVIEW_REQUIRED`.
- Branch is based on an older main (`8a2c7c542`); a new-baseline transplant is being prepared. Until then, do not merge purely because GitHub says `MERGEABLE`.

## Merge order

1. #1171 (this PR)
2. #1190 revision CAS, retargeted to main
3. #1183 → #1184 diagnostics
4. #1179 → #1185 → #1189 Details stack
5. #1186 mirror official option
6. #1192 library resume sync (after #1190)

## Known gaps

- Pending and binding are not split further; the commits are interleaved.
- Legacy pending rows with a park file but no hand-off marker are left for the user to dismiss.
- No receiver instrumentation tests; receiver behavior is device-verified.
- `pendingInstallReleasePublishedAt` may stay null for adopted parks.
