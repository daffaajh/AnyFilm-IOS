package com.anyfilm.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.data.PlaybackRequest
import com.anyfilm.app.theme.AnyFilmTheme
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.ui.components.BottomBar
import com.anyfilm.app.ui.screens.DetailScreen
import com.anyfilm.app.ui.screens.DownloadsScreen
import com.anyfilm.app.ui.screens.HomeScreen
import com.anyfilm.app.ui.screens.PlayerScreen
import com.anyfilm.app.ui.screens.ProfileScreen
import com.anyfilm.app.ui.screens.SearchScreen

sealed interface Route {
    data object Home : Route
    data object Search : Route
    data object Downloads : Route
    data object Profile : Route
    data class Detail(val movie: Movie) : Route
    data class Player(val request: PlaybackRequest) : Route
}

private val Tabs = listOf(Route.Home, Route.Search, Route.Downloads, Route.Profile)

@Composable
fun App() {
    AnyFilmTheme {
        val backStack = remember { mutableStateListOf<Route>(Route.Home) }
        val current = backStack.last()

        LaunchedEffect(Unit) { DownloadStore.load() }

        val tabIndex = Tabs.indexOfFirst { it::class == current::class }
        val push: (Route) -> Unit = { backStack.add(it) }
        val pop: () -> Unit = {
            if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        }

        Column(Modifier.fillMaxSize().background(CanvasDark)) {
            Box(Modifier.weight(1f)) {
                when (current) {
                    Route.Home -> HomeScreen(
                        onSearch = { push(Route.Search) },
                        onOpen = { push(Route.Detail(it)) },
                    )

                    Route.Search -> SearchScreen(
                        onBack = pop,
                        onOpen = { push(Route.Detail(it)) },
                    )

                    Route.Downloads -> DownloadsScreen(
                        onPlay = { title, path -> push(Route.Player(PlaybackRequest(title, path))) },
                    )

                    Route.Profile -> ProfileScreen()

                    is Route.Detail -> DetailScreen(
                        movie = current.movie,
                        onBack = pop,
                        onPlay = { push(Route.Player(it)) },
                        onOpen = { push(Route.Detail(it)) },
                        onGoDownloads = { push(Route.Downloads) },
                    )

                    is Route.Player -> PlayerScreen(
                        request = current.request,
                        onBack = pop,
                    )
                }
            }
            if (tabIndex >= 0) {
                BottomBar(activeIndex = tabIndex, onSelect = { index ->
                    backStack.clear()
                    backStack.add(Tabs[index])
                })
            }
        }
    }
}
