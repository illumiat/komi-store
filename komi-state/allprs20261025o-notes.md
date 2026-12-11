Detail refresh now persists the exact selected release to the library, and stale generic checks cannot overwrite it.

- recordRefreshedRelease writes latest release/asset + isUpdateAvailable with revision CAS and one retry.
- Detail refresh uses that for the primary installed app; other apps in the same repo keep the generic check.
- Generic check skips writing when its release is strictly older than the stored latestReleasePublishedAt (equal timestamps still write).
- Tests cover retry, disabled rows, stale-window guard and equal-timestamp writes.

versionCode 23 / 1.9.4, DB 24, debug-keystore signed.
SHA-256: 8df40d8b080587c253d3486eaf6fe6a488132a7bf70d6ee9ebf1cec7634d78e2