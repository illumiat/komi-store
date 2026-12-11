Part 2 of the #1171 transplant, stacked on #1211.

Scope: binding provenance only, DB 22 to 23.

- Adds `boundAt`; legacy rows with NULL keep their binding.
- Store installs stamp boundAt; unexpected external installs unbind, clear stale update state, and re-check.
- Tag/identity adoption requires proven bytes or a legacy row with no identity.
- Full identity clear includes asset name/url, publishedAt and boundAt.
- Preserves #1199 signing behavior: external installs refresh the signing baseline.

Verified with the same gates as part 1 on the combined tree: data 143, domain 349, migration 1..22 to 23, detekt, spotless, assembleDebug.