Rebased onto latest main and resolved the verdict conflicts by keeping main's newer rules (`boundUsesTimestamp`, `boundMatchesInstalledFile`) and adding only this PR's stored-timestamp/rebuild pieces:

- `sameTagRebuild` is decided before the name-based guard, as the branch intended.
- The timestamp fields and the 20→21 / 21→22 migrations are carried over.
- Test fixtures were de-duplicated after the merge.

`core:domain:jvmTest`, `core:data:jvmTest` and `:androidApp:assembleDebug` are green.