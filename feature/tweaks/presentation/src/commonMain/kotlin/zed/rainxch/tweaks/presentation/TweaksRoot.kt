package zed.rainxch.tweaks.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import zed.rainxch.core.domain.model.settings.AppLanguages
import zed.rainxch.core.presentation.components.adaptive.ADAPTIVE_RAIL_DIVIDER_CLASSIC
import zed.rainxch.core.presentation.components.adaptive.ADAPTIVE_RAIL_DIVIDER_MANGA
import zed.rainxch.core.presentation.components.adaptive.KomiMasterDetailLayout
import zed.rainxch.core.presentation.components.adaptive.defaultMasterColumnWidth
import zed.rainxch.core.presentation.components.adaptive.workspaceCanvasWidthFor
import zed.rainxch.core.presentation.components.bars.KomiTopBar
import zed.rainxch.core.presentation.components.buttons.KomiIconButton
import zed.rainxch.core.presentation.components.icon.KomiIcon
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.overlays.rememberKomiToastState
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.layout.withoutBottom
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.personality.Personality
import zed.rainxch.core.presentation.personality.manga.decoration.hardShadow
import zed.rainxch.core.presentation.personality.utils.PersonalityPreview
import zed.rainxch.core.presentation.utils.rememberNotificationPermissionRequester
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.language_follow_system
import zed.rainxch.githubstore.core.presentation.res.navigate_back
import zed.rainxch.githubstore.core.presentation.res.tweaks_search_empty
import zed.rainxch.githubstore.core.presentation.res.tweaks_title
import zed.rainxch.tweaks.presentation.components.TweaksSearchField
import zed.rainxch.tweaks.presentation.components.desktop.DesktopSection
import zed.rainxch.tweaks.presentation.components.sections.connectivitySection
import zed.rainxch.tweaks.presentation.components.sections.installsSection
import zed.rainxch.tweaks.presentation.components.sections.lookAndFeelSection
import zed.rainxch.tweaks.presentation.components.sections.storageAndDiagnosticsSection
import zed.rainxch.tweaks.presentation.components.sections.translationSection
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

@Suppress("LongMethod")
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
    val narrowListState = rememberLazyListState()
    val personality = LocalPersonality.current
    val dividerWidth = if (personality is MangaPersonality) ADAPTIVE_RAIL_DIVIDER_MANGA else ADAPTIVE_RAIL_DIVIDER_CLASSIC
    val canvasWidth = workspaceCanvasWidthFor(LocalWindowInfo.current.containerDpSize.width, dividerWidth)
    val isTwoPane = canvasWidth >= TWEAKS_TWO_PANE_MIN_CANVAS_WIDTH

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onAction(TweaksAction.OnRefreshCacheSize)
        viewModel.onAction(TweaksAction.OnReevaluateBatteryOptimizationCard)
        viewModel.onAction(TweaksAction.OnRefreshDownloadDirectoryStatus)
    }

    ObserveTweaksEvents(
        viewModel = viewModel,
        toastState = toastState,
        coroutineScope = coroutineScope,
        onScrollToConnectivity = {
            if (!isTwoPane) {
                coroutineScope.launch {
                    val idx = DesktopSection.entries.indexOf(DesktopSection.CONNECTIVITY)
                    if (idx >= 0) narrowListState.animateScrollToItem(idx + 1)
                }
            }
        },
    )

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

    KomiScaffold(
        topBar =
            if (isTwoPane) {
                null
            } else {
                {
                    KomiTopBar(
                        title = stringResource(Res.string.tweaks_title),
                        titleAccent = tweaksKicker(TweaksDecorSlot.Settings),
                        onBack = onNavigateBack,
                    )
                }
            },
        toastState = toastState,
    ) { innerPadding ->
        val bottomInset = innerPadding.calculateBottomPadding()
        if (isTwoPane) {
            KomiMasterDetailLayout(
                activeDetailKey = state.desktopSection,
                onBackFromDetail = onNavigateBack,
                minCanvasWidth = TWEAKS_TWO_PANE_MIN_CANVAS_WIDTH,
                masterWidthFor = ::defaultMasterColumnWidth,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding.withoutBottom())
                        .consumeWindowInsets(innerPadding.withoutBottom()),
                masterPane = {
                    TwoPaneDirectory(
                        state = state,
                        currentLanguageLabel = currentLanguageLabel,
                        onNavigateBack = onNavigateBack,
                        onSearchChange = { viewModel.onAction(TweaksAction.OnSearchQueryChanged(it)) },
                        onSelectSection = { viewModel.onAction(TweaksAction.OnDesktopSectionSelected(it)) },
                        bottomInset = bottomInset,
                    )
                },
                detailPane = { selectedSection ->
                    TweaksDetailPane(
                        selectedSection = selectedSection,
                        query = state.searchQuery.trim(),
                        matchingSections = matchingSections,
                        renderSection = renderSection,
                        bottomInset = bottomInset,
                    )
                },
            )
        } else {
            val sectionsToShow =
                if (state.searchQuery.isBlank()) DesktopSection.entries else matchingSections
            LazyColumn(
                state = narrowListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = innerPadding.calculateTopPadding() + 8.dp,
                        bottom = innerPadding.calculateBottomPadding() + 24.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "tweaks_search") {
                    TweaksSearchField(
                        query = state.searchQuery,
                        onQueryChange = { viewModel.onAction(TweaksAction.OnSearchQueryChanged(it)) },
                        onClear = { viewModel.onAction(TweaksAction.OnSearchQueryChanged("")) },
                    )
                }
                if (state.searchQuery.isNotBlank() && sectionsToShow.isEmpty()) {
                    item(key = "tweaks_empty") {
                        KomiText(
                            text = stringResource(Res.string.tweaks_search_empty, state.searchQuery),
                            role = KomiTextRole.Body,
                            color = LocalPersonality.current.colors.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                } else {
                    items(items = sectionsToShow, key = { it.name }) { section ->
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            renderSection(section, true)
                        }
                    }
                }
                item(key = "tweaks_footer") {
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

    TweaksDialogs(state, viewModel::onAction, toastState, coroutineScope)
}

@Composable
private fun TweaksDetailPane(
    selectedSection: DesktopSection,
    query: String,
    matchingSections: List<DesktopSection>,
    renderSection: @Composable ColumnScope.(DesktopSection, Boolean) -> Unit,
    bottomInset: androidx.compose.ui.unit.Dp,
) {
    Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        KomiStageRail(
            maxWidth = TWEAKS_STAGE_MAX_WIDTH,
            horizontalPadding = 16.dp,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp + bottomInset),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (query.isNotBlank()) {
                    if (matchingSections.isEmpty()) {
                        KomiText(
                            text = stringResource(Res.string.tweaks_search_empty, query),
                            role = KomiTextRole.Body,
                            color = LocalPersonality.current.colors.onSurfaceVariant,
                        )
                    } else {
                        matchingSections.forEach { section -> renderSection(section, true) }
                    }
                } else {
                    renderSection(selectedSection, true)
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

@Composable
private fun TwoPaneDirectory(
    state: TweaksState,
    currentLanguageLabel: String,
    onNavigateBack: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectSection: (DesktopSection) -> Unit,
    bottomInset: androidx.compose.ui.unit.Dp,
) {
    val colors = LocalPersonality.current.colors
    val isManga = LocalPersonality.current is MangaPersonality
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(colors.shellTray)
                .drawBehind {
                    val stroke = (if (isManga) 2.dp else 1.dp).toPx()
                    drawLine(
                        color = if (isManga) colors.outline else colors.outlineVariant,
                        start = Offset(size.width - stroke / 2f, 0f),
                        end = Offset(size.width - stroke / 2f, size.height),
                        strokeWidth = stroke,
                    )
                }.padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 14.dp + bottomInset),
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
                section = entry,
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
    section: DesktopSection,
    title: String,
    subtitle: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val personality = LocalPersonality.current
    val style = resolveDirectoryRowStyle(personality, active)

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(style.rowShape)
                .then(style.rowModifier)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(40.dp)
                    .clip(style.badgeShape)
                    .background(style.badgeBg),
            contentAlignment = Alignment.Center,
        ) {
            KomiIcon(
                imageVector = tweaksSectionIcon(section),
                contentDescription = null,
                tint = style.badgeTint,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            KomiText(
                text = title,
                role = KomiTextRole.Label,
                color = style.titleColor,
                maxLines = 1,
            )
            KomiText(
                text = subtitle,
                role = KomiTextRole.Caption,
                color = style.subtitleColor,
                maxLines = 1,
            )
        }
    }
}

private data class DirectoryRowStyle(
    val rowShape: Shape,
    val badgeShape: Shape,
    val rowModifier: Modifier,
    val badgeBg: Color,
    val badgeTint: Color,
    val titleColor: Color,
    val subtitleColor: Color,
)

private fun resolveDirectoryRowStyle(
    personality: Personality,
    active: Boolean,
): DirectoryRowStyle {
    val colors = personality.colors
    return when (personality) {
        is MangaPersonality -> {
            val shape = RoundedCornerShape(personality.shape.cornerSmall)
            val rowMod =
                if (active) {
                    Modifier
                        .hardShadow(DpOffset(2.dp, 2.dp), colors.shadow, shape)
                        .background(colors.primary, shape)
                        .border(2.dp, colors.outline, shape)
                } else {
                    Modifier
                }
            DirectoryRowStyle(
                rowShape = shape,
                badgeShape = shape,
                rowModifier = rowMod,
                badgeBg = if (active) colors.onPrimary else colors.background,
                badgeTint = if (active) colors.primary else colors.onSurface,
                titleColor = if (active) colors.onPrimary else colors.onSurface,
                subtitleColor = if (active) colors.onPrimary else colors.onSurfaceVariant,
            )
        }

        is ClassicPersonality -> {
            val shape = RoundedCornerShape(personality.shape.corner)
            val activeBg = personality.colorScheme.secondaryContainer
            val activeInk = personality.colorScheme.onSecondaryContainer
            DirectoryRowStyle(
                rowShape = shape,
                badgeShape = CircleShape,
                rowModifier = if (active) Modifier.background(activeBg, shape) else Modifier,
                badgeBg = colors.surfaceContainerHigh,
                badgeTint = if (active) activeInk else colors.onSurfaceVariant,
                titleColor = if (active) activeInk else colors.onSurface,
                subtitleColor = if (active) activeInk else colors.onSurfaceVariant,
            )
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
