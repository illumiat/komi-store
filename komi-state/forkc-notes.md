Signed test build of latest `komi-store:main` plus every open PR by illumiat.

- Baseline `8a2c7c542` (all merged PRs included)
- #1171 same-version settlement, DB 21→22
- #1173 Library staggered masonry
- #1174 nine missing strings in 13 locales
- #1175 pending adoption no longer writes the installed identity before the system installs
- Installer settings: divider after the Root action/hint before “Third-party installer”

Package: versionCode 22 / versionName 1.9.3, targetSdk 37, debug-keystore signed.
SHA-256: `03f0db65307eaeff3ea55ee29f4f628c6736244f74c320956b54e997f76056b4`

DB version 22: downgrading to a build without 21→22 is not supported.