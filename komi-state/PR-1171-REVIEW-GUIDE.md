# Review guide — install identity chain (#1171 + #1181)

Status: frozen. No new commits in this stack until the merge decision.

**Split decision (explicit):** this PR is intentionally not split further. A pending/binding/signature stack was attempted; the commits are interleaved across the same shared files and schema, so a clean rewrite would require hand-porting the state machine and renumbering migrations, with a high risk of behavior drift. The cost and regression risk of that rewrite outweigh the review benefit at this stage. This guide is the mitigation; the stack is frozen until merge, and no new feature work goes into it.
Base PR: #1171 `split/1149-same-version` @ `2d6434410`.
Stacked: #1181 `fix/signing-baseline` (base `stack/1171-pending-binding`).
Independent: #1179 details update CTA.

## 1. Scope

#1171 covers two coupled layers:

- **Pending install lifecycle** — a park is an intent; only proof of a landed build may settle it.
- **Binding provenance** — the DB identity is a store-authored claim and the anchor for the update verdict.

#1181 covers the signing baseline:

- an external install refreshes the stored signature;
- Android falls back to the live installed package signature when the DB value is missing;
- unknown stays silent; only a known mismatch warns.

Out of scope: detail CTA (#1179), UI redesign, issue experience.

## 2. Invariants

### Pending

1. A park without a store hand-off is not an install.
2. The hand-off marker is `pendingInstallStartedAt`; `hasPendingIdentity` alone is not enough.
3. Settlement requires the parked `pendingInstallVersionCode` to match the observed versionCode and an install after the hand-off; same-version test builds rely on the digest settler.
4. `PendingInstallResolution.Keep` means "not proven" and must never settle.
5. Expected hand-offs (system, Shizuku/Dhizuku, third-party installer) keep the binding.
6. An install with no hand-off is unexpected: unbind, clear the stale `isUpdateAvailable`, re-check.
7. A failed/cancelled park must not be announced as `AwaitingInstall`.

### Binding

1. `boundAt` is when the store last authored the binding; it is not `lastUpdatedAt`.
2. `boundAt == NULL` is a legacy row: keep the binding.
3. `clearInstallBinding` clears the whole installed identity, asset name/url, publishedAt and `boundAt`.
4. Rebinding requires a store install or an exact installed-APK digest match; never versionCode alone.
5. A binding is an identity anchor: if the bound asset is the matched asset, it is not an update even when the version string looks higher.
6. Binding must not suppress a genuinely newer release; version comparison is only the fallback without a binding.

### Signing (#1181)

1. Known mismatch → warn.
2. Missing/unknown on either side → silent.
3. Unbinding does not delete the signature baseline; external installs refresh it.

## 3. Recommended reading order

| Order | Files | Why |
|---|---|---|
| 1 | `InstalledAppEntity`, `InstalledApp`, mappers, migrations, `AppDatabase`, exported schemas | Schema and state fields first |
| 2 | `InstalledAppUpdates` | pending state machine and binding helpers |
| 3 | `InstalledAppDao`, `InstalledAppsRepository`/Impl | atomic writes and clearing |
| 4 | `DefaultDownloadOrchestrator` | park, hand-off, adoption, fail-closed |
| 5 | `SyncInstalledAppsUseCase` | pending proof, external install, unbind |
| 6 | `PackageEventReceiver` | broadcast lifetime, Keep, serialization, signature refresh |
| 7 | `InstalledBindingAdoption`, `InstalledReleaseBinding`, `UpdateVerdict` | binding writes and verdict precedence |
| 8 | `InstallationManagerImpl`, `SharedModule` | fresh install and live signature fallback |
| 9 | tests | then re-read the invariants above |

## 4. Diff hotspots

- `PackageEventReceiver.goAsync` + per-package lock stripes: process lifetime and event ordering.
- `handleTrackedInstall`: `Keep` must not settle.
- `SyncInstalledAppsUseCase.syncVersion`: clear the local snapshot after unbinding, or the old identity is written back.
- `DefaultDownloadOrchestrator.parkForUser`: DB write must succeed before notify/AwaitingInstall.
- `MIGRATION_21_22` / `22_23` / `23_24`: column defaults and exported schema must match.
- `UpdateVerdict`: binding identity vs version ordering; do not suppress a real newer release.
- `InstallationManagerImpl.checkSigningFingerprint`: live fallback only when the DB baseline is missing.

## 5. Evidence

- `spotlessApply`, `detekt`
- `:core:data:jvmTest`, `:core:domain:jvmTest`
- `:androidApp:assembleDebug`, `:androidApp:assembleRelease`
- Device: Kazumi 2.3.9 → 2.4.0 via InstallerX; settled to 2.4.0, no repeated update prompt.
- Device: Komi Store prerelease detail showed the update CTA immediately (fix now in #1179).

## 6. Known gaps

- The three-layer split was not completed; pending and binding still share files.
- Legacy pending rows with a park file but no hand-off marker are left for the user to dismiss; no automatic deletion.
- No receiver instrumentation test; the receiver was verified on device, not in CI.
- `pendingInstallReleasePublishedAt` may stay null for adopted parks because `OrchestratedDownload` does not carry the release timestamp.

## 7. Merge order

1. #1171 → main.
2. Retarget #1181 to main, merge.
3. #1179 independently.
4. No new feature commits in this stack until then.

## 8. Reviewer checklist

- [ ] Can a park settle without a hand-off or proof?
- [ ] Can an expected third-party/system hand-off lose its binding?
- [ ] Can an unexpected external install keep a stale identity or update flag?
- [ ] Does every `boundAt` write correspond to a store-authored install or a proven rebind?
- [ ] Does any path still write `installedVersion` while `isPendingInstall` is true?
- [ ] Are schema defaults and exported JSONs consistent with the migrations?
- [ ] Does the version test still pass when a genuinely newer stable release exists?
