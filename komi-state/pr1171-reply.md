I think the reply is right about the park-proof blocker, but it reads the binding drop as a "drop once to avoid repeated drops" cleanup. The design purpose is a bit different:

**Binding is a provenance claim, not a version cache.** It means "the store wrote/verified this installed identity". Any install the store did not hand off invalidates that claim, regardless of whether the external install is newer, older, or the same version. Keeping the binding because the external install might be an update would attach the old release identity to bytes the store never verified.

The forced update is not caused by dropping the binding. It is caused by dropping the binding while leaving the old `isUpdateAvailable` (and old snapshot) in place. The correct sequence on an external install is atomic: update the observed version/name/code, clear the release identity + `boundAt`, clear the stale update flag/mark it for re-evaluation, then run a check. If the external install was the latest release, the check ends with `isUpdateAvailable = false`; no false prompt.

So for the binding side:

- `boundAt` = when the store last authored the binding. `system.lastUpdateTime > boundAt` means the install was not ours -> unbind.
- `boundAt == NULL` for legacy rows -> keep the binding (never infer a foreign install from a missing timestamp).
- `clearInstallBinding` must null `boundAt` and the whole installed identity (release/asset/digest/name/url/publishedAt).
- Never rebind an external install just because versionCode matches. A digest match against the tracked asset is the only safe exception; otherwise stay unbound until a store install.
- Same-version external installs count too: versionCode equality is not proof, and `withSettledInstallIdentity` must not claim a release it did not verify.

For the park blocker I agree: digest == `pendingInstallAssetDigest` is primary proof. If there is no digest, versionCode equality alone is not enough for same-version test builds; that fallback must also require `installedAfterPark`. If neither proof holds, settle the observed system version only, not the parked tag/asset.

I've pushed the `boundAt` + stale-flag reset + park-proof direction to this branch; happy to split it if you prefer a smaller diff.