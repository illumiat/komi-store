# DB26 naming change

Status: adopted and pushed to the upstream stack. Fork PRs are closed mirrors of the same heads.

Canonical contract: `DB-NAMING.md` at the repository root, linked from `AGENTS.md` under Contracts.

Upstream stack:

- DB PR `#1287`, head `d4c019526`, branch `stack/update-evidence-db`
- Main PR `#1288`, head `fee0a2f77`, branch `stack/update-evidence-main`
- UI PR `#1295`, head `988e48599`, branch `stack/update-evidence-ui`

Fork mirrors:

- DB PR `#3`, head `d4c019526`
- Main PR `#4`, head `fee0a2f77`
- UI PR `#5`, head `988e48599`
- fork baseline: `illumiat/komi-store` `main` at `737d6f064`

Original scope snapshot:

- DB worktree: `<workspace-root>/worktrees\komi-db-pr`, branch `db/pr`
- Main worktree: `<workspace-root>/worktrees\komi-main-pr`, branch `pr/main-update`
- DB27 plan: `komi-state/db27-binding-plan.md`

## 1. Decision

DB26 is the first public schema that contains the update-evidence fields, so it should absorb the
naming correction now. This is not a reason to rename the old DB21 columns.

Change exactly one DB26 column:

```text
installed_apps.updateMetadataJson  ->  installed_apps.updateCheckMetadataJson
```

The new name matches the existing `updateCheckEnabled` and `UpdateCheckResult` concepts. The current
name is too generic: the column stores the result of one update check, not arbitrary update metadata.

Keep these new DB26 fields unchanged:

```text
boundAt                    point-in-time, epoch milliseconds
pendingInstallStartedAt    point-in-time, epoch milliseconds
pendingInstallVersionCode  explicit Code suffix
detectAssetRebuildsInRelease positive boolean setting
update_fences              table, not a JSON resource id
update_fences.revision     revision value, not a count
```

Do not rename DB21 historical columns such as `installedAt`, `lastCheckedAt`, `lastUpdatedAt`, or
`latestAssetSize` in this change. That is a separate data migration with its own compatibility plan.

## 2. Why this is safe now

DB26 is not released or merged. The column is new in DB26:

- DB21 does not have it.
- DB25 does not have it.
- DB26 adds it as `TEXT DEFAULT NULL`.
- No existing DB26 production data exists.

Consequences:

```text
No column rename/copy migration is needed.
No metadata JSON content migration is needed.
The JSON keys schemaVersion / availability / reason / missing stay unchanged.
The 21 -> 26 and 25 -> 26 migrations simply add the new column name.
```

A local DB26 file from an unmerged development build is disposable test data. Do not add a
same-version merge or a v26 -> v26 migration. Recreate or backup/replace that file; normal public
upgrades come from DB21 or DB25.

## 3. Exact edits

### 3.1 DB PR

#### Entity

File:

```text
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/entities/InstalledAppEntity.kt
```

Change:

```kotlin
val updateMetadataJson: String? = null
```

to:

```kotlin
val updateCheckMetadataJson: String? = null
```

The property and the Room column name are intentionally identical today. Keep the same default
`@ColumnInfo(defaultValue = "NULL")`.

#### Migrations

File:

```text
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/migrations/MIGRATION_21_26.kt
```

Replace the add-column SQL:

```sql
ALTER TABLE installed_apps ADD COLUMN updateCheckMetadataJson TEXT DEFAULT NULL
```

File:

```text
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/migrations/MIGRATION_25_26.kt
```

Change both the existence check and the add-column SQL:

```kotlin
if (!connection.hasColumn("installed_apps", "updateCheckMetadataJson")) {
    connection.execSQL(
        "ALTER TABLE installed_apps ADD COLUMN updateCheckMetadataJson TEXT DEFAULT NULL",
    )
}
```

Update the migration comment from "metadata column" to "update-check metadata column".

Do not edit `MIGRATION_FENCE.kt` for this rename. Its table rebuild reads `PRAGMA table_info` and
copies every retained column by name, so it picks up the new name automatically.

#### Schema export

Generate `core/data/schemas/zed.rainxch.core.data.local.db.AppDatabase/26.json` with KSP. Do not
hand-edit the identity hash.

The exported JSON must show:

```text
fieldPath: updateCheckMetadataJson
columnName: updateCheckMetadataJson
createSql: `updateCheckMetadataJson` TEXT DEFAULT NULL
```

`AppDatabase` stays at version 26. This is an unreleased schema-shape correction, not a new version.

#### DAO SQL

File:

```text
core/data/src/commonMain/kotlin/zed/rainxch/core/data/local/db/dao/InstalledAppDao.kt
```

Rename every parameter, named bind, SET clause, CASE expression and NULL clear from
`updateMetadataJson` to `updateCheckMetadataJson`, including:

- full-row insert binding
- `updateApp(...)` SET
- `clearUpdateMetadata` SET and parameter
- `clearUpdateFlagKeepBaseline` CASE
- `setSkippedReleaseTag` CASE
- `updateInstalledVersion` CASE

Recommended symbol alignment in the same change:

```text
clearUpdateMetadata -> clearUpdateCheckMetadata
```

This keeps the DAO verb and the column concept aligned. It is a code-only rename with no SQL semantic
change.

#### DB tests and fixtures

Files:

```text
core/data/src/jvmTest/kotlin/zed/rainxch/core/data/local/db/AppDatabaseMigrationTest.kt
core/data/src/jvmTest/kotlin/zed/rainxch/core/data/local/db/compat/JvmDatabaseTargetFactoryTest.kt
core/data/src/jvmTest/kotlin/zed/rainxch/core/data/local/db/DatabaseTestFixtures.kt
```

Update property access and column assertions. Add or strengthen:

```text
26.json contains updateCheckMetadataJson, not updateMetadataJson
migration 21 -> 26 creates updateCheckMetadataJson
migration 25 -> 26 creates updateCheckMetadataJson
old metadata is NULL after migration
full migration chain does not contain the old column
```

`DatabaseSchemaContractTest` should continue to validate against the exported `26.json`; change any
literal column-list expectation only if it is present.

### 3.2 Main PR

Files with direct field access:

```text
core/data/src/commonMain/kotlin/zed/rainxch/core/data/update/UpdateStore.kt
core/data/src/commonMain/kotlin/zed/rainxch/core/data/update/UpdateGateway.kt
core/data/src/commonMain/kotlin/zed/rainxch/core/data/repository/InstalledAppsRepositoryImpl.kt
core/data/src/jvmTest/kotlin/zed/rainxch/core/data/update/UpdateStoreTest.kt
core/data/src/jvmTest/kotlin/zed/rainxch/core/data/repository/InstalledAppsUpdateCheckWindowTest.kt
```

Mechanical rename only:

```text
row.updateMetadataJson        -> row.updateCheckMetadataJson
app.updateMetadataJson        -> app.updateCheckMetadataJson
updateMetadataJson = ...      -> updateCheckMetadataJson = ...
```

Do not change:

```text
UpdateMetadataCodec JSON payload keys
schemaVersion
availability / reason / missing values
UpdateCheckResult type
updateMetadataJson content semantics
```

Recommended code-symbol alignment, separate from the column rename:

```text
UpdateMetadataCodec        -> UpdateCheckMetadataCodec
UpdateMetadataCodecTest    -> UpdateCheckMetadataCodecTest
UpdateMetadata.kt          -> UpdateCheckMetadata.kt
UPDATE_METADATA_SCHEMA_VERSION -> UPDATE_CHECK_METADATA_SCHEMA_VERSION
```

This is optional for the DB26 schema change. Decide it together so the codec name does not remain
the only generic "metadata" concept in the update path.

### 3.3 Documentation

Update current references, not archives or historical OCR reports:

```text
komi-state/js-source-contract.md
komi-state/internal-docs/update-evidence-refactor.md
komi-state/internal-docs/update-naming.md
komi-state/update-extensibility.md
komi-state/pr-b-main-body.md
komi-state/main-pr-body.md
```

Historical files under `komi-state/archive/` and point-in-time reports such as
`ocr-verification-report.md` are not rewritten. If a review report is reissued, use the new name in
the new report only.

Do not alter the persisted JSON wire contract. The JS contract's "storage field not exposed"
example should change to `updateCheckMetadataJson`; the reason strings remain legacy storage values
until an explicit metadata migration.

## 4. What does not change

```text
DB version:             remains 26
DB21 baseline:          unchanged
DB25 local path:        unchanged except the added column name
update_fences:          unchanged
revision:               unchanged
boundAt:                unchanged
pendingInstallStartedAt: unchanged
pendingInstallVersionCode: unchanged
detectAssetRebuildsInRelease: unchanged
metadata JSON keys:     unchanged
UpdateAvailability / UpdateReason / EvidenceGap: unchanged
```

No DB27 table, JS runtime, repository update, subscription, handler, or UI work is part of this
change.

## 5. Validation

### DB PR gates

```text
spotlessApply
spotlessCheck
compileKotlinJvm
compileAndroidMain
detekt
:core:domain:jvmTest
:core:data:jvmTest
:konsist-test:test
:androidApp:assembleDebug
```

Test evidence:

```text
21 -> 26 migration creates the new column
25 -> 26 migration creates the new column
25 -> 26 fence rebuild preserves all old columns and drops updateStateRevision
21 -> 26 and 25 -> 26 leave metadata NULL
26.json column and field path are new
old token count in production/test source is zero
```

### Main PR gates

Run the full JVM test set, `detekt`, `:androidApp:assembleDebug`, `:konsist-test:test`, and
`stabilityCheck` on the rebased Main branch. Confirm:

```text
DB PR is still an ancestor of Main PR
Main diff does not add schema/migration files
UpdateStore/UpdateGateway behavior tests still pass
metadata codec round-trip unchanged
```

### Search checks

In active source and schema:

```text
git grep -n "updateMetadataJson" -- core androidApp composeApp feature
expected: no matches
```

Allowed remaining references:

```text
komi-state/archive/
historical OCR reports
historical PR comments
```

## 6. PR and branch workflow

Because both PRs are open and unmerged:

1. Apply the DB edit on `db/pr` as a separate commit:

```text
refactor(db): name the update-check metadata column explicitly
```

2. Regenerate `26.json` and rerun the DB gate.
3. Rebase `pr/main-update` onto the new `db/pr` commit, then apply the Main edits.
4. Keep the stack relationship:

```text
db/pr
  -> pr/main-update
```

5. Update the PR bodies only after both gates pass.
6. Do not create a new DB version or a v26 -> v26 migration.
7. Do not mix this with DB27 `app_source_bindings` work.

Applied in the fork stack. The upstream PRs stay open and untouched.

## 7. Checklist

- [x] Decide whether `UpdateMetadataCodec` is renamed in the same change.
- [x] Rename entity property.
- [x] Update DAO parameters and SQL.
- [x] Update 21 -> 26 migration.
- [x] Update 25 -> 26 migration.
- [x] Regenerate 26.json.
- [x] Update DB tests and fixtures.
- [x] Update Main field access and tests.
- [x] Update current design/PR body references.
- [x] Search old token in production/test/schema.
- [x] Run DB gate.
- [x] Rebase Main and run combined gate.
- [x] Update fork PR #3/#4/#5 bodies.


