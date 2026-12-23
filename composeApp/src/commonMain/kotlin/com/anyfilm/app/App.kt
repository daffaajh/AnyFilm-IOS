package com.anyfilm.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.PlaybackRequest
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.WatchHistory
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.theme.AnyFilmTheme
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.BottomBar
import com.anyfilm.app.ui.components.DownloadBanner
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

/** Same film, even when the metadata differs between entry points. */
private fun isSameDetail(a: Route, b: Route): Boolean =
    a is Route.Detail && b is Route.Detail &&
        a.movie.id == b.movie.id && a.movie.provider == b.movie.provider

@Composable
fun App() {
    AnyFilmTheme {
        val backStack = remember { mutableStateListOf<Route>(Route.Home) }
        val current = backStack.last()

        LaunchedEffect(Unit) {
            DownloadStore.load()
            WatchHistory.load()
        }

        // Push without piling duplicates: an identical route on top is a no-op
        // and reopening an already-open Detail pops back to it instead.
        val push: (Route) -> Unit = { route ->
            val existing = when {
                backStack.last() == route -> backStack.lastIndex
                route is Route.Detail -> backStack.indexOfLast { isSameDetail(it, route) }
                else -> -1
            }
            if (existing >= 0) {
                while (backStack.lastIndex > existing) backStack.removeAt(backStack.lastIndex)
            } else {
                backStack.add(route)
            }
        }
        val pop: () -> Unit = {
            if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        }
        // Tabs are roots: selecting one replaces the stack instead of stacking,
        // and selecting the current tab changes nothing.
        val selectTab: (Int) -> Unit = { index ->
            val tab = Tabs[index]
            if (backStack.last() != tab) {
                backStack.clear()
                backStack.add(tab)
            }
        }
        // The banner opens Downloads on top of the current screen so back
        // returns to where it was opened from.
        val openDownloads: () -> Unit = {
            if (backStack.last() != Route.Downloads) push(Route.Downloads)
        }

        val tabIndex = Tabs.indexOfFirst { it::class == current::class }
        // Pushed tab screens need a way back; Search draws its own header.
        val showShellBack = backStack.size > 1 && tabIndex >= 0 && current != Route.Search

        Column(Modifier.fillMaxSize().background(CanvasDark)) {
            if (showShellBack) {
                Text(
                    text = "‹ Back",
                    style = EditorialType.bodySm,
                    color = TextSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = pop)
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                )
                HorizontalDivider(color = HairlineDark)
            }
            Box(Modifier.weight(1f)) {
                when (current) {
                    Route.Home -> HomeScreen(
                        onSearch = { push(Route.Search) },
                        onOpen = { push(Route.Detail(it)) },
                        onResume = { entry ->
                            push(
                                Route.Player(
                                    PlaybackRequest(
                                        title = entry.title,
                                        streamUrl = entry.streamUrl,
                                        provider = if (entry.subjectId.isNotBlank()) Provider.MovieBox else Provider.Archive,
                                        subjectId = entry.subjectId.takeIf { it.isNotBlank() },
                                        resourceId = entry.resourceId,
                                        se = entry.se,
                                        ep = entry.ep,
                                        isSeries = entry.isSeries,
                                        cookie = entry.cookie,
                                        posterUrl = entry.posterUrl,
                                    ),
                                ),
                            )
                        },
                    )

                    Route.Search -> SearchScreen(
                        onBack = pop,
                        onOpen = { push(Route.Detail(it)) },
                    )

                    Route.Downloads -> DownloadsScreen(
                        onPlay = { entry ->
                            push(
                                Route.Player(
                                    PlaybackRequest(
                                        title = entry.title,
                                        streamUrl = DownloadStore.pathOf(entry),
                                        localSubtitleFile = entry.subtitleFileName,
                                    ),
                                ),
                            )
                        },
                    )

                    Route.Profile -> ProfileScreen(onOpenDownloads = { push(Route.Downloads) })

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
            DownloadBanner(onOpenDownloads = openDownloads)
            if (tabIndex >= 0) {
                BottomBar(activeIndex = tabIndex, onSelect = selectTab)
            }
        }
    }
}
