package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyfilm.app.data.ArchiveApi
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.TrendingTopics
import com.anyfilm.app.data.WatchEntry
import com.anyfilm.app.data.WatchHistory
import com.anyfilm.app.data.provider.MovieBoxSection
import com.anyfilm.app.data.provider.SharedAniFamClient
import com.anyfilm.app.data.provider.SharedMovieBoxClient
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.CardShape
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.SurfaceHigher
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.CaptionStrip
import com.anyfilm.app.ui.components.EditorialSkeleton
import com.anyfilm.app.ui.components.ErrorBlock
import com.anyfilm.app.ui.components.HeroStory
import com.anyfilm.app.ui.components.Masthead
import com.anyfilm.app.ui.components.MostPopularRow
import com.anyfilm.app.ui.components.NetworkImage
import com.anyfilm.app.ui.components.PosterCard
import com.anyfilm.app.ui.components.SectionEyebrow
import com.anyfilm.app.ui.components.TrendingStrip

/** Tabs on the MovieBox BFF: 2 = film, 5 = serial, 8 = anime, 29 = Indonesia. */
private val HomeTabs = listOf(2, 5, 8, 29)

@Composable
fun HomeScreen(
    onSearch: () -> Unit = {},
    onOpen: (Movie) -> Unit = {},
    onResume: (WatchEntry) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var archive by remember { mutableStateOf<List<Movie>>(emptyList()) }
    var sections by remember { mutableStateOf<List<MovieBoxSection>>(emptyList()) }
    var aniFamSections by remember { mutableStateOf<List<MovieBoxSection>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        loading = true
        error = null
        val archiveResult = runCatching { ArchiveApi.home() }
        archive = archiveResult.getOrDefault(emptyList())

        val collected = mutableListOf<MovieBoxSection>()
        var movieBoxError: Throwable? = null
        for (tab in HomeTabs) {
            runCatching { SharedMovieBoxClient.homeSections(tab) }
                .onSuccess { rows ->
                    rows.forEach { section ->
                        if (collected.none { it.title.equals(section.title, ignoreCase = true) }) {
                            collected.add(section)
                        }
                    }
                }
                .onFailure { movieBoxError = it }
        }
        sections = collected
        aniFamSections = runCatching { SharedAniFamClient.homeSections() }.getOrDefault(emptyList())

        if (archive.isEmpty() && collected.isEmpty() && aniFamSections.isEmpty()) {
            error = movieBoxError?.message
                ?: archiveResult.exceptionOrNull()?.message
                ?: "Network error"
        }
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
        CaptionStrip(
            label = "Katalog",
            text = "Film Indonesia, drama Korea, anime & film publik Internet Archive",
        )

        val history = WatchHistory.entries
        if (history.isNotEmpty()) {
            Column(Modifier.padding(horizontal = Spacing.lg)) {
                Spacer(Modifier.height(Spacing.xxl))
                SectionEyebrow("Lanjutkan menonton")
                Spacer(Modifier.height(Spacing.lg))
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                contentPadding = PaddingValues(horizontal = Spacing.lg),
            ) {
                items(history.take(10), key = { it.key }) { entry ->
                    ResumeCard(entry) { onResume(entry) }
                }
            }
        }

        when {
            loading -> EditorialSkeleton()
            error != null -> ErrorBlock(error!!) { reload++ }
            else -> {
                val lead = sections.firstOrNull()?.movies?.firstOrNull()
                if (lead != null) {
                    Column(Modifier.padding(horizontal = Spacing.lg)) {
                        Spacer(Modifier.height(Spacing.xl))
                        HeroStory(
                            kicker = "Utama",
                            title = lead.title,
                            meta = listOfNotNull(lead.year, "MovieBox").joinToString(" · "),
                            posterUrl = lead.posterUrl,
                            onClick = { onOpen(lead) },
                        )
                    }
                }

                sections.take(9).forEachIndexed { index, section ->
                    if (index == 1) {
                        // Editorial break: one section becomes a ranked column.
                        Column(Modifier.padding(horizontal = Spacing.lg)) {
                            Spacer(Modifier.height(Spacing.xxl))
                            SectionEyebrow(section.title)
                            Spacer(Modifier.height(Spacing.sm))
                        }
                        section.movies.take(8).forEachIndexed { rank, item ->
                            MostPopularRow(
                                rank = rank + 1,
                                title = item.title,
                                meta = item.year ?: "MovieBox",
                                modifier = Modifier.padding(horizontal = Spacing.lg),
                                onClick = { onOpen(item) },
                            )
                        }
                    } else {
                        // The first rail skips the item already shown as the hero.
                        val railItems = if (index == 0 && lead != null) section.movies.drop(1) else section.movies
                        if (railItems.isEmpty()) return@forEachIndexed
                        Column(Modifier.padding(horizontal = Spacing.lg)) {
                            Spacer(Modifier.height(Spacing.xxl))
                            SectionEyebrow(section.title)
                            Spacer(Modifier.height(Spacing.lg))
                        }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                            contentPadding = PaddingValues(horizontal = Spacing.lg),
                        ) {
                            items(railItems, key = { it.id }) { item ->
                                PosterCard(
                                    title = item.title,
                                    meta = item.year ?: "MovieBox",
                                    posterUrl = item.posterUrl,
                                    onClick = { onOpen(item) },
                                )
                            }
                        }
                    }
                }

                aniFamSections.firstOrNull()?.let { section ->
                    Column(Modifier.padding(horizontal = Spacing.lg)) {
                        Spacer(Modifier.height(Spacing.xxl))
                        SectionEyebrow("AniFam · ${section.title}")
                        Spacer(Modifier.height(Spacing.lg))
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        contentPadding = PaddingValues(horizontal = Spacing.lg),
                    ) {
                        items(section.movies, key = { "anifam-${it.id}" }) { item ->
                            PosterCard(
                                title = item.title,
                                meta = item.year ?: "Anime",
                                posterUrl = item.posterUrl,
                                onClick = { onOpen(item) },
                            )
                        }
                    }
                }

                if (archive.isNotEmpty()) {
                    Column(Modifier.padding(horizontal = Spacing.lg)) {
                        Spacer(Modifier.height(Spacing.xxl))
                        SectionEyebrow("Internet Archive")
                        Spacer(Modifier.height(Spacing.lg))
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        contentPadding = PaddingValues(horizontal = Spacing.lg),
                    ) {
                        items(archive.take(20), key = { it.id }) { item ->
                            PosterCard(
                                title = item.title,
                                meta = item.year ?: "Public domain",
                                posterUrl = item.posterUrl,
                                onClick = { onOpen(item) },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(Spacing.huge))
            }
        }
    }
}

/** Continue-watching card: poster, progress hairline and last position. */
@Composable
private fun ResumeCard(entry: WatchEntry, onClick: () -> Unit) {
    Column(Modifier.width(132.dp).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(CardShape).background(SurfaceHigher)) {
            if (entry.posterUrl.isNotBlank()) {
                NetworkImage(entry.posterUrl, Modifier.fillMaxSize())
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Graphite)) {
                Box(Modifier.fillMaxWidth(entry.progress).height(3.dp).background(JazeeraOrange))
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = entry.title,
            style = EditorialType.headlineSm,
            color = TextHeadline,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Spacing.xxs))
        Text(
            text = "${entry.episodeLabel} · ${entry.positionLabel}",
            style = EditorialType.caption,
            color = TextSecondary,
        )
    }
}
