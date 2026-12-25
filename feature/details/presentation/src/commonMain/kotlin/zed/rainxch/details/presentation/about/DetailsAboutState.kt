package zed.rainxch.details.presentation.about

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import zed.rainxch.core.domain.model.settings.SupportedTranslationLanguage
import zed.rainxch.core.domain.model.settings.SupportedTranslationLanguages
import zed.rainxch.details.presentation.model.TranslationState

data class DetailsAboutState(
    val isLoading: Boolean = true,
    val repoName: String = "",
    val readmeMarkdown: String = "",
    val displayedMarkdown: String = "",
    val readmeLanguage: String? = null,
    val errorMessage: String? = null,
    val deviceLanguageCode: String = "en",
    val translation: TranslationState = TranslationState(),
    val isLanguagePickerVisible: Boolean = false,
    val languagePickerQuery: String = "",
    val filteredLanguages: ImmutableList<SupportedTranslationLanguage> = SupportedTranslationLanguages.all.toImmutableList(),
)
