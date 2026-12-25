package zed.rainxch.core.data.local.db.compat

private const val LAST_CONTIGUOUS_MIGRATION_VERSION = 21
private const val LAST_SHIPPED_PRE_27_VERSION = 26
private const val VERSION_27 = 27

internal val DEFAULT_MIGRATABLE_VERSIONS: Set<Int> =
    (1..LAST_CONTIGUOUS_MIGRATION_VERSION).toSet() + setOf(25, LAST_SHIPPED_PRE_27_VERSION, VERSION_27)

internal class DatabaseSchema(
    val version: Int,
    val contract: TableContract,
    val migratableFromVersions: Set<Int> = DEFAULT_MIGRATABLE_VERSIONS,
) {
    companion object {
        val CURRENT = DatabaseSchema(CURRENT_SCHEMA_VERSION, DB28_CONTRACT)
    }
}
