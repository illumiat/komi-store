Opening details for some apps (Shizuku and others) showed "No releases published" even though the repo has releases.

- `getAllReleases()` treated a successful-but-empty backend response as authoritative and returned before trying the host.
- When the backend mirror is empty, it now falls back to reading GitHub directly; only both-empty returns empty.
- Details now maps an empty release list to the retry/failed state instead of the "no releases" empty state, because an empty result can be a failed fetch.

Verified with `spotlessApply`, `detekt`, `:feature:details:data:jvmTest`, `:androidApp:assembleDebug`.