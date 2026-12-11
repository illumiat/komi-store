# DB27 binding plan

Status: executable Stage 1 plan. This document freezes the final contract's binding tables; it is not
an implementation.
Date: 2026-12-01 (Asia/Shanghai)
Source of truth:

- [Archived numbered source design](archive/js-source-contract.pre-review-split.md), especially
  1.1-1.6, 1.4 (RepositoryTrust / CatalogDocument), 1.5 (SourceInstance projection), S16 and S58.
- [Current JS design index](js-source-contract.md) for the confirmed review split. It does not change
  the binding schema or migration scope frozen in this plan.
- `pr/main-update` at committed HEAD
  `73cbaaf24cd60d24c453d4671d2e6a6687f8d0a4` (2026-12-01 03:54:26 +0800).

## 1. Scope and non-goals

DB27 is a new independent follow-up stack. It does **not** modify `#1287` or `#1288`, and it is not
stacked on their worktree contents.

DB27 delivers only:

1. the `app_source_bindings` Room entity, DAO, DDL and migration;
2. the `app_presentation_cache` Room entity, DAO, DDL and migration;
3. schema export `27.json`, schema contract and compatibility-planner coverage;
4. unit, migration, compatibility and combined gates for those items.

DB27 does **not** implement:

- a JS runtime or QuickJS extraction;
- repository catalog refresh, subscription, auto-update, signing or source download;
- Kotlin handler loading, bundles or package mutation;
- any UI, ViewModel, Compose or settings screen;
- a JS wire API, read model or update-verdict change.

`RepositoryTrust`, `CatalogDocument`, platform/per-app settings, the post-DB27 `argumentsRef` map,
script bodies and image bytes never enter this DB. `RepositoryTrust.highestAcceptedRevision` is the
catalog-only high-water; DB27's `sourceVersion`/`highestAcceptedVersion` are per-binding and separate.
Any later integration of those external records is a separate change.

## 2. Branch and worktree discipline

Create a new branch and worktree from the latest **committed** `pr/main-update` HEAD. Do not reuse a
dirty worktree and do not copy untracked changes.

```powershell
# illustrative; run only when implementation starts
git -C <workspace-root>/komi-store worktree add -b db/db27-binding `
  <workspace-root>/worktrees\komi-db27-binding `
  73cbaaf24cd60d24c453d4671d2e6a6687f8d0a4
```

Rules:

- The worktree starts clean. `git status --short` must show nothing before implementation.
- Do not copy `komi-main-pr`'s uncommitted changes, `.ignore`, `graft/`, or any other probe/scratch
  output.
- Do not commit, push, rebase or reset as part of this plan. Implementation ownership will decide
  those actions later.
- `#1287` / `#1288` branches, PRs and their worktrees are untouched. If integration is ever needed,
  it is a separate merge/port decision after DB27 is green.

## 3. Frozen DB27 schema

### 3.1 `app_source_bindings`  - one row per package

Canonical logical binding is 1.1; this table is its physical projection. `app_source_bindings` is the
only DB owner of `sourceVersion` and `highestAcceptedVersion`; `SourceInstance` in 1.5 is a read
projection and stores no independent version state.

| Column | Room type | Null / default | Contract meaning |
|---|---|---|---|
| `packageName` | `String` | PK, not null | one binding per package |
| `originKind` | `String` | not null | `repository`, `url`, `file`, `builtIn` (host-validated enum) |
| `originRef` | `String?` | NULL | url = normalized HTTPS URL; file = host file key; repository/builtIn = NULL |
| `repositoryId` | `String?` | NULL | catalog record; NULL for builtIn/url/file |
| `sourceKey` | `String` | not null | stable source identity; immutable |
| `platformKey` | `String?` | NULL | shared scheduling/credentials scope |
| `appKey` | `String?` | NULL | platform subproject identity |
| `roles` | `String` | not null | `app`, `platform`, `both` (host-validated enum) |
| `usesSharedCredentials` | `Boolean` | not null, default `false` | stores `INTEGER` 0/1 |
| `scriptOverrideRef` | `String?` | NULL | host file key, never the body |
| `scriptKey` | `String` | not null | equality key; not a hash |
| `scriptDigest` | `String?` | NULL | optional `sha256:<hex>` |
| `scriptSizeBytes` | `Long?` | NULL | byte count / replacement detection |
| `sourceVersion` | `String?` | NULL | active installed source version |
| `highestAcceptedVersion` | `String?` | NULL | per-binding anti-rollback high-water |
| `argumentsRef` | `String?` | NULL | settings-owned bounded map reference; never the map |
| `criteriaVersion` | `Int` | not null, default `1` | criteria schema version |
| `tagPattern` | `String?` | NULL | max 512 chars, host-validated |
| `assetPattern` | `String?` | NULL | max 512 chars, host-validated |
| `includePreReleases` | `Boolean` | not null, default `false` | stores `INTEGER` 0/1 |
| `channel` | `String?` | NULL | max 64 chars, host-validated |
| `enabled` | `Boolean` | not null, default `true` | stores `INTEGER` 0/1 |
| `createdAtMs` | `Long` | not null | epoch millis, host-set |
| `updatedAtMs` | `Long` | not null | epoch millis, host-set |

No `arguments` JSON/map column. No presentation columns. No script body, catalog document, signature,
trust record or settings map.

### 3.2 `app_presentation_cache`  - display-only, one row per package

| Column | Room type | Null / default | Contract meaning |
|---|---|---|---|
| `packageName` | `String` | PK, not null | one cache row per package |
| `displayName` | `String?` | NULL | max 120 chars |
| `summary` | `String?` | NULL | max 200 chars; maps to `AppPresentation.summary` |
| `iconKind` | `String` | not null, default `"none"` | `script`, `package`, `none` |
| `iconRef` | `String?` | NULL | host file key in the image cache |
| `iconDigest` | `String?` | NULL | optional `sha256:<hex>` |
| `iconMime` | `String?` | NULL | `image/png`, `image/jpeg`, `image/webp` |
| `iconSizeBytes` | `Long?` | NULL | cache byte count |
| `updatedAtMs` | `Long` | not null | epoch millis, host-set |

Image bytes never enter this table. User presentation overrides live in settings, not here.

### 3.3 DDL used by `MIGRATION_26_27`

The Room entity and this migration must produce the same schema. The exported `27.json` is the
authority for the identity hash; do not hand-write the hash.

```sql
CREATE TABLE IF NOT EXISTS `app_source_bindings` (
    `packageName` TEXT NOT NULL,
    `originKind` TEXT NOT NULL,
    `originRef` TEXT DEFAULT NULL,
    `repositoryId` TEXT DEFAULT NULL,
    `sourceKey` TEXT NOT NULL,
    `platformKey` TEXT DEFAULT NULL,
    `appKey` TEXT DEFAULT NULL,
    `roles` TEXT NOT NULL,
    `usesSharedCredentials` INTEGER NOT NULL DEFAULT 0,
    `scriptOverrideRef` TEXT DEFAULT NULL,
    `scriptKey` TEXT NOT NULL,
    `scriptDigest` TEXT DEFAULT NULL,
    `scriptSizeBytes` INTEGER DEFAULT NULL,
    `sourceVersion` TEXT DEFAULT NULL,
    `highestAcceptedVersion` TEXT DEFAULT NULL,
    `argumentsRef` TEXT DEFAULT NULL,
    `criteriaVersion` INTEGER NOT NULL DEFAULT 1,
    `tagPattern` TEXT DEFAULT NULL,
    `assetPattern` TEXT DEFAULT NULL,
    `includePreReleases` INTEGER NOT NULL DEFAULT 0,
    `channel` TEXT DEFAULT NULL,
    `enabled` INTEGER NOT NULL DEFAULT 1,
    `createdAtMs` INTEGER NOT NULL,
    `updatedAtMs` INTEGER NOT NULL,
    PRIMARY KEY(`packageName`)
);

CREATE TABLE IF NOT EXISTS `app_presentation_cache` (
    `packageName` TEXT NOT NULL,
    `displayName` TEXT DEFAULT NULL,
    `summary` TEXT DEFAULT NULL,
    `iconKind` TEXT NOT NULL DEFAULT 'none',
    `iconRef` TEXT DEFAULT NULL,
    `iconDigest` TEXT DEFAULT NULL,
    `iconMime` TEXT DEFAULT NULL,
    `iconSizeBytes` INTEGER DEFAULT NULL,
    `updatedAtMs` INTEGER NOT NULL,
    PRIMARY KEY(`packageName`)
);
```

The migration is create-only. It does not backfill either table: no installed app is silently bound,
and no presentation cache is fabricated. The host creates a binding only through the explicit binding
flow; the cache is written only after a validated presentation snapshot.

## 4. Room and migration implementation

### 4.1 Entities

New files:

```text
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/entities/AppSourceBindingEntity.kt
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/entities/AppPresentationCacheEntity.kt
```

Use `@Entity(tableName = "app_source_bindings")` and
`@Entity(tableName = "app_presentation_cache")`; `packageName` is the Room `@PrimaryKey`. Use
`@ColumnInfo(defaultValue = ...)` for every DB default listed above. Keep `Boolean`; Room stores it as
`INTEGER NOT NULL`.

### 4.2 DAOs

New files:

```text
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/dao/AppSourceBindingDao.kt
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/dao/AppPresentationCacheDao.kt
```

The DAO surface stays minimal:

- `getByPackage(packageName): AppSourceBindingEntity?`
- `observeByPackage(packageName): Flow<AppSourceBindingEntity?>` only if a caller exists; do not add
  speculative streams.
- `upsert(binding)` and a transaction that also removes the stale presentation row when the source
  identity changes.
- `deleteBindingAndPresentation(packageName)` in one transaction.
- `getPresentation(packageName)` and `upsertPresentation(cache)`.
- `deletePresentation(packageName)`.

No DAO writes script bodies, settings maps, catalog documents or trust rows.

### 4.3 `AppDatabase.kt`

Modify `core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/AppDatabase.kt`:

- add both entity classes to `entities`;
- add both DAO abstract properties;
- bump `version = 27`;
- keep `exportSchema = true` and the existing `AutoMigration(from = 18, to = 19)`;
- do not add a foreign-key pragma.

### 4.4 `MIGRATION_26_27.kt`

New file:

```text
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/migrations/MIGRATION_26_27.kt
```

It is `object : Migration(26, 27)` and executes the two create statements above. Add it to
`Migrations.kt` after `MIGRATION_25_26`. Room will chain `25 -> 26 -> 27` and `21 -> 26 -> 27`
through the existing migrations; no `26 -> 27` data conversion is required.

### 4.5 Schema export

After the Room/KSP build, commit the generated:

```text
core/data/schemas/zed.rainxch.core.data.local.db.AppDatabase/27.json
```

The file must match the entities and migration exactly. Do not edit the JSON by hand; regenerate it.
Keep `DatabaseSchemaContractTest` at `27.json`, not `26.json`.

## 5. CompatibilityPlanner migratable versions

Current `DatabaseSchema.kt` defaults to versions `1..21` plus `25`. DB27 must add `26`:

```text
supported pre-DB27 inputs:
  1..21   contiguous public baseline
  25      local/test DB25 baseline
  26      previous current schema (this stack's immediate parent)

not added:
  22, 23, 24  only if those builds actually reached testers; no default inclusion
```

Implementation:

- `CURRENT_SCHEMA_VERSION = 27` in `DatabaseSchemaContract.kt`;
- `DatabaseSchema.CURRENT = DatabaseSchema(27, DB27_CONTRACT)`;
- `DEFAULT_MIGRATABLE_VERSIONS = (1..21) + 25 + 26`;
- rename/comment the `LAST_SHIPPED_PRE_26_VERSION` constant so it describes the shipped pre-current
  set rather than a hard-coded `26` target;
- keep `CompatibilityPlanner`'s logic unchanged: it remains a pure decision unit over
  `SchemaInventory`, `TableContract`, target version and `roomMigratableVersions`.

Expected planner behavior:

| Input | Plan | Effect |
|---|---|---|
| version 26 with a compatible inventory | `UpgradeFromOlder` | `DatabaseConversion` backs up, Room migrates `26 -> 27`. |
| version 25 | `UpgradeFromOlder` | backup, Room `25 -> 26 -> 27`. |
| version 21 and older contiguous | `UpgradeFromOlder` | backup, Room `21 -> 26 -> 27`. |
| version 22/23/24 unless shipped | not in migratable set | `missingRequired`/salvage/recreate path. Do not claim support. |
| version 27 without a new required table/column | `Recreate(MISSING_REQUIRED_*)` | backup and recreate; never silently accept a broken DB27. |
| version >27 | salvage path | only contract-declared tables/columns survive; existing policy unchanged. |

`DB27_CONTRACT` keeps the existing required/optional tables and adds both new tables as **required**
for a target DB27. For a migratable 26 input the planner returns upgrade before the missing-required
check; Room/the open gate remains the authority for a corrupt 26 file.

## 6. Validation and DB-constraint split

DB constraints are structural only:

- PK `packageName` in both tables (one row per package);
- `NOT NULL` and defaults from the schema table;
- `Boolean` stored as `INTEGER NOT NULL`.

Do not use SQLite `length()`/`CHECK(length(...))` as a UTF-8 byte limiter. SQLite `length()` counts
characters, not UTF-8 bytes. The contract's 128 KiB script limit, character caps, enum values,
URL/digest rules and origin cross-field rules are **host validation**, performed before any DB write:

```text
originKind in {repository,url,file,builtIn}
originRef required for url/file; NULL for repository/builtIn
repositoryId NULL for builtIn/url/file
sourceKey non-empty; immutable on update
roles in {app,platform,both}
usesSharedCredentials only with platformKey
scriptKey non-empty; scriptDigest format sha256:<hex> when present
package/script/tag/asset/channel/argumentsRef strings within contract caps
UTF-8 byte caps measured by the host, not SQL length()
sourceVersion/highestAcceptedVersion: host semver/high-water policy
iconKind in {script,package,none}; icon MIME allowlist; icon bytes external
```

The DB must not store `arguments` maps, script bodies, `CatalogDocument`, `RepositoryTrust`, settings
or image bytes. `argumentsRef` is an opaque settings reference with host-side bounds, never JSON in a
column.

## 7. FK, cascade and index choices

Keep DB27 deliberately small:

- **No FK from `app_source_bindings` to `installed_apps`.** A binding is a source relationship, not an
  installed-app row. Uninstalling the app moves the binding to `NotInstalled`; it must not delete the
  binding. A SQL cascade would silently destroy source identity.
- **No FK from `app_presentation_cache` to `app_source_bindings`.** Cache is display-only and can be
  cleared independently; ownership is enforced by DAO transactions. Adding foreign keys would require
  a pragma and a second lifecycle, while the current DB has no FK infrastructure. If a future query
  proves an orphan is a real problem, add a cleanup job before adding a FK.
- **No cascade from app uninstall.** Binding and cache survive uninstall; source removal deletes both
  in one explicit transaction.
- **Indexes: PK only.** `packageName` is the access path for both tables. No source-scoped list, no
  speculative `(originKind, repositoryId, sourceKey)` index. Add one only after a measured query.

This is the minimum that supports one row per package and explicit host lifecycle.

## 8. Exact file scope

### 8.1 New files

```text
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/entities/AppSourceBindingEntity.kt
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/entities/AppPresentationCacheEntity.kt
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/dao/AppSourceBindingDao.kt
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/dao/AppPresentationCacheDao.kt
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/migrations/MIGRATION_26_27.kt
core/data/schemas/zed.rainxch.core.data.local.db.AppDatabase/27.json   (generated)
```

New tests:

```text
core/data/src/jvmTest/kotlin/zed/rainxch/core/data/local/db/AppSourceBindingDaoTest.kt
core/data/src/jvmTest/kotlin/zed/rainxch/core/data/local/db/AppPresentationCacheDaoTest.kt
```

### 8.2 Modified files

```text
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/AppDatabase.kt
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/migrations/Migrations.kt
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/compat/DatabaseSchema.kt
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/compat/DatabaseSchemaContract.kt
core/data/src/jvmTest/kotlin/zed/rainxch/core/data/local/db/AppDatabaseMigrationTest.kt
core/data/src/jvmTest/kotlin/zed/rainxch/core/data/local/db/compat/DatabaseSchemaContractTest.kt
core/data/src/commonTest/kotlin/zed/rainxch/core/data/local/db/compat/CompatibilityPlannerTest.kt
core/data/src/commonTest/kotlin/zed/rainxch/core/data/local/db/compat/DatabaseConversionTest.kt
```

`DatabaseTestFixtures.kt` changes only if its version enumeration does not automatically pick up
`27.json`; do not otherwise touch fixtures. No `initDatabase.kt`, `DatabaseBootstrap`, migration
recovery or UI files are in scope; if a signature change is forced by Room, stop and return to the
review owner instead of widening the diff.

## 9. Test and gate plan

Each delivery package must ship its tests in the same package; no final test-only dump.

### P1  - entities and DAOs

Tests:

- one row per `packageName` (upsert does not create a duplicate);
- defaults (`roles`/`sourceKey` required, booleans, `criteriaVersion`, `iconKind`);
- binding update preserves `createdAtMs` and updates `updatedAtMs`;
- `sourceVersion`/`highestAcceptedVersion` round-trip; a downgrade does not lower the high-water by
  itself;
- cache CRUD, `iconKind` round-trip, no image bytes column;
- source removal transaction deletes binding + presentation; app-uninstall simulation does not delete
  the binding.

### P2  - migration and schema export

Tests:

- `MIGRATION_26_27` creates both tables with the exact columns/defaults; Room schema validation passes;
- `AppDatabaseMigrationTest.everyOlderVersionUpgradesWithoutLosingData` includes 26 and all exported
  versions; no existing table loses rows;
- a synthetic/real DB26 opens through `DatabaseConversion`, gets a backup, migrates to 27, and keeps
  existing `installed_apps`/favorites/history/fence data;
- the `25 -> 26 -> 27` and `21 -> 26 -> 27` chains both open;
- `27.json` export is committed and `DatabaseSchemaContractTest` path points to it.

### P3  - compatibility contract

Tests:

- `DB27_CONTRACT` declares both new tables and all columns; the exported 27 schema has no undeclared
  table/column; rename the old `the_contract_covers_the_exported_db26_schema` test to the DB27 name;
- `DEFAULT_MIGRATABLE_VERSIONS` includes 25 and 26 and does not include 22/23/24 by default;
- `CompatibilityPlanner` C0-C4 baseline cases still pass; add `26 -> 27` = `UpgradeFromOlder`;
- version 27 with a missing new table/column -> `Recreate(MISSING_REQUIRED_*)`;
- version 28 salvage path unchanged;
- `DatabaseConversionTest` backs up a 26 input before upgrade.

### P4  - combined gate

Run:

```powershell
.\gradlew.bat :core:data:jvmTest --no-daemon --console=plain
.\gradlew.bat :core:data:testDebugUnitTest --no-daemon --console=plain
.\gradlew.bat :core:data:assembleDebug --no-daemon --console=plain
```

If a task name differs on this branch, use the existing `core:data` gate task already used by the
repo; do not invent a new one. A device smoke test is required for a shipped DB25/DB26 backup -> DB27
open, with the backup file retained. The gate is:

- all `core:data` JVM tests pass;
- Android compile/assemble passes;
- `27.json` exists and matches the contract;
- no destructive migration path was added;
- `git status --short` contains only the scoped DB27 files;
- no `#1287`/`#1288` branch, PR or worktree was modified.

## 10. Delivery order

```text
P1 entities + DAOs + unit tests
P2 migration + 27.json + migration tests
P3 DB27 contract + CompatibilityPlanner/Conversion tests
P4 combined core:data gate + real DB26 backup/device smoke
```

P2 depends on P1; P3 depends on P2; P4 depends on P1-P3. None of these packages may add JS runtime,
repository refresh, subscription, handler loading, Level 3 consent, or UI.

## 11. Entry to the next stage

DB27 is complete only when the P4 gate is green and the exported schema is in the branch. The next
stage is the Level 0/1 JS Core work, gated by the Stage 0 prerequisites in
`komi-state/stage0-feasibility.md`:

- explicit QuickJS native path + temp cleanup;
- dedicated harness classpath;
- Windows/CI packaged-runtime verification;
- Android device runtime evidence;
- real CDN range validation.

Third-party Level 2/3 stays disabled, Level 3 is not implemented, and the only permitted handler
degraded tier is host-reviewed built-ins.

