Final signed test build of #1171 with the complete pending/binding chain.

- schema 24 (`pendingInstallVersionCode`), migrations 22→23→24
- pending settle requires the parked versionCode; Keep never settles unproven parks
- park path records the APK versionCode; park persistence fails closed
- goAsync + per-package event serialization
- boundAt on fresh store installs; full identity cleared on external installs
- live installed-package signature fallback when the DB baseline is missing
- external installs (same-version and version-change) refresh the signing baseline

Device verification: Kazumi 2.3.9 → 2.4.0 through InstallerX; settled with no repeated update prompt.

Package: versionCode 22 / versionName 1.9.3, targetSdk 37, debug-keystore signed.
SHA-256: `e3fc8aa4b5303cabb8213c8b592b9622155b300ecb1234ed0c2e1243063abd98`

DB version 24: downgrading is not supported.