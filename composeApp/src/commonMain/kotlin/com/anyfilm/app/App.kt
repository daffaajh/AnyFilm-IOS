package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.anyfilm.app.data.Movie
import com.anyfilm.app.theme.AnyFilmTheme
import com.anyfilm.app.ui.screens.DetailScreen
import com.anyfilm.app.ui.screens.HomeScreen
import com.anyfilm.app.ui.screens.PlayerScreen
import com.anyfilm.app.ui.screens.SearchScreen

sealed interface Route {
    data object Home : Route
    data object Search : Route
    data class Detail(val movie: Movie) : Route
    data class Player(val movie: Movie, val streamUrl: String) : Route
}

@Composable
fun App() {
    AnyFilmTheme {
        var route by remember { mutableStateOf<Route>(Route.Home) }

        when (val current = route) {
            Route.Home -> HomeScreen(
                onSearch = { route = Route.Search },
                onOpen = { route = Route.Detail(it) },
            )

            Route.Search -> SearchScreen(
                onBack = { route = Route.Home },
                onOpen = { route = Route.Detail(it) },
            )

            is Route.Detail -> DetailScreen(
                movie = current.movie,
                onBack = { route = Route.Home },
                onPlay = { streamUrl -> route = Route.Player(current.movie, streamUrl) },
                onOpen = { route = Route.Detail(it) },
            )

            is Route.Player -> PlayerScreen(
                title = current.movie.title,
                streamUrl = current.streamUrl,
                onBack = { route = Route.Detail(current.movie) },
            )
        }
    }
}
