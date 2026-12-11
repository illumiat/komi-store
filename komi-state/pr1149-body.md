## What this fixes

Two user-visible failures share one root cause: the installed identity and the installed tag can diverge.

1. **A same-tag re-release was invisible.** Rolling tags (nightly/test builds) reuse one tag. A republished build keeps the same tag, versionCode and versionName, so every comparison said “no change”.
2. **A same-version install lost its identity.** The pending identity was erased before settlement; every detector compared versionCode/versionName, so a rebuilt package looked untouched. The tag was later rewritten while the old identity stayed, and the timestamp rule reported `a → a`.

## Design

- The binding carries `installedReleasePublishedAt` / `pendingInstallReleasePublishedAt`, written at install time and adopted when the park settles.
- The verdict prefers the freshly fetched window, falls back to the stored timestamp, and backfills a window hit.
- A same-tag release is an update only when its bytes differ **and** its timestamp is later (`sameTagRebuild`), decided before the version-name guard.
- Hashing is a last resort: only when the timestamp moved and no digest is recorded. No hashing on ordinary checks.
- A pending install is settled by the package broadcast, or by `PackageManager.lastUpdateTime` moving past `pendingInstallStartedAt` — this works for first-party, Shizuku, Dhizuku and third-party installer paths, which all report a different installer package.
- A same-version install that did not come through a park is external: the binding is dropped (#998), never re-verified.
- A park that never reaches the system is dropped after 24h without touching the installed identity.

## Invariants

- The tag and the four identity fields are written by **one** SQL statement.
- Tag adoption refuses a contradicting identity (digest, or asset id when the digest is absent).
- Binding drops are installer-agnostic (`lastUpdateTime > lastUpdatedAt`), never based on `installingPackageName`.
- Stored timestamps only count while they parse.

## Behaviour

| Case | Result |
|---|---|
| Release deleted upstream | stored timestamp is the baseline |
| Release rotated out of the window | stored timestamp is the baseline |
| Same tag, same bytes | no update |
| Same tag, different bytes, later publish | update |
| Same tag, different bytes, no/older publish | no update |
| Different tag, cross-version stable | version comparison only (no timestamp backport) |
| Timestamp unparsable | ignored |
| Same-version install through this app | parked identity written back, no false update |
| Same-version install by another installer | binding dropped, tag/version rules decide |

## Schema

- `20 → 21`: `installedReleasePublishedAt`, `pendingInstallReleasePublishedAt`
- `21 → 22`: `pendingInstallStartedAt`

Both migrations are plain `ALTER TABLE ... DEFAULT NULL`; the two generated Room schema JSONs account for most of the diff size.

## Verification

- `:core:domain:jvmTest`, `:core:data:jvmTest`, `detekt`, `konsist-test`, `spotless`, `:composeApp:compileDebugKotlinAndroid`: green.
- Test build: `testbuild-all-prs-20261021d` (signed, sha256 `7190f28c…`) on the fork, all 13 open PRs on top of `origin/main` `9b8f899fba`.
- Device checks pending (both devices offline): v22 migration, self-update identity write-back, external same-version drop.

## Known limitations

- `lastUpdateTime` proves *an* install happened after the park; a foreign replacement within that window is possible but self-corrects on the next check.
- Pending digest is supplied by #1137; without it, a settlement can cost one self-attestation hash before the digest is rebound.
- The 24h abandonment window is deliberately conservative; a user who leaves a park longer will simply re-park.

## Related

- #1137 supplies the parked digest; #1132 supplies the adoption/tag rules. Merge order only affects the pending-digest source and the adoption call shape.