package zed.rainxch.details.presentation.whatsnew

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import zed.rainxch.core.domain.model.settings.SupportedTranslationLanguage
import zed.rainxch.core.domain.model.settings.SupportedTranslationLanguages
import zed.rainxch.details.presentation.model.TranslationState
import zed.rainxch.details.presentation.model.WhatsNewReleaseUi

data class DetailsWhatsNewState(
    val isLoading: Boolean = true,
    val repoName: String = "",
    val releases: ImmutableList<WhatsNewReleaseUi> = persistentListOf(),
    val errorMessage: String? = null,
    val deviceLanguageCode: String = "en",
    val translation: TranslationState = TranslationState(),
    val isLanguagePickerVisible: Boolean = false,
    val languagePickerQuery: String = "",
    val filteredLanguages: ImmutableList<SupportedTranslationLanguage> = SupportedTranslationLanguages.all.toImmutableList(),
)
