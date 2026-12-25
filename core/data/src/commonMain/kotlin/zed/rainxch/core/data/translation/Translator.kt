package zed.rainxch.core.data.translation

import zed.rainxch.core.domain.translation.TranslationResult

internal interface Translator {
    suspend fun translate(
        text: String,
        targetLanguage: String,
        sourceLanguage: String,
    ): TranslationResult

    val maxChunkSize: Int
}

internal class TranslationProviderNotConfiguredException(
    message: String,
) : RuntimeException(message)

internal class TranslationUnsupportedLanguageException(
    message: String,
) : RuntimeException(message)

internal class TranslationRequestException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
