package zed.rainxch.core.presentation.components.scaffold

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import zed.rainxch.core.domain.model.appearance.ChromePlacement
import zed.rainxch.core.presentation.components.adaptive.rememberIsWideShell
import zed.rainxch.core.presentation.components.bars.HandTopBarToTabCard
import zed.rainxch.core.presentation.components.bars.KomiActionBar
import zed.rainxch.core.presentation.components.bars.KomiTabCard
import zed.rainxch.core.presentation.components.bars.LocalScaffoldChrome
import zed.rainxch.core.presentation.components.bars.LocalTabCardSlot
import zed.rainxch.core.presentation.components.bars.ScaffoldChrome
import zed.rainxch.core.presentation.components.bars.foldsTabCard
import zed.rainxch.core.presentation.components.bars.rememberScaffoldChrome
import zed.rainxch.core.presentation.components.bars.scrollsChrome
import zed.rainxch.core.presentation.components.bars.tabCardContentInsets
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.buttons.KomiIconButton
import zed.rainxch.core.presentation.components.overlays.KomiToastHost
import zed.rainxch.core.presentation.components.overlays.KomiToastState
import zed.rainxch.core.presentation.components.surfaces.KomiSurface
import zed.rainxch.core.presentation.components.surfaces.KomiSurfaceElevation
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalChromePlacement
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.personality.classicPersonality
import zed.rainxch.core.presentation.personality.manga.decoration.gridPaper
import zed.rainxch.core.presentation.personality.manga.decoration.screentoneFill
import zed.rainxch.core.presentation.personality.mangaPersonality
import zed.rainxch.core.presentation.personality.utils.PersonalityPreview
import zed.rainxch.core.presentation.spacing.Spacing

@Composable
fun KomiScaffold(
    modifier: Modifier = Modifier,
    topBar: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    floatingActionButton: (@Composable () -> Unit)? = null,
    toastState: KomiToastState? = null,
    overlay: (@Composable () -> Unit)? = null,
    grid: Boolean = true,
    screentone: Boolean = false,
    dividers: Boolean = true,
    content: @Composable (PaddingValues) -> Unit,
) {
    val colors = LocalPersonality.current.colors
    val isManga = LocalPersonality.current is MangaPersonality
    val isWideShell = rememberIsWideShell()
    val chromePlacement = LocalChromePlacement.current
    val inkDividers = isManga && dividers
    val isCompactClassic = !isManga && !isWideShell
    val isCompactBottomClassic = isCompactClassic && chromePlacement == ChromePlacement.BOTTOM
    val floatingPrimarySlot = LocalTabCardSlot.current?.takeIf { isCompactClassic }
    val tabCard = floatingPrimarySlot.takeIf { isCompactBottomClassic }
    val useBottomChrome = isCompactBottomClassic && tabCard == null && bottomBar == null
    val chrome = rememberScaffoldChrome(enabled = useBottomChrome)
    val scaffoldTopBar = topBar.takeIf { tabCard == null }
    val scaffoldFab = floatingActionButton.takeIf { tabCard == null }
    val fabInBar = chrome?.hasActionBar == true
    val layoutDirection = LocalLayoutDirection.current

    Box(modifier = modifier.fillMaxSize().scrollsChrome(chrome).foldsTabCard(tabCard)) {
        HandTopBarToTabCard(slot = tabCard, topBar = topBar)
        CompositionLocalProvider(LocalScaffoldChrome provides chrome) {
            Scaffold(
                containerColor = colors.stageCanvas,
                contentColor = colors.onBackground,
                contentWindowInsets = tabCardContentInsets(floatingPrimarySlot),
                topBar = {
                    scaffoldTopBar?.let { bar ->
                        Column {
                            bar()
                            if (inkDividers) HorizontalDivider(thickness = 3.dp, color = colors.outline)
                        }
                    }
                },
                bottomBar = {
                    bottomBar?.let { bar ->
                        Column {
                            if (inkDividers) HorizontalDivider(thickness = 3.dp, color = colors.outline)
                            bar()
                        }
                    }
                },
                floatingActionButton = { if (!fabInBar) scaffoldFab?.invoke() },
            ) { innerPadding ->
                val contentPadding = resolveContentPadding(innerPadding, fabInBar, layoutDirection)
                Box(modifier = Modifier.fillMaxSize()) {
                    if (isManga) {
                        MangaScaffoldDecorations(grid = grid, screentone = screentone)
                    }
                    content(contentPadding)
                    chrome?.let {
                        FloatingActionBar(
                            chrome = it,
                            floatingActionButton = floatingActionButton,
                            padding = innerPadding,
                        )
                    }
                }
            }
        }
        KomiTabCard(slot = tabCard, fab = floatingActionButton, modifier = Modifier.align(Alignment.BottomCenter))
        toastState?.let { KomiToastHost(state = it) }
        overlay?.invoke()
    }
}

@Composable
private fun BoxScope.MangaScaffoldDecorations(
    grid: Boolean,
    screentone: Boolean,
) {
    val colors = LocalPersonality.current.colors
    if (grid) {
        Box(
            modifier =
                Modifier
                    .matchParentSize()
                    .gridPaper(color = colors.onSurface, opacity = colors.gridOpacity),
        )
    }
    if (screentone) {
        Box(
            modifier =
                Modifier.matchParentSize().screentoneFill(
                    color = colors.onSurface,
                    opacity = colors.screentoneOpacity,
                ),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BoxScope.FloatingActionBar(
    chrome: ScaffoldChrome,
    floatingActionButton: (@Composable () -> Unit)?,
    padding: PaddingValues,
) {
    if (!chrome.hasActionBar) return
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val imeOpen by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    if (imeOpen) return
    val state = chrome.actionBarBehavior.state
    Box(
        modifier =
            Modifier
                .matchParentSize()
                .padding(bottom = padding.calculateBottomPadding())
                .consumeWindowInsets(padding)
                .clipToBounds(),
    ) {
        KomiActionBar(
            onBack = chrome.onBack.value,
            floatingActionButton = floatingActionButton,
            actions = chrome.actions.value,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { state.offsetLimit = -it.height.toFloat() }
                    .graphicsLayer { translationY = -state.offset },
        )
    }
}

private val ActionBarClearance = 76.dp

private fun resolveContentPadding(
    innerPadding: PaddingValues,
    fabInBar: Boolean,
    layoutDirection: LayoutDirection,
): PaddingValues =
    if (fabInBar) {
        PaddingValues(
            start = innerPadding.calculateStartPadding(layoutDirection),
            top = innerPadding.calculateTopPadding(),
            end = innerPadding.calculateEndPadding(layoutDirection),
            bottom = innerPadding.calculateBottomPadding() + ActionBarClearance,
        )
    } else {
        innerPadding
    }

@Composable
private fun PreviewScaffold() {
    val colors = LocalPersonality.current.colors
    KomiScaffold(
        topBar = {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KomiText(text = "Discover", role = KomiTextRole.ScreenTitle)
            }
        },
        bottomBar = {
            Row(
                modifier = Modifier.fillMaxWidth().height(64.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf("Explore", "Search", "Top Charts", "You").forEach {
                    KomiText(
                        text = it,
                        role = KomiTextRole.LabelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        },
        floatingActionButton = {
            KomiIconButton(
                icon = Icons.Default.Add,
                contentDescription = "Add",
                onClick = {},
                variant = KomiButtonVariant.Primary,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            repeat(3) {
                KomiSurface(
                    elevation = KomiSurfaceElevation.Card,
                    contentPadding = PaddingValues(Spacing.lg),
                ) {
                    KomiText(text = "Panel ${it + 1}", role = KomiTextRole.CardTitle)
                }
            }
        }
    }
}

@Preview
@Composable
private fun KomiScaffoldMangaPreview() {
    PersonalityPreview(mangaPersonality()) { PreviewScaffold() }
}

@Preview
@Composable
private fun KomiScaffoldClassicPreview() {
    PersonalityPreview(classicPersonality()) { PreviewScaffold() }
}
