package zed.rainxch.githubstore.app.desktop

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.receiveAsFlow

object KeyboardNavigation {
    private val _events = Channel<KeyboardNavigationEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val _detailRailToggleEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val detailRailToggleEvents: SharedFlow<Unit> = _detailRailToggleEvents.asSharedFlow()

    fun onKeyClicked(event: KeyboardNavigationEvent) {
        _events.trySend(event)
    }

    fun requestToggleDetailRail() {
        _detailRailToggleEvents.tryEmit(Unit)
    }
}
