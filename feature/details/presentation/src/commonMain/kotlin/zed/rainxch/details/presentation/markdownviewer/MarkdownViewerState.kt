package zed.rainxch.details.presentation.markdownviewer

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import zed.rainxch.core.domain.model.settings.SupportedTranslationLanguage
import zed.rainxch.core.domain.model.settings.SupportedTranslationLanguages
import zed.rainxch.core.presentation.components.markdown.MarkdownRenderBlock
import zed.rainxch.details.presentation.model.TranslationState

data class MarkdownViewerState(
    val url: String = "",
    val filename: String = "",
    val isLoading: Boolean = false,
    val markdown: String = "",
    val markdownChunks: ImmutableList<MarkdownRenderBlock> = persistentListOf(),
    val isReadyToRender: Boolean = false,
    val errorMessage: String? = null,
    val translation: TranslationState = TranslationState(),
    val isLanguagePickerVisible: Boolean = false,
    val languagePickerQuery: String = "",
    val filteredLanguages: ImmutableList<SupportedTranslationLanguage> = SupportedTranslationLanguages.all.toImmutableList(),
    val deviceLanguageCode: String = "en",
)
