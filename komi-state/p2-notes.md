Signed test build of #1171 with the full pending/binding logic chain fixes.

- Pending adoption: Keep never settles without proof; pending installs require the parked versionCode; legacy rows without a park file are cleared; receiver uses goAsync + per-package serialization.
- Binding: full identity cleared on external install; boundAt stamped for fresh store installs; no stale snapshot write-back; park persistence fails closed.
- Schema 24 (`pendingInstallVersionCode`), migrations 22→23→24.
- Verified on device: Kazumi 2.3.9 → 2.4.0 via InstallerX (expected third-party handoff); card settled to 2.4.0 with no repeated update prompt.

Package: versionCode 22 / versionName 1.9.3, targetSdk 37, debug-keystore signed.
SHA-256: `5a3c66cf6a4d5a53435f8f20d44f6d1fdf707a9eab8471d300c7a843e80d14bc`

DB version 24: downgrading to a build without 22→23→24 is not supported.