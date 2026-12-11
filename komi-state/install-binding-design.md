# Install binding / pending adoption — design contract

This is the intended behaviour. Review code against this contract, not against generic assumptions.

## Two chains

### A. Pending install adoption

A download may be parked for the user, handed to an installer, or installed by the store. The pending row is an intent, not proof.

- A park that the user has not handed to an installer is **not** an install. It must not settle from an unrelated package event.
- The store hand-off marker is `pendingInstallStartedAt`, written when the APK is actually handed to an installer (system, Shizuku/Dhizuku, third-party installer app).
- Expected installs are all store-initiated hand-offs, including third-party and system installers. They keep the binding.
- Proof that the parked build landed, strongest first:
  1. installed APK digest == `pendingInstallAssetDigest`;
  2. system `lastUpdateTime >= pendingInstallStartedAt` **and** the observed versionCode equals the parked build's versionCode.
- If neither proof holds, settle **only** the observed system version/name/code. Do not copy the parked tag/asset/digest into the installed identity.
- `PendingInstallResolution.Reached` is proof. `Keep` means the parked target is not proven; `Keep` must not settle parked identity.
- A failed or cancelled hand-off must clear `pendingInstallStartedAt`/pending identity so a later unrelated install cannot settle it.
- Migrated pending rows cannot be assumed to have a hand-off time; NULL means "not handed off", not "expired".

### B. DB binding / update verdict

A binding is both:

1. **Provenance** — the store wrote/verified the installed identity. Only store-initiated installs or a store-side digest proof can establish it.
2. **Identity anchor** — while intact, the update verdict compares the candidate release with the bound releaseId/assetId/digest/publishedAt, not with the installed version string.

Rules:

- `boundAt` is when the store last authored the binding. It is **not** `lastUpdatedAt`.
- A store-initiated install (including hand-off to a third-party/system installer) stamps `boundAt` at the system install time when known, else now.
- An install with no store hand-off and `system.lastUpdateTime > boundAt` is an unexpected external install: unbind, update observed version/name/code, clear the stale `isUpdateAvailable`, then re-check.
- `boundAt == NULL` on a legacy row means "provenance unknown", so keep the binding; never infer a foreign install from a missing timestamp.
- Unbinding clears `installedReleaseId/assetId/digest/publishedAt`, `installedAssetName/Url`, and `boundAt`; it must not leave a half identity.
- Rebinding is allowed only for a store install or when the installed APK digest equals the tracked asset digest. Never rebind an external install just because versionCode matches.
- Same-version external installs are still external. VersionCode equality is not proof.

Verdict precedence when a binding exists:

1. bound asset == matched asset -> not an update, even if the version string looks higher or the timestamp is newer;
2. same tag, different digest, matched published after bound -> rebuild -> update;
3. genuinely newer release (clear tag/code ordering) -> update;
4. binding only speaks for identity; it must not suppress a real newer stable release just because the bound release has a later timestamp;
5. no binding -> version comparison is the fallback.

## Invariants

- Never claim a release identity that was not proven for the bytes currently installed.
- Never leave `installedVersion` non-empty while `isPendingInstall` is true.
- Never overwrite `latest*`/`isUpdateAvailable` from a stale snapshot.
- A store hand-off is expected; an install without a hand-off is unexpected. Installer package identity is irrelevant.
- Expected installs keep the binding; unexpected installs drop it exactly once, then the next check re-evaluates.
