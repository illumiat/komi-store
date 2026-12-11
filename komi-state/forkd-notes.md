Signed test build with the complete pending-install adoption chain fix.

- Baseline latest `komi-store:main`
- #1171 now also covers the adoption path:
  - pending hand-off no longer writes the installed identity
  - pending release/asset/digest identity is stored
  - `pendingInstallStartedAt` is stamped, so the 24h cleanup actually starts
- #1173 Library staggered masonry
- #1174 missing strings in all 13 locales
- Installer settings: divider after the Root action/hint

Package: versionCode 22 / versionName 1.9.3, targetSdk 37, debug-keystore signed.
SHA-256: `1dd82805f9b95858aba62fe2ac11004dddaad06ad1ff21a2615e57eb92cda485`

DB version 22: downgrading to a build without 21→22 is not supported.