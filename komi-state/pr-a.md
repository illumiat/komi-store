At 2.0.4 the app refused to see 2.0.5 stable as an update, even though the channel had been switched to stable.

## Why

The record was bound to the release it came from (#998), and `UpdateVerdict.decide` routed **every** bound record through `decideBound`, which compares `publishedAt` only:

```kotlin
bound == null -> tagVerdict
else -> decideBound(sameFile, matchedPublishedAt, installedReleasePublishedAt, fallback = tagVerdict)
```

A stable release published *before* the pre-release the device runs therefore looked older than the installed build, and the semantic version comparison was never consulted.

## What

1. A binding only decides for rolling tags (`isTimestampTrackedTag` or an unknown scheme). Semantic-version tags fall back to the version comparison.
2. The attached file identity still outranks every heuristic: a bound record naming the very asset being offered is never an update (keeps the existing same-file test green).
3. When adoption confirms the device runs the matched release (`shouldRewriteTag`), `checkForUpdates` now clears the install binding, so later checks stop comparing timestamps against the previous channel.

## Testing

New regression test `a_newer_stable_tag_wins_over_a_bound_prerelease_timestamp`: a 2.0.4 record bound to a pre-release published after 2.0.5 must report the 2.0.5 update.

- `core:domain:jvmTest` green (67 tests)
- `spotlessApply` and `detekt` green
