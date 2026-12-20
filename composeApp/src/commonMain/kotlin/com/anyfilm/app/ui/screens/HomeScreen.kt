package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.anyfilm.app.data.ArchiveApi
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.TrendingTopics
import com.anyfilm.app.data.provider.SharedMovieBoxClient
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.ui.components.BreakingBand
import com.anyfilm.app.ui.components.ErrorBlock
import com.anyfilm.app.ui.components.LeadStory
import com.anyfilm.app.ui.components.LoadingBlock
import com.anyfilm.app.ui.components.Masthead
import com.anyfilm.app.ui.components.MostPopularRow
import com.anyfilm.app.ui.components.PosterCard
import com.anyfilm.app.ui.components.SectionEyebrow
import com.anyfilm.app.ui.components.TrendingStrip

@Composable
fun HomeScreen(
    onSearch: () -> Unit = {},
    onOpen: (Movie) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var movies by remember { mutableStateOf<List<Movie>>(emptyList()) }
    var movieBox by remember { mutableStateOf<List<Movie>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        loading = true
        error = null
        runCatching { ArchiveApi.home() }
            .onSuccess { movies = it }
            .onFailure { error = it.message ?: "Network error" }
        runCatching { SharedMovieBoxClient.trendingMovies() }
            .onSuccess { movieBox = it }
        loading = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CanvasDark)
            .verticalScroll(rememberScrollState()),
    ) {
        Masthead(onSearch = onSearch)
        TrendingStrip(TrendingTopics)
        BreakingBand("Public-domain films from the Internet Archive")

        Column(Modifier.padding(horizontal = Spacing.lg)) {
            when {
                loading -> LoadingBlock()
                error != null -> ErrorBlock(error!!) { reload++ }
                movies.isEmpty() -> LoadingBlock(label = "No titles found")
                else -> {
                    val featured = movies.first()
                    Spacer(Modifier.height(Spacing.xl))
                    LeadStory(
                        title = featured.title,
                        meta = featured.year ?: "Feature film",
                        imageUrl = featured.posterUrl,
                        onClick = { onOpen(featured) },
                    )

                    Spacer(Modifier.height(Spacing.xxl))
                    SectionEyebrow("Must Watch")
                    Spacer(Modifier.height(Spacing.lg))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        items(movies) { item ->
                            PosterCard(
                                title = item.title,
                                meta = item.year ?: "",
                                posterUrl = item.posterUrl,
                                onClick = { onOpen(item) },
                            )
                        }
                    }

                    if (movieBox.isNotEmpty()) {
                        Spacer(Modifier.height(Spacing.xxl))
                        SectionEyebrow("MovieBox")
                        Spacer(Modifier.height(Spacing.lg))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            items(movieBox) { item ->
                                PosterCard(
                                    title = item.title,
                                    meta = item.year ?: "",
                                    posterUrl = item.posterUrl,
                                    onClick = { onOpen(item) },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(Spacing.xxl))
                    SectionEyebrow("Most Popular")
                    Spacer(Modifier.height(Spacing.sm))
                    movies.take(6).forEachIndexed { index, item ->
                        MostPopularRow(
                            rank = index + 1,
                            title = item.title,
                            meta = item.year ?: "Feature film",
                            onClick = { onOpen(item) },
                        )
                    }

                    Spacer(Modifier.height(Spacing.huge))
                }
            }
        }
    }
}
