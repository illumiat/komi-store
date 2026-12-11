## Update log

Canonical description is in the PR body; this is only the history.

1. **Timestamp binding** — stored `publishedAt` on the binding, window-first resolution, corrupt values ignored.
2. **Same-tag re-release** — `sameTagRebuild` decided before the version-name guard; hash confirmation only when the timestamp moved and no digest exists.
3. **Same-version installs** — parked identity adopted wholesale, settled by the package broadcast or by `lastUpdateTime`; tag and identity written atomically.
4. **Self-update** — pending identity survives process death; details paths also record it; a park that never lands expires after 24h.
5. **OCR review fixes** — installer attribution removed as a trust signal (Shizuku/Dhizuku/third-party installs are ours), dead code removed, missing tests added.

Test build: `testbuild-all-prs-20261021d` (sha256 `7190f28c…`). Device checks still pending because both devices are offline.