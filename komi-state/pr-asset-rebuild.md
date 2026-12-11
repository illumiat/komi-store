## Why

A repo can publish several installed packages from one mutable release. FongMi/Release is the concrete case: the module tag is rebuilt in place, so 	ag, 
eleaseId and even publishedAt stay the same while the per-package asset changes.

Device data before the fix:

| package | installed | resolved | update |
|---|---|---|---|
| com.fongmi.runtime.nodejs | runtime-nodejs-1.0.5 | runtime-nodejs-1.0.6 | **0** |
| com.fongmi.runtime.python | runtime-python-1.1.0 | runtime-python-1.1.2 | **0** |
| com.fongmi.runtime.quickjs | runtime-quickjs-1.0.7 | runtime-quickjs-1.0.9 | **0** |
| com.fongmi.runtime.mpv | runtime-mpv-1.0.10 | runtime-mpv-1.1.0 | **0** |

All four rows shared releaseId 406516802 and publishedAt 2026-10-08T07:07:40Z; only asset id/digest advanced. The old verdict required a later publish time before accepting a same-tag rebuild, so every plugin was silently held back.

## What changes

Four reviewable commits:

1. fix(updates): detect in-place asset rebuilds within one release
   - same release, newer asset id, different digest is a rebuild without a newer publish time.
2. feat(updates): add per-app in-release rebuild setting (DB 25)
   - installed_apps.detectAssetRebuildsInRelease default ON, migration 24 -> 25.
3. feat(updates): compare bytes and asset identity for in-release rebuilds
   - shared update writer, byte and asset identity ordering, filename version as a same-tag hint.
4. feat(apps): expose the in-release rebuild toggle in advanced settings
   - per-package toggle in the advanced filter sheet; no global setting.

## Decision order

`	ext
1. installed bytes / digest differ        -> rebuild candidate
2. same releaseId + assetId advanced      -> rebuild candidate
3. filename version (same tag only)       -> order two names
4. tag / publishedAt                      -> fallback
`

Rules:

- equal digest always wins over a filename that says newer;
- filename lower than installed blocks a downgrade;
- filenames without a dotted version are ignored;
- different tags keep the existing version/timestamp path;
- toggle OFF restores the previous tag + publish-time behavior exactly.

The filename is deliberately tertiary: it is only an ordering hint when the tag is unchanged, not the identity of the build.

## Database

- AppDatabase 24 -> 25.
- ALTER TABLE installed_apps ADD COLUMN detectAssetRebuildsInRelease INTEGER NOT NULL DEFAULT 1.
- Existing rows migrate ON, which is the intended default after this fix.
- Rollback warning: reverting the app after a device has opened DB 25 leaves an older build to recreate the database; do not downgrade binaries without restoring a DB 24 backup.

## UI

Advanced per-app settings:

- title: 检测同一 Release 内资源重建
- subtitle: 优先比对哈希和资源标识；文件名版本仅辅助。关闭后只用 tag 和发布时间。
- English keys added; other locales fall back to English.

## Tests

Added/updated:

- migration 24 -> 25 keeps rows and defaults ON;
- toggle OFF keeps the old equal-timestamp behavior;
- toggle ON: equal timestamp + new digest -> update;
- same release + newer asset id -> update;
- filename 1.0.5 -> 1.0.6 update, 1.0.6 -> 1.0.5 no update, unparseable -> null;
- equal digest outranks filename;
- different tags are not reordered by this path;
- multi-package same repo: only the package whose asset changed is updated.

Verified locally:

`	ext
core:domain               374 tests
core:data                 157 tests
feature:apps:presentation  20 tests
spotless / detekt / assembleDebug
`

## Implementation placement

No new detection module was introduced:

- asset-name version parsing lives in the existing `VersionMath`;
- the verdict input mapping lives in the existing `InstalledAppUpdateWrites`;
- both the library window check and the Details forced refresh enter through `checkAgainstWindow`;
- the UI only persists the per-package flag; it does not decide updates.

## Review guide

- Schema only: commit 2.
- Core detection: commit 3 (UpdateVerdict, AssetVersion, shared writer).
- UI/persistence: commit 4.
- Commit 1 is the minimal same-release asset-id fix already exercised on device.

## Stacking / merge note

This PR is intentionally based on the fork integration branch, not upstream main, because it depends on the DB 24 revision-CAS stack (#1213) and the detail-to-library writer work. Review the four-commit delta only. Before upstream merge it should be rebased onto the revision-CAS stack and the DB version renumbered if needed.

## Risks

- A maintainer re-uploading an asset with an older filename version under the same tag can be withheld by the downgrade guard; equal digest still wins.
- Forges without asset digests fall back to tag/time.
- Toggle defaults ON, so the first check after upgrade may surface rebuilds that were previously withheld; that is intentional.