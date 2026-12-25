package zed.rainxch.core.presentation.components.bars

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarExitDirection
import androidx.compose.material3.FloatingToolbarScrollBehavior
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll

// Classic bars hold Material's standard icon buttons, so KomiIconButton drops its fill there.
internal val LocalInBar = staticCompositionLocalOf { false }

internal val LocalScaffoldChrome = staticCompositionLocalOf<ScaffoldChrome?> { null }

// Coordinates a compact-bottom Classic KomiScaffold: the top bar scrolls away on downward scroll
// while a floating KomiActionBar at the bottom holds back navigation, top-bar actions, and FAB.
// Owner tokens prevent a disposing screen's onDispose from clobbering the incoming screen's bar.
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Stable
internal class ScaffoldChrome(
    val behavior: TopAppBarScrollBehavior,
    val actionBarBehavior: FloatingToolbarScrollBehavior,
    val barAttached: MutableState<Boolean>,
    val onBack: MutableState<(() -> Unit)?>,
    val actions: MutableState<(@Composable RowScope.() -> Unit)?>,
) {
    private var actionsOwner: Any? = null
    private val attachedBars = LinkedHashSet<Any>()

    val hasActionBar: Boolean get() = onBack.value != null || actions.value != null

    fun attachBar(owner: Any) {
        attachedBars.add(owner)
        barAttached.value = true
    }

    fun detachBar(owner: Any) {
        attachedBars.remove(owner)
        barAttached.value = attachedBars.isNotEmpty()
    }

    fun attachActions(
        owner: Any,
        back: (() -> Unit)?,
        barActions: (@Composable RowScope.() -> Unit)?,
    ) {
        actionsOwner = owner
        onBack.value = back
        actions.value = barActions
    }

    fun detachActions(owner: Any) {
        if (actionsOwner === owner) {
            actionsOwner = null
            onBack.value = null
            actions.value = null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun rememberScaffoldChrome(enabled: Boolean): ScaffoldChrome? {
    val attached = remember { mutableStateOf(false) }
    val onBack = remember { mutableStateOf<(() -> Unit)?>(null) }
    val actions = remember { mutableStateOf<(@Composable RowScope.() -> Unit)?>(null) }
    val canScroll = remember { { attached.value } }
    val behavior = TopAppBarDefaults.enterAlwaysScrollBehavior(canScroll = canScroll)
    val actionBarBehavior =
        FloatingToolbarDefaults.exitAlwaysScrollBehavior(exitDirection = FloatingToolbarExitDirection.Bottom)
    return remember(behavior, actionBarBehavior, enabled) {
        if (enabled) ScaffoldChrome(behavior, actionBarBehavior, attached, onBack, actions) else null
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
internal fun Modifier.scrollsChrome(chrome: ScaffoldChrome?): Modifier =
    if (chrome == null) {
        this
    } else {
        nestedScroll(chrome.behavior.nestedScrollConnection).nestedScroll(chrome.actionBarBehavior)
    }
