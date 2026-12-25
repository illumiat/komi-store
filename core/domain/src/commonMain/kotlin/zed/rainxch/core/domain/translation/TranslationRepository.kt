package zed.rainxch.core.domain.translation

import zed.rainxch.core.domain.scheduling.RequestResidency

interface TranslationRepository {
    suspend fun translate(
        text: String,
        targetLanguage: String,
        sourceLanguage: String = "auto",
    ): TranslationResult

    suspend fun translateShortBatch(
        textsByKey: Map<String, String>,
        targetLanguage: String,
        residency: RequestResidency = RequestResidency.Unspecified,
    ): Map<String, String> = emptyMap()

    suspend fun clearCache() = Unit

    fun getDeviceLanguageCode(): String
}
