package zed.rainxch.tweaks.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import zed.rainxch.core.domain.model.settings.AppLanguages
import zed.rainxch.core.presentation.components.adaptive.KomiMasterDetailLayout
import zed.rainxch.core.presentation.components.adaptive.defaultMasterColumnWidth
import zed.rainxch.core.presentation.components.bars.KomiTopBar
import zed.rainxch.core.presentation.components.buttons.KomiIconButton
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.overlays.rememberKomiToastState
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.personality.manga.decoration.hardShadow
import zed.rainxch.core.presentation.personality.utils.PersonalityPreview
import zed.rainxch.core.presentation.utils.rememberNotificationPermissionRequester
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.language_follow_system
import zed.rainxch.githubstore.core.presentation.res.navigate_back
import zed.rainxch.githubstore.core.presentation.res.tweaks_title
import zed.rainxch.tweaks.presentation.components.TweaksSearchField
import zed.rainxch.tweaks.presentation.components.desktop.DesktopSection
import zed.rainxch.tweaks.presentation.components.sections.connectivitySection
import zed.rainxch.tweaks.presentation.components.sections.installsSection
import zed.rainxch.tweaks.presentation.components.sections.lookAndFeelSection
import zed.rainxch.tweaks.presentation.components.sections.storageAndDiagnosticsSection
import zed.rainxch.tweaks.presentation.components.sections.translationSection
import zed.rainxch.tweaks.presentation.components.shell.SettingsDrillRow
import zed.rainxch.tweaks.presentation.components.shell.SettingsGroup
import zed.rainxch.tweaks.presentation.components.shell.TweaksDecorSlot
import zed.rainxch.tweaks.presentation.components.shell.tweaksKicker

private val TWEAKS_TWO_PANE_MIN_CANVAS_WIDTH = 612.dp
private val TWEAKS_STAGE_MAX_WIDTH = 760.dp

private fun TweaksAction.enablesBackgroundUpdates(): Boolean =
    when (this) {
        is TweaksAction.OnUpdateCheckEnabledToggled -> enabled
        is TweaksAction.OnAutoUpdateToggled -> enabled
        else -> false
    }

@Composable
fun TweaksRoot(
    onNavigateBack: () -> Unit,
    onNavigateToHostTokens: () -> Unit,
    onNavigateToMirrorPicker: () -> Unit,
    onNavigateToSkippedUpdates: () -> Unit,
    onNavigateToHiddenRepositories: () -> Unit,
    onNavigateToDiagnostics: () -> Unit = {},
    viewModel: TweaksViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toastState = rememberKomiToastState()
    val coroutineScope = rememberCoroutineScope()
    val requestNotificationPermission = rememberNotificationPermissionRequester()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onAction(TweaksAction.OnRefreshCacheSize)
        viewModel.onAction(TweaksAction.OnReevaluateBatteryOptimizationCard)
        viewModel.onAction(TweaksAction.OnRefreshDownloadDirectoryStatus)
    }

    ObserveTweaksEvents(viewModel, toastState, coroutineScope)

    val currentLanguageLabel =
        state.selectedAppLanguage
            ?.let { tag -> AppLanguages.ALL.firstOrNull { it.tag == tag }?.displayName }
            ?: stringResource(Res.string.language_follow_system)

    val dispatchAction: (TweaksAction) -> Unit = { action ->
        if (action.enablesBackgroundUpdates()) requestNotificationPermission()
        viewModel.onAction(action)
    }
    val matchingSections = filterTweaksSections(state.searchQuery)
    val renderSection: @Composable ColumnScope.(DesktopSection, Boolean) -> Unit = { section, showHead ->
        RenderTweaksSection(
            section = section,
            state = state,
            currentLanguageLabel = currentLanguageLabel,
            onAction = dispatchAction,
            onNavigateToMirrorPicker = onNavigateToMirrorPicker,
            onNavigateToHostTokens = onNavigateToHostTokens,
            onNavigateToSkippedUpdates = onNavigateToSkippedUpdates,
            onNavigateToHiddenRepositories = onNavigateToHiddenRepositories,
            onNavigateToDiagnostics = onNavigateToDiagnostics,
            showHead = showHead,
        )
    }

    KomiScaffold(toastState = toastState) { innerPadding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            val isTwoPane = maxWidth >= TWEAKS_TWO_PANE_MIN_CANVAS_WIDTH
            KomiMasterDetailLayout(
                activeDetailKey = if (isTwoPane) state.desktopSection else state.mobileSelectedSection,
                onBackFromDetail = {
                    if (!isTwoPane && state.mobileSelectedSection != null) {
                        viewModel.onAction(TweaksAction.OnMobileSectionSelected(null))
                    } else {
                        onNavigateBack()
                    }
                },
                minCanvasWidth = TWEAKS_TWO_PANE_MIN_CANVAS_WIDTH,
                masterWidthFor = ::defaultMasterColumnWidth,
                masterPane = {
                    if (isTwoPane) {
                        TwoPaneDirectory(
                            state = state,
                            currentLanguageLabel = currentLanguageLabel,
                            onNavigateBack = onNavigateBack,
                            onSearchChange = { viewModel.onAction(TweaksAction.OnSearchQueryChanged(it)) },
                            onSelectSection = { viewModel.onAction(TweaksAction.OnDesktopSectionSelected(it)) },
                        )
                    } else {
                        CompactCategoryHome(
                            state = state,
                            currentLanguageLabel = currentLanguageLabel,
                            matchingSections = matchingSections,
                            onNavigateBack = onNavigateBack,
                            onSearchChange = { viewModel.onAction(TweaksAction.OnSearchQueryChanged(it)) },
                            onSelectCategory = { viewModel.onAction(TweaksAction.OnMobileSectionSelected(it)) },
                            renderSection = { renderSection(it, true) },
                        )
                    }
                },
                detailPane = { selectedSection ->
                    TweaksDetailPane(
                        isTwoPane = isTwoPane,
                        selectedSection = selectedSection,
                        query = state.searchQuery.trim(),
                        matchingSections = matchingSections,
                        onBack = { viewModel.onAction(TweaksAction.OnMobileSectionSelected(null)) },
                        renderSection = renderSection,
                    )
                },
            )
        }
    }

    TweaksDialogs(state, viewModel::onAction, toastState, coroutineScope)
}

@Composable
private fun TweaksDetailPane(
    isTwoPane: Boolean,
    selectedSection: DesktopSection,
    query: String,
    matchingSections: List<DesktopSection>,
    onBack: () -> Unit,
    renderSection: @Composable ColumnScope.(DesktopSection, Boolean) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (!isTwoPane) {
            KomiTopBar(title = tweaksSectionTitle(selectedSection), onBack = onBack)
        }
        Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            KomiStageRail(
                maxWidth = TWEAKS_STAGE_MAX_WIDTH,
                horizontalPadding = if (isTwoPane) 24.dp else 16.dp,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (isTwoPane && query.isNotBlank()) {
                        if (matchingSections.isEmpty()) {
                            KomiText(
                                text = "未找到匹配的设置项",
                                role = KomiTextRole.Body,
                                color = LocalPersonality.current.colors.onSurfaceVariant,
                            )
                        } else {
                            matchingSections.forEach { section -> renderSection(section, true) }
                        }
                    } else {
                        renderSection(selectedSection, isTwoPane)
                    }
                    tweaksKicker(TweaksDecorSlot.Footer)?.let { footer ->
                        KomiText(
                            text = footer,
                            role = KomiTextRole.Caption,
                            color = LocalPersonality.current.colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TwoPaneDirectory(
    state: TweaksState,
    currentLanguageLabel: String,
    onNavigateBack: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectSection: (DesktopSection) -> Unit,
) {
    val colors = LocalPersonality.current.colors
    val isManga = LocalPersonality.current is MangaPersonality
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(colors.surface)
                .drawBehind {
                    val stroke = (if (isManga) 2.dp else 1.dp).toPx()
                    drawLine(
                        color = if (isManga) colors.outline else colors.outlineVariant,
                        start = Offset(size.width - stroke / 2f, 0f),
                        end = Offset(size.width - stroke / 2f, size.height),
                        strokeWidth = stroke,
                    )
                }.padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            KomiIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(Res.string.navigate_back),
                onClick = onNavigateBack,
            )
            KomiText(
                text = stringResource(Res.string.tweaks_title),
                role = KomiTextRole.ScreenTitle,
                color = colors.onSurface,
            )
        }
        TweaksSearchField(
            query = state.searchQuery,
            onQueryChange = onSearchChange,
            onClear = { onSearchChange("") },
        )
        DesktopSection.entries.forEach { entry ->
            DirectoryRow(
                title = tweaksSectionTitle(entry),
                subtitle = tweaksSectionSummary(entry, state, currentLanguageLabel),
                active = state.searchQuery.isBlank() && state.desktopSection == entry,
                onClick = {
                    onSearchChange("")
                    onSelectSection(entry)
                },
            )
        }
    }
}

@Composable
private fun DirectoryRow(
    title: String,
    subtitle: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalPersonality.current.colors
    val isManga = LocalPersonality.current is MangaPersonality
    val shape = RoundedCornerShape(LocalPersonality.current.shape.cornerSmall)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .then(
                    if (active) {
                        if (isManga) {
                            Modifier
                                .hardShadow(DpOffset(2.dp, 2.dp), colors.shadow, shape)
                                .background(colors.primary, shape)
                                .border(2.dp, colors.outline, shape)
                        } else {
                            Modifier.background(colors.primary, shape)
                        }
                    } else {
                        Modifier
                    },
                ).clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        KomiText(
            text = title,
            role = KomiTextRole.Label,
            color = if (active) colors.onPrimary else colors.onSurface,
        )
        KomiText(
            text = subtitle,
            role = KomiTextRole.Caption,
            color = if (active) colors.onPrimary else colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun CompactCategoryHome(
    state: TweaksState,
    currentLanguageLabel: String,
    matchingSections: List<DesktopSection>,
    onNavigateBack: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectCategory: (DesktopSection) -> Unit,
    renderSection: @Composable ColumnScope.(DesktopSection) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        KomiTopBar(
            title = stringResource(Res.string.tweaks_title),
            titleAccent = tweaksKicker(TweaksDecorSlot.Settings),
            onBack = onNavigateBack,
        )
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TweaksSearchField(
                query = state.searchQuery,
                onQueryChange = onSearchChange,
                onClear = { onSearchChange("") },
            )
            if (state.searchQuery.isNotBlank()) {
                if (matchingSections.isEmpty()) {
                    KomiText(
                        text = "未找到匹配的设置项",
                        role = KomiTextRole.Body,
                        color = LocalPersonality.current.colors.onSurfaceVariant,
                    )
                } else {
                    matchingSections.forEach { section -> renderSection(section) }
                }
            } else {
                SettingsGroup {
                    DesktopSection.entries.forEachIndexed { index, section ->
                        SettingsDrillRow(
                            title = tweaksSectionTitle(section),
                            subtitle = tweaksSectionSummary(section, state, currentLanguageLabel),
                            last = index == DesktopSection.entries.lastIndex,
                            onClick = { onSelectCategory(section) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ColumnScope.RenderTweaksSection(
    section: DesktopSection,
    state: TweaksState,
    currentLanguageLabel: String,
    onAction: (TweaksAction) -> Unit,
    onNavigateToMirrorPicker: () -> Unit,
    onNavigateToHostTokens: () -> Unit,
    onNavigateToSkippedUpdates: () -> Unit,
    onNavigateToHiddenRepositories: () -> Unit,
    onNavigateToDiagnostics: () -> Unit,
    showHead: Boolean = true,
) {
    when (section) {
        DesktopSection.LOOK ->
            lookAndFeelSection(
                state = state,
                onAction = onAction,
                personality = state.selectedPersonality,
                accent = state.selectedAccent,
                onPersonalitySelected = { onAction(TweaksAction.OnPersonalitySelected(it)) },
                onAccentSelected = { onAction(TweaksAction.OnAccentSelected(it)) },
                currentLanguageLabel = currentLanguageLabel,
                onOpenLanguage = { onAction(TweaksAction.OnLanguagePickerOpen) },
                onNavigateToHiddenRepositories = onNavigateToHiddenRepositories,
                showHead = showHead,
            )

        DesktopSection.CONNECTIVITY ->
            connectivitySection(
                state = state,
                onAction = onAction,
                onNavigateToMirrorPicker = onNavigateToMirrorPicker,
                onNavigateToHostTokens = onNavigateToHostTokens,
                showHead = showHead,
            )

        DesktopSection.INSTALLS ->
            installsSection(
                state = state,
                onAction = onAction,
                onNavigateToSkippedUpdates = onNavigateToSkippedUpdates,
                showHead = showHead,
            )

        DesktopSection.TRANSLATION ->
            translationSection(
                state = state,
                onAction = onAction,
                showHead = showHead,
            )

        DesktopSection.STORAGE ->
            storageAndDiagnosticsSection(
                state = state,
                onAction = onAction,
                onNavigateToDiagnostics = onNavigateToDiagnostics,
                onOpenFeedback = { onAction(TweaksAction.OnFeedbackClick) },
                showHead = showHead,
            )
    }
}

@Preview
@Composable
private fun TweaksRootPreview() {
    PersonalityPreview {
        Spacer(Modifier.height(0.dp))
    }
}
