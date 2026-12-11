Signed test build of latest `komi-store:main` plus every currently open PR.

## Baseline (all merged PRs already included)
`8a2c7c542` contains every merged PR up to #1149, including:
- #1160 tablet tab-card width
- #1151 API 37 instrumented tests
- #1149 release timestamp binding
- #1137 parked-bytes settle
- #1135 renamed-asset fallback
- #1129 third-party installer
- #1126 device capabilities / predictive back
- #1125 display refresh rate
- #1110 star+json media type
- #1106 download foreground service
…and the earlier install/update/download fixes.

## Open PRs overlaid
- #1171 same-version settlement, migration 21→22 (DB version 22)
- #1174 nine missing strings in all 13 locales
- #1173 Library staggered masonry
- Installer settings: divider after the Root action/hint before “Third-party installer”

## Package
- versionCode 22 / versionName 1.9.3, targetSdk 37
- debug-keystore signed, installs over the previous test build
- SHA-256: `2b1f389fdc2f1b2169c1bd63862f326770be298076fe7f99644f0ff1a9d2809c`

Migration note: this build opens the database at version 22; downgrading to a build without 21→22 is not supported.