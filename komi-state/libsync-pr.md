When returning from Details, the library kept long-lived AppItem instances and only ran `autoCheckForUpdatesIfNeeded()` on resume. If that check was in cooldown (or the detail refresh had already written the row), the cards did not pick up the new `isUpdateAvailable` until the user switched tabs.

- `OnLifecycleResume` now re-reads `appsRepository.getApps()` and replaces each visible item's `installedApp`.
- Progress/updateState are preserved; `updateAllButtonEnabled` and filtering are recomputed.
- No new DB write, no extra network; this is a read-only reconciliation with Room.
- Together with #1190, a successful detail refresh is accepted and becomes visible on return.

Verified with spotlessApply, detekt, :feature:apps:presentation:jvmTest and :androidApp:assembleDebug.