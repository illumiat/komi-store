Detail performance follow-up.

- README/stats/profile now write their own state independently; the final content no longer waits for the slowest section.
- All three loading shells collapsed into one skeleton frame matching the real header/asset/content geometry, so content fills in place instead of replacing differently-shaped skeletons.
- Latest starts after the header and is bounded at 15s; repo header watchdog 20s.
- Latest endpoint/asset skeleton, theme switch, deferred switch, auth fixes, DB24 included.

versionCode 23 / 1.9.4, DB 24, debug-keystore signed.
SHA-256: 45957d00a6fd585a018b08c8ba80e191fb5f5968a4a1fcfb0596b3f8dfd36713