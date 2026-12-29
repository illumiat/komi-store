package zed.rainxch.githubstore.utils

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import zed.rainxch.core.presentation.navigation.GithubStoreGraph
import zed.rainxch.core.presentation.personality.model.clearKeyboardNavigation
import zed.rainxch.core.presentation.personality.model.markKeyboardNavigation
import zed.rainxch.core.presentation.utils.ObserveAsEvents
import zed.rainxch.githubstore.app.desktop.KeyboardNavigation
import zed.rainxch.githubstore.app.desktop.KeyboardNavigationEvent
import zed.rainxch.githubstore.app.navigation.getCurrentScreen

@Composable
fun HandleKeyboardEvents(navController: NavHostController) {
    val currentScreen = navController.currentBackStackEntryAsState().value.getCurrentScreen()

    ObserveAsEvents(KeyboardNavigation.events) { event ->
        when (event) {
            KeyboardNavigationEvent.OnCtrlFClick,
            KeyboardNavigationEvent.OnCtrlKClick,
            -> {
                if (currentScreen !is GithubStoreGraph.SearchScreen) {
                    markKeyboardNavigation()
                    navController.navigate(GithubStoreGraph.SearchScreen()) {
                        popUpTo(GithubStoreGraph.ExploreScreen) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }

            KeyboardNavigationEvent.OnCtrlBClick -> {
                if (currentScreen is GithubStoreGraph.DetailsScreen) {
                    KeyboardNavigation.requestToggleDetailRail()
                }
            }

            KeyboardNavigationEvent.OnEscapeClick -> {
                markKeyboardNavigation()
                if (!navController.navigateUp()) {
                    clearKeyboardNavigation()
                }
            }
        }
    }
}
