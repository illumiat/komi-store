Closes nothing — new capability, modelled on AppMarket's installer picker.

## Why

Shizuku / Dhizuku / root cover silent installs, but plenty of devices have no
privileged backend and the user still wants a specific installer app (MT
Manager, InstallerX, APKPure, ...) instead of the system dialog. AppMarket ships
this as "third-party installer"; this PR brings the same behaviour here.

## What

- New `InstallerType.THIRD_PARTY` next to Default / Shizuku / Dhizuku / Root.
- **Discovery**: three probe intents (`ACTION_VIEW` with and without
  `CATEGORY_DEFAULT`, plus `ACTION_INSTALL_PACKAGE`) carrying
  `application/vnd.android.package-archive` against a synthetic
  `content://<pkg>.fileprovider/probe.apk` URI. Results from
  `queryIntentActivities(MATCH_ALL)` are filtered to other packages,
  de-duplicated by package name and sorted by label. A synthetic URI is enough
  because the query only matches intent filters; nothing is opened.
- **Launch**: the chosen package is set explicitly on `ACTION_VIEW` and
  `ACTION_INSTALL_PACKAGE`; if neither resolves or starts, we fall back to the
  system chooser so an install never dead-ends.
- **Settings**: a fourth installer option plus an "Installer app" row that opens
  a picker sheet listing every app that can handle APKs (label + package name).
  Strings added for all 14 locales.
- **Persistence**: the package is stored in KSafe next to the other installer
  preferences. The row falls back to the stored package name until the label
  list has loaded, so the selection is visible immediately after a restart.
- **Policy**: `THIRD_PARTY` is treated as a non-silent installer for
  auto-update and for the library install policy.
- Desktop returns an empty list; no new dependency, no manifest change.

## Testing

Device: SM-X730 (Galaxy Tab S11, Android 16).

- Picker lists the expected installers: APKPure, InstallerX Revived, APK
  Installer, 123 Cloud Drive, WPS Office, Operit AI, ...
- Selecting InstallerX Revived updates the row immediately.
- Selection survives a force-stop + relaunch (verified through the persisted
  KSafe entry and the settings row).
- Auto-update correctly stays off for this mode (it needs a silent backend).
- Gates: `spotlessApply`, `detekt`, `assembleDebug`, `lintDebug`,
  `debugStabilityCheck` all green.

## Notes

- The debug `jvmTest` compile currently fails on `main` for the unrelated
  `RecordingInstalledAppsRepository.resolveTrackedRelease` issue from #1034;
  fixed by #1112. Nothing in this PR touches that path.
