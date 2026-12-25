package zed.rainxch.core.data.local.db.entities

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "translation_cache",
    primaryKeys = ["textHash", "targetLang", "provider"],
    indices = [Index(value = ["updatedAt"])],
)
data class TranslationCacheEntity(
    val textHash: String,
    val targetLang: String,
    val provider: String,
    val translatedText: String,
    val detectedSourceLang: String?,
    val updatedAt: Long,
)
