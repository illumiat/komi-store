Prevents a background/library update check from overwriting a newer detail refresh.

- `updateVersionInfo` now only writes when the stored `lastCheckedAt` is still the snapshot the check started from (`lastCheckedAt <= :previousLastCheckedAt`).
- A check that fetched earlier but finishes later can no longer replace a newer result.
- Cached/stale results still must not call the write path.

Verified with spotlessApply, detekt, :core:data:jvmTest, :core:domain:jvmTest and :androidApp:assembleDebug.