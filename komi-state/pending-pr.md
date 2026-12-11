When an untracked APK is handed to the system installer, `adoptUntrackedDownload` created the library row immediately and wrote the target release into the **installed** identity (`installedVersion`, asset name/url, version name/code, asset id/digest), while the package was not installed yet.

- Pending hand-offs now leave the installed identity empty and keep the target only in `pendingInstallVersion` / `pendingInstallAssetName` / `pendingInstallFilePath`.
- Only `InstallOutcome.COMPLETED` writes `installedVersion` and the installed asset identity.
- The delegated-adoption test now asserts the pending state instead of the pre-written installed version.

`spotlessApply`, `detekt`, `:core:data:jvmTest` and `:androidApp:assembleDebug` pass.