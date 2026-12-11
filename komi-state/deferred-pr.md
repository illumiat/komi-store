Adds a persisted switch "Automatically load README and release notes on detail pages" (default ON).

When OFF:

- `loadInitial` still renders the repo header, favourite/starred and installed state.
- It does not read cached releases, fetch releases, fetch README, or run Markdown parsing.
- The README/releases area shows a visible "Load content" card; the first tap performs exactly one deferred load, then normal behavior resumes.
- Pull-to-refresh on a deferred screen also routes to the deferred load.

When ON, behavior is unchanged.

Setting: `detail_auto_load_sections`. No auth/theme/navigation/sync changes.

Verified: details 11 tests (3 new gate tests), spotlessCheck, detekt, assembleDebug.