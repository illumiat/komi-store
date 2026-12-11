Thanks — the park-proof blocker is valid, and I think my earlier framing of the binding was incomplete. The design purpose has two parts, not one:

1. **Provenance.** A binding means "the store wrote/verified this installed identity". Only a store-initiated hand-off can write it. That includes handing the APK to the system installer, Shizuku/Dhizuku, or a third-party installer app; the installer package being external does not make the install unexpected. An install with no store hand-off marker is the unexpected case and must unbind.

2. **Identity anchor.** While the binding is intact, the update verdict should compare the candidate release against the bound release/asset/digest/publishedAt, not against the installed version string. That is what keeps a rebuild or a timestamp-only update stable:
   - bound asset == matched asset -> no update, regardless of version-string ordering or a newer timestamp;
   - same tag, different digest, matched published later -> rebuild -> update;
   - a genuinely newer release tag -> update, even if the bound release has a later timestamp;
   - stable tags with no binding -> version comparison remains the fallback.

So the binding is not a version cache and not merely a "drop once" marker. It is the identity the verdict is allowed to trust.

On the external-install side: unbinding is correct for an unexpected install, but unbinding alone is not why a false update appears. The false prompt comes from leaving the old `isUpdateAvailable`/snapshot in place. The atomic sequence should be: update the observed version/name/code, clear the release identity + `boundAt`, clear the stale update flag, then run a check. If the external install was the latest release, the check ends with `isUpdateAvailable = false`.

For the park blocker: digest == `pendingInstallAssetDigest` is the primary proof. Without a digest, `versionCode + installedAfterPark` is the only fallback; versionCode equality alone is not proof for same-version test builds. If neither proof holds, settle the observed system version only and do not claim the parked tag/asset. Also, a park should not be settled by an unrelated broadcast just because it has a pending identity — `pendingInstallStartedAt` (the hand-off marker) is the right gate, since `hasPendingIdentity` is also written for a parked-but-not-handed-off download.

I've pushed the `boundAt`, stale-flag reset, hand-off gate, and full-identity rebind direction to this branch; happy to split it if a smaller diff is easier to review.