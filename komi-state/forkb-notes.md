Signed test build of latest `komi-store:main` plus the current Issues/install work.

- Baseline: `8a2c7c542`
- #1171: same-version settlement, migration 21→22 (DB version 22)
- #1174: the nine missing strings in all 13 locales
- #1173: Library staggered masonry
- Installer settings: divider after the Root action/hint before “Third-party installer”

Package: versionCode 22 / versionName 1.9.3, targetSdk 37, signed with the debug keystore.
SHA-256: `2b1f389fdc2f1b2169c1bd63862f326770be298076fe7f99644f0ff1a9d2809c`

Migration note: this build opens the database at version 22; downgrading to a build without 21→22 is not supported.