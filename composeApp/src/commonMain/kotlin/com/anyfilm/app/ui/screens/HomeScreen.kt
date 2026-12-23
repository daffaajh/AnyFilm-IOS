package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import com.anyfilm.app.data.AppStorage
import com.anyfilm.app.data.ArchiveApi
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.Provider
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
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.Slate
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.SurfaceHigher
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.CaptionStrip
import com.anyfilm.app.ui.components.DarkPill
import com.anyfilm.app.ui.components.EditorialSkeleton
import com.anyfilm.app.ui.components.ErrorBlock
import com.anyfilm.app.ui.components.HeroStory
import com.anyfilm.app.ui.components.Masthead
import com.anyfilm.app.ui.components.MostPopularRow
import com.anyfilm.app.ui.components.NetworkImage
import com.anyfilm.app.ui.components.PlayMark
import com.anyfilm.app.ui.components.PosterCard
import com.anyfilm.app.ui.components.SectionEyebrow
import com.anyfilm.app.ui.components.TrendingStrip
import kotlinx.coroutines.CancellationException

/** Tabs on the MovieBox BFF: 2 = film, 5 = serial, 8 = anime, 29 = Indonesia. */
private val HomeTabs = listOf(2, 5, 8, 29)

/** One block of the home feed below the hero. */
private enum class HomeBlockKind { Rail, Ranked, Episodes }

private data class HomeBlock(
    val key: String,
    val title: String,
    val movies: List<Movie>,
    val kind: HomeBlockKind = HomeBlockKind.Rail,
    /** Caps the rail strip without touching the full list shown by "See All". */
    val railLimit: Int? = null,
) {
    /** A block belongs to the provider of its first item. */
    val provider: Provider? get() = movies.firstOrNull()?.provider
}

/** Stable partition: the active provider's blocks lead, everyone else keeps their order. */
private fun List<HomeBlock>.prioritized(provider: Provider?): List<HomeBlock> =
    if (provider == null) this else sortedWith(compareBy { if (it.provider == provider) 0 else 1 })

private fun Set<String>.toggle(key: String): Set<String> =
    if (key in this) this - key else this + key

/** Keeps cancellation propagating: a reload must not swallow a cancelled request. */
private suspend fun <T> fetch(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (c: CancellationException) {
    throw c
} catch (t: Throwable) {
    Result.failure(t)
}

private fun Throwable?.failureMessage(fallback: String): String? =
    this?.let { it.message?.takeIf { message -> message.isNotBlank() } ?: fallback }

private fun providerLabel(provider: Provider): String = when (provider) {
    Provider.MovieBox -> "MovieBox"
    Provider.AniFam -> "AniFam"
    Provider.Archive -> "Internet Archive"
}

private fun Movie.sameAs(other: Movie?): Boolean =
    other != null && provider == other.provider && id == other.id

@OptIn(ExperimentalMaterial3Api::class)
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
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var archiveError by remember { mutableStateOf<String?>(null) }
    var movieBoxError by remember { mutableStateOf<String?>(null) }
    var aniFamError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    // Home is personalised lightly: the provider picked in Profile leads the feed.
    var preferredProvider by remember { mutableStateOf<Provider?>(null) }
    // Sections expanded in place ("See All"), keyed by block key so a reload keeps them.
    var expandedBlocks by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(reload) {
        preferredProvider = AppStorage.getString("pref_active_provider")
            ?.let { stored -> Provider.entries.firstOrNull { it.name == stored } }
        // A refresh keeps the current feed on screen; only the first load shows the skeleton.
        val hasContent = archive.isNotEmpty() || sections.isNotEmpty() || aniFamSections.isNotEmpty()
        if (hasContent) refreshing = true else loading = true
        error = null

        val archiveResult = fetch { ArchiveApi.home() }
        archiveError = archiveResult.exceptionOrNull().failureMessage("Internet Archive tidak merespons")
        archiveResult.onSuccess { archive = it }

        val collected = mutableListOf<MovieBoxSection>()
        var movieBoxFailure: Throwable? = null
        var failedTabs = 0
        for (tab in HomeTabs) {
            fetch { SharedMovieBoxClient.homeSections(tab) }
                .onSuccess { rows ->
                    rows.forEach { section ->
                        if (collected.none { it.title.equals(section.title, ignoreCase = true) }) {
                            collected.add(section)
                        }
                    }
                }
                .onFailure {
                    failedTabs++
                    movieBoxFailure = it
                }
        }
        movieBoxError = movieBoxFailure.failureMessage("MovieBox tidak merespons")
        // A failed refresh keeps the previous rows instead of blanking the feed.
        if (collected.isNotEmpty() || failedTabs == 0) sections = collected

        val aniFamResult = fetch { SharedAniFamClient.homeSections() }
        aniFamError = aniFamResult.exceptionOrNull().failureMessage("AniFam tidak merespons")
        aniFamResult.onSuccess { aniFamSections = it }

        if (archive.isEmpty() && sections.isEmpty() && aniFamSections.isEmpty()) {
            error = listOfNotNull(archiveError, movieBoxError, aniFamError).firstOrNull()
        }
        loading = false
        refreshing = false
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { if (!loading && !refreshing) reload++ },
        modifier = modifier.fillMaxSize().background(CanvasDark),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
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
                    val hero = sections.firstOrNull()?.movies?.firstOrNull()
                        ?: aniFamSections.firstOrNull()?.movies?.firstOrNull()
                        ?: archive.firstOrNull()
                    val latestEpisodes = aniFamSections.firstOrNull {
                        it.title.contains("latest", ignoreCase = true) ||
                            it.title.contains("episode", ignoreCase = true)
                    }
                    val notices = listOfNotNull(
                        archiveError?.let { "Internet Archive gagal dimuat" },
                        movieBoxError?.let {
                            if (sections.isEmpty()) "MovieBox gagal dimuat" else "Sebagian MovieBox gagal dimuat"
                        },
                        aniFamError?.let { "AniFam gagal dimuat" },
                    )

                    if (hero != null) {
                        Column(Modifier.padding(horizontal = Spacing.lg)) {
                            Spacer(Modifier.height(Spacing.xl))
                            HeroStory(
                                kicker = "Utama",
                                title = hero.title,
                                meta = listOfNotNull(hero.year, providerLabel(hero.provider)).joinToString(" · "),
                                posterUrl = hero.posterUrl,
                                onClick = { onOpen(hero) },
                            )
                        }
                    }

                    notices.forEach { message ->
                        Spacer(Modifier.height(Spacing.md))
                        ProviderNotice(message, onRetry = { reload++ })
                    }

                    if (hero == null && sections.isEmpty() && aniFamSections.isEmpty() && archive.isEmpty()) {
                        HomeEmptyState(onRetry = { reload++ })
                    } else {
                        val blocks = buildList {
                            sections.take(9).forEachIndexed { index, section ->
                                add(
                                    HomeBlock(
                                        key = "moviebox:${section.title}",
                                        title = section.title,
                                        movies = section.movies,
                                        // Editorial break: one section becomes a ranked column.
                                        kind = if (index == 1) HomeBlockKind.Ranked else HomeBlockKind.Rail,
                                    ),
                                )
                            }
                            if (latestEpisodes != null) {
                                val episodes = latestEpisodes.movies
                                    .filterNot { it.sameAs(hero) }
                                    .take(6)
                                if (episodes.isNotEmpty()) {
                                    add(
                                        HomeBlock(
                                            key = "anifam:episodes",
                                            title = "Episode terbaru · AniFam",
                                            movies = episodes,
                                            kind = HomeBlockKind.Episodes,
                                        ),
                                    )
                                }
                            }
                            aniFamSections
                                .filterNot { it.title == latestEpisodes?.title }
                                .take(2)
                                .forEach { section ->
                                    add(
                                        HomeBlock(
                                            key = "anifam:${section.title}",
                                            title = "AniFam · ${section.title}",
                                            movies = section.movies,
                                        ),
                                    )
                                }
                            if (archive.isNotEmpty()) {
                                add(
                                    HomeBlock(
                                        key = "archive",
                                        title = "Internet Archive",
                                        movies = archive,
                                        railLimit = 20,
                                    ),
                                )
                            }
                        }.prioritized(preferredProvider)

                        blocks.forEach { block ->
                            when (block.kind) {
                                HomeBlockKind.Episodes -> EpisodeSection(
                                    title = block.title,
                                    movies = block.movies,
                                    onOpen = onOpen,
                                )

                                HomeBlockKind.Ranked -> RankingSection(
                                    title = block.title,
                                    movies = block.movies,
                                    hero = hero,
                                    onOpen = onOpen,
                                    expanded = block.key in expandedBlocks,
                                    onToggleExpanded = {
                                        expandedBlocks = expandedBlocks.toggle(block.key)
                                    },
                                )

                                HomeBlockKind.Rail -> RailSection(
                                    title = block.title,
                                    movies = block.movies,
                                    hero = hero,
                                    onOpen = onOpen,
                                    expanded = block.key in expandedBlocks,
                                    onToggleExpanded = {
                                        expandedBlocks = expandedBlocks.toggle(block.key)
                                    },
                                    railLimit = block.railLimit ?: Int.MAX_VALUE,
                                )
                            }
                        }

                        Spacer(Modifier.height(Spacing.huge))
                    }
                }
            }
        }
    }
}

/**
 * Poster rail: 2:3 cards in a horizontal strip. "See All" swaps the strip for
 * the full grid in place, and the same action brings the rail back.
 */
@Composable
private fun RailSection(
    title: String,
    movies: List<Movie>,
    hero: Movie?,
    onOpen: (Movie) -> Unit,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
    railLimit: Int = Int.MAX_VALUE,
) {
    val railItems = movies.filterNot { it.sameAs(hero) }
    if (railItems.isEmpty()) return
    Column(modifier.padding(horizontal = Spacing.lg)) {
        Spacer(Modifier.height(Spacing.xxl))
        SectionHeader(
            title = title,
            count = railItems.size,
            expanded = expanded,
            onToggle = onToggleExpanded,
        )
        Spacer(Modifier.height(Spacing.lg))
        if (expanded) {
            ExpandedSection(movies = railItems, onOpen = onOpen, onCollapse = onToggleExpanded)
        }
    }
    if (!expanded) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            contentPadding = PaddingValues(horizontal = Spacing.lg),
        ) {
            items(railItems.take(railLimit), key = { "${it.provider}-${it.id}" }) { item ->
                PosterCard(
                    title = item.title,
                    meta = item.year ?: providerLabel(item.provider),
                    posterUrl = item.posterUrl,
                    onClick = { onOpen(item) },
                )
            }
        }
    }
}

/** Ranked text column: numbers carry the hierarchy, posters stay out of the way. */
@Composable
private fun RankingSection(
    title: String,
    movies: List<Movie>,
    hero: Movie?,
    onOpen: (Movie) -> Unit,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ranked = movies.filterNot { it.sameAs(hero) }
    if (ranked.isEmpty()) return
    Column(modifier.padding(horizontal = Spacing.lg)) {
        Spacer(Modifier.height(Spacing.xxl))
        SectionHeader(
            title = title,
            count = ranked.size,
            expanded = expanded,
            onToggle = onToggleExpanded,
        )
        Spacer(Modifier.height(Spacing.sm))
        if (expanded) {
            Spacer(Modifier.height(Spacing.sm))
            ExpandedSection(movies = ranked, onOpen = onOpen, onCollapse = onToggleExpanded)
        }
    }
    if (!expanded) {
        ranked.take(8).forEachIndexed { rank, item ->
            MostPopularRow(
                rank = rank + 1,
                title = item.title,
                meta = item.year ?: providerLabel(item.provider),
                modifier = Modifier.padding(horizontal = Spacing.lg),
                onClick = { onOpen(item) },
            )
        }
    }
}

/** Latest-episode block: 16:9 thumbs under an eyebrow. */
@Composable
private fun EpisodeSection(
    title: String,
    movies: List<Movie>,
    onOpen: (Movie) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (movies.isEmpty()) return
    Column(modifier.padding(horizontal = Spacing.lg)) {
        Spacer(Modifier.height(Spacing.xxl))
        SectionEyebrow(title)
        Spacer(Modifier.height(Spacing.sm))
    }
    movies.forEach { item ->
        EpisodeRow(
            title = item.title,
            meta = listOfNotNull(item.year, "AniFam").joinToString(" · "),
            thumbUrl = item.posterUrl,
            modifier = Modifier.padding(horizontal = Spacing.lg),
            onClick = { onOpen(item) },
        )
    }
}

/** Section label with the result count and the See All / close action on the right. */
@Composable
private fun SectionHeader(
    title: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            SectionEyebrow(title)
        }
        Text(
            text = if (expanded) "Tutup" else "See All · $count",
            style = EditorialType.caption,
            color = if (expanded) TextSecondary else TextHeadline,
            modifier = Modifier
                .clip(CardShape)
                .clickable(onClick = onToggle)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
        )
    }
}

/** Full section contents shown in place of the rail: a plain 3-column poster grid. */
@Composable
private fun ExpandedSection(
    movies: List<Movie>,
    onOpen: (Movie) -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Text(
            text = "${movies.size} judul",
            style = EditorialType.caption,
            color = TextSecondary,
        )
        Spacer(Modifier.height(Spacing.md))
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            movies.chunked(3).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    row.forEach { item ->
                        GridPosterTile(
                            item = item,
                            onClick = { onOpen(item) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(Spacing.lg))
        DarkPill("Kembali ke rail", onClick = onCollapse)
    }
}

/** Grid cell used by the expanded sections; mirrors the rail card's hierarchy. */
@Composable
private fun GridPosterTile(
    item: Movie,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.clickable(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(CardShape)
                .background(SurfaceHigher),
        ) {
            NetworkImage(
                url = item.posterUrl,
                modifier = Modifier.fillMaxSize(),
                contentDescription = item.title,
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = item.title,
            style = EditorialType.headlineSm,
            color = TextHeadline,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Spacing.xxs))
        Text(
            text = item.year ?: providerLabel(item.provider),
            style = EditorialType.caption,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Latest-episode row: a 16:9 thumb next to the title, closed by a hairline. */
@Composable
private fun EpisodeRow(
    title: String,
    meta: String,
    thumbUrl: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .aspectRatio(16f / 9f)
                    .clip(CardShape)
                    .background(SurfaceHigher),
                contentAlignment = Alignment.Center,
            ) {
                if (thumbUrl.isNotBlank()) {
                    NetworkImage(thumbUrl, Modifier.fillMaxSize())
                } else {
                    PlayMark(Modifier.size(20.dp), tint = Slate)
                }
            }
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = EditorialType.headlineSm,
                    color = TextHeadline,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = meta,
                    style = EditorialType.caption,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(color = HairlineDark)
    }
}

/** Quiet inline failure: the rest of the feed keeps rendering underneath. */
@Composable
private fun ProviderNotice(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg)
            .clip(CardShape)
            .background(SurfaceHigher)
            .clickable(onClick = onRetry)
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(14.dp).background(Slate))
        Spacer(Modifier.width(Spacing.sm))
        Text(
            text = message,
            style = EditorialType.caption,
            color = TextSecondary,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text("Coba lagi", style = EditorialType.caption, color = TextHeadline)
    }
}

/** Nothing loaded and nothing failed: say so plainly and offer a reload. */
@Composable
private fun HomeEmptyState(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.huge)) {
        Text("Belum ada tayangan", style = EditorialType.headlineMd, color = TextHeadline)
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = "Feed sedang kosong. Tarik ke bawah untuk memuat ulang atau coba lagi nanti.",
            style = EditorialType.bodySm,
            color = TextSecondary,
        )
        Spacer(Modifier.height(Spacing.lg))
        DarkPill("Muat ulang", onClick = onRetry)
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
