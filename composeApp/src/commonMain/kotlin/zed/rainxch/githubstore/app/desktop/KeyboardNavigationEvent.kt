package zed.rainxch.githubstore.app.desktop

sealed interface KeyboardNavigationEvent {
    data object OnCtrlFClick : KeyboardNavigationEvent

    data object OnCtrlKClick : KeyboardNavigationEvent

    data object OnCtrlBClick : KeyboardNavigationEvent

    data object OnEscapeClick : KeyboardNavigationEvent
}
