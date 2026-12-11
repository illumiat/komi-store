First complete Detail first-paint build.

- Header no longer waits for installed-app sync, releases, README, stats or profile.
- Repo/header renders first; sync and sections update in the background.
- Detail theme switch and deferred README/releases switch included.
- Auth error mapping and device-code 30s/60s cooldown included.
- DB 24 install identity/revision included.

Known: header can briefly show no Installed/Update badge and "Loading releases…" until the first background update. Deferred switch OFF still skips README/releases entirely.

versionCode 23 / 1.9.4, DB 24, debug-keystore signed.
SHA-256: 3bb02e6e3258f1ae620fb707b3887a1f341b6e5f397aaea43fcb960b76e4fa97