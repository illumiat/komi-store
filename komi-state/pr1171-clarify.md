One clarification to my previous comment: "store did not hand off" means "no store-initiated hand-off marker", not "the installer package was not ours". A store-initiated install remains expected when it hands the APK to the system installer, Shizuku/Dhizuku, or a third-party installer app; the binding must stay in all three cases.

The distinguishing marker should be the handoff itself (`pendingInstallStartedAt` + the pending identity), not the installer identity and not `hasPendingIdentity` alone. `hasPendingIdentity` is also set on a parked-but-not-handed-off download, so using it as the expected-install signal would let an unrelated broadcast settle a park that was never handed off.

So the rule is:

- store handoff marker present -> expected install -> settle, keep/refresh the binding
- no store handoff marker + install timestamp after the binding -> unexpected external install -> unbind, reset the stale update flag, re-check
- parked row with no handoff -> do not settle it from an unrelated install; leave it parked until the user acts or a real proof (digest) exists