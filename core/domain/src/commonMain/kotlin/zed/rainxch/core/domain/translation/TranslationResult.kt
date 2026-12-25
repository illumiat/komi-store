package zed.rainxch.core.domain.translation

data class TranslationResult(
    val translatedText: String,
    val detectedSourceLanguage: String?,
)
