Opening a repository with an update reported by the library kept the Install CTA (or "Uninstall / Open") until the screen was recreated.

Three causes:
- `DetailsViewModel.syncLibraryUpdateState()` wrote the new `isUpdateAvailable` to the DB but never pushed the refreshed `InstalledApp` into UI state.
- Initial release selection used the installed release/channel, not the reported update target.
- `SmartInstallButton` treated a matching tag as installed unless it was timestamp-tracked, so `testbuild-...-20261022` hid the update CTA.

Fixes:
- Refresh `installedApp/installedApps` and the selected update target after the check.
- Select the release matching `installedApp.latestVersion` when an update is available.
- Let `isUpdateAvailable && selectedIsLatestRelease` win over same-tag detection.

Verified on device: Komi Store prerelease detail shows "Update to testbuild-final2..." immediately.