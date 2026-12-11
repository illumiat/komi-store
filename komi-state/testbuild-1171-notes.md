Signed test build of the latest `komi-store:main` plus PR #1171.

- Baseline: `8a2c7c542` (includes #1149 timestamp binding)
- PR #1171: same-version settlement, parking cleanup, migration 21→22
- Package: `zed.rainxch.githubstore` versionCode 22 / versionName 1.9.3
- targetSdk 37, signed with the debug keystore so it installs over the previous test build
- SHA-256: `59948c675da7e1da66462289efa1938518e42e298b35f942d6edd9003f528c00`

Migration note: this build opens the database at version 22. Downgrading to a build without #1171/21→22 is not supported.