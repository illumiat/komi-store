package zed.rainxch.core.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import zed.rainxch.core.data.local.db.entities.TranslationCacheEntity

@Dao
interface TranslationCacheDao {
    @Query(
        "SELECT * FROM translation_cache " +
            "WHERE textHash = :textHash AND targetLang = :targetLang AND provider = :provider LIMIT 1",
    )
    suspend fun get(
        textHash: String,
        targetLang: String,
        provider: String,
    ): TranslationCacheEntity?

    @Query(
        "SELECT * FROM translation_cache " +
            "WHERE textHash IN (:hashes) AND targetLang = :targetLang AND provider = :provider",
    )
    suspend fun getBatch(
        hashes: List<String>,
        targetLang: String,
        provider: String,
    ): List<TranslationCacheEntity>

    @Upsert
    suspend fun upsert(entity: TranslationCacheEntity)

    @Upsert
    suspend fun upsertAll(entities: List<TranslationCacheEntity>)

    @Query(
        "DELETE FROM translation_cache WHERE rowid NOT IN (" +
            "SELECT rowid FROM translation_cache ORDER BY updatedAt DESC LIMIT :maxEntries" +
            ")",
    )
    suspend fun trimToMaxEntries(maxEntries: Int = DEFAULT_MAX_ENTRIES)

    @Query("DELETE FROM translation_cache")
    suspend fun clearAll()

    companion object {
        const val DEFAULT_MAX_ENTRIES = 2_000
    }
}
