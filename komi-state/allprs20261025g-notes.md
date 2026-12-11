Detail first paint + latest-release-first build.

- Header renders before installed-app sync, releases, README, stats, profile.
- Latest stable release is fetched first and shown; the full release list loads automatically in the background, no action required.
- Detail theme switch and deferred README/release switch included.
- Auth error mapping, 30s device polling + 60s cooldown included.
- DB 24 install identity/revision included.

Known tradeoff: first selection is the newest stable; beta-channel update selection may need the full list to arrive.

versionCode 23 / 1.9.4, DB 24, debug-keystore signed.
SHA-256: 683e1d1b7974c0c9a903ad981773291e3a4daa519ca55ab0f5b5778a0d46646b