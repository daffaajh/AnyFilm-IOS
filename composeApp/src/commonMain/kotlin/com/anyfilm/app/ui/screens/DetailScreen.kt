package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.style.TextOverflow
import com.anyfilm.app.data.ArchiveApi
import com.anyfilm.app.data.DubOption
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.MovieDetail
import com.anyfilm.app.data.PlaybackRequest
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.download.DownloadJob
import com.anyfilm.app.data.download.DownloadStatus
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.data.mediaHeaders
import com.anyfilm.app.data.provider.MovieBoxDetailExtras
import com.anyfilm.app.data.provider.MovieBoxSeason
import com.anyfilm.app.data.provider.PlayStream
import com.anyfilm.app.data.provider.ResourceItem
import com.anyfilm.app.data.provider.SharedMovieBoxClient
import com.anyfilm.app.data.provider.parseSeasons
import com.anyfilm.app.data.provider.playableStreams
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.ChoicePill
import com.anyfilm.app.ui.components.DarkPill
import com.anyfilm.app.ui.components.ErrorBlock
import com.anyfilm.app.ui.components.LoadingBlock
import com.anyfilm.app.ui.components.MediaThumb
import com.anyfilm.app.ui.components.PosterCard
import com.anyfilm.app.ui.components.SectionEyebrow
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(
    movie: Movie,
    onBack: () -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    onOpen: (Movie) -> Unit,
    modifier: Modifier = Modifier,
) {
    var detail by remember(movie.id) { mutableStateOf<MovieDetail?>(null) }
    var related by remember(movie.id) { mutableStateOf<List<Movie>>(emptyList()) }
    var loading by remember(movie.id) { mutableStateOf(true) }
    var error by remember(movie.id) { mutableStateOf<String?>(null) }
    var reload by remember(movie.id) { mutableStateOf(0) }
    var extras by remember(movie.id) { mutableStateOf<MovieBoxDetailExtras?>(null) }
    var activeSubjectId by remember(movie.id) { mutableStateOf(movie.id) }
    var activeResourceId by remember(movie.id) { mutableStateOf<String?>(null) }
    var streams by remember(movie.id) { mutableStateOf<List<PlayStream>>(emptyList()) }
    var mirrorItem by remember(movie.id) { mutableStateOf<ResourceItem?>(null) }
    var seasons by remember(movie.id) { mutableStateOf<List<MovieBoxSeason>>(emptyList()) }
    var activeSeason by remember(movie.id) { mutableStateOf(1) }
    var playError by remember(movie.id) { mutableStateOf<String?>(null) }
    var downloadJob by remember(movie.id) { mutableStateOf<DownloadJob?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(movie.id, activeSubjectId, reload) {
        loading = true
        error = null
        detail = null
        streams = emptyList()
        mirrorItem = null
        seasons = emptyList()
        playError = null
        if (movie.provider == Provider.MovieBox) {
            runCatching {
                val client = SharedMovieBoxClient
                val ex = client.detailExtras(activeSubjectId)
                extras = ex
                if (activeResourceId == null) activeResourceId = ex.resourceId
                val rid = activeResourceId ?: ex.resourceId
                val playStreams = if (rid != null) client.playStreams(activeSubjectId, rid) else emptyList()
                streams = playStreams
                val mirror = if (playStreams.isEmpty() && rid != null) {
                    client.resourceMirrors(activeSubjectId).firstOrNull()
                } else null
                mirrorItem = mirror

                if (rid != null) {
                    val parsed = runCatching { parseSeasons(client.seasonInfo(activeSubjectId)) }
                        .getOrDefault(emptyList())
                    val fallbackEp = ex.resources.firstOrNull { it.resourceId == rid }?.totalEpisode
                        ?: ex.seNum
                    seasons = parsed.ifEmpty {
                        if (fallbackEp > 0) listOf(MovieBoxSeason(1, fallbackEp)) else emptyList()
                    }
                    if (seasons.none { it.se == activeSeason }) activeSeason = 1
                }

                playError = if (playStreams.isEmpty() && mirror == null) {
                    "Tidak ada stream untuk pilihan ini. Coba server atau audio lain."
                } else {
                    null
                }
                MovieDetail(
                    movie = movie,
                    description = ex.description,
                    streamUrl = playStreams.firstOrNull()?.url ?: mirror?.playUrl,
                    sizeHint = playStreams.firstOrNull()?.resolutions,
                )
            }.onSuccess { detail = it }.onFailure { error = it.message ?: "Network error" }
        } else {
            runCatching { ArchiveApi.detail(movie.id) }
                .onSuccess { detail = it }
                .onFailure { error = it.message ?: "Network error" }
            runCatching { ArchiveApi.home() }
                .onSuccess { list -> related = list.filter { it.id != movie.id }.take(6) }
        }
        loading = false
    }

    val dubChoices: List<DubOption> = buildList {
        extras?.dubs?.forEach { dub ->
            if (dub.subjectId.isNotBlank()) {
                add(
                    DubOption(
                        subjectId = dub.subjectId,
                        label = dub.lanName.ifBlank { if (dub.original) "Original" else "Dub" },
                        original = dub.original,
                    ),
                )
            }
        }
        if (none { it.subjectId == movie.id }) {
            add(DubOption(movie.id, "Original", original = true))
        }
    }.distinctBy { it.subjectId }.sortedByDescending { it.original }

    val episodeCount = seasons.firstOrNull { it.se == activeSeason }?.maxEp ?: 0
    val downloaded = DownloadStore.entries.any { it.title == movie.title }
    val currentJob = downloadJob ?: DownloadStore.active.firstOrNull { it.title == movie.title }

    fun request(se: Int, ep: Int, url: String, cookie: String) = PlaybackRequest(
        title = movie.title,
        streamUrl = url,
        provider = movie.provider,
        subjectId = activeSubjectId.takeIf { movie.provider == Provider.MovieBox },
        resourceId = activeResourceId,
        se = se,
        ep = ep,
        dubs = dubChoices,
        cookie = cookie,
    )

    /** Fresh stream URL for the exact season/episode (mirror fallback included). */
    suspend fun resolve(se: Int, ep: Int): Pair<String, String>? {
        if (movie.provider != Provider.MovieBox) {
            val url = detail?.streamUrl ?: return null
            return url to ""
        }
        val rid = activeResourceId ?: return null
        val client = SharedMovieBoxClient
        val list = client.playStreams(activeSubjectId, rid, se = se, ep = ep).playableStreams()
        val mirror = if (list.isEmpty()) client.resourceMirrors(activeSubjectId, se = se, ep = ep).firstOrNull() else null
        val stream = list.firstOrNull()
        val url = stream?.url ?: mirror?.playUrl ?: return null
        val cookie = stream?.signCookie?.takeIf { it.isNotBlank() } ?: mirror?.signCookie.orEmpty()
        return url to cookie
    }

    fun play(se: Int, ep: Int) {
        scope.launch {
            val resolved = resolve(se, ep)
            if (resolved == null) {
                playError = "Tidak ada stream untuk S${se}E$ep. Coba server atau audio lain."
                return@launch
            }
            playError = null
            onPlay(request(se, ep, resolved.first, resolved.second))
        }
    }

    Column(
        modifier
            .fillMaxSize()
            .background(CanvasDark)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "‹ Back",
                style = EditorialType.bodySm,
                color = TextSecondary,
                modifier = Modifier.clickable(onClick = onBack),
            )
        }
        HorizontalDivider(color = HairlineDark)

        when {
            loading -> LoadingBlock()
            error != null -> ErrorBlock(error!!) { reload++ }
            detail == null -> LoadingBlock(label = "No details")
            else -> {
                val info = detail!!
                Column(Modifier.padding(horizontal = Spacing.lg)) {
                    Spacer(Modifier.height(Spacing.lg))
                    MediaThumb(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RectangleShape,
                        imageUrl = info.movie.posterUrl,
                        label = movie.year,
                    )
                    Spacer(Modifier.height(Spacing.lg))
                    Text(info.movie.title, style = EditorialType.headlineLg, color = TextHeadline)
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = listOfNotNull(
                            movie.year,
                            extras?.resources?.size?.takeIf { it > 1 }?.let { "$it server" },
                            if (episodeCount > 0) "S$activeSeason · $episodeCount eps" else null,
                        ).joinToString(" · "),
                        style = EditorialType.caption,
                        color = TextSecondary,
                    )

                    Spacer(Modifier.height(Spacing.lg))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        DarkPill("Play") { play(activeSeason, 1) }
                        val downloadLabel = when {
                            currentJob?.status == DownloadStatus.Running -> "Downloading ${(currentJob.progress * 100).toInt()}%"
                            currentJob?.status == DownloadStatus.Failed -> "Retry download"
                            downloaded -> "Saved ✓"
                            else -> "Download"
                        }
                        DarkPill(downloadLabel) {
                            if (currentJob?.status != DownloadStatus.Running) {
                                scope.launch {
                                    val resolved = resolve(activeSeason, 1)
                                    if (resolved == null) {
                                        playError = "Tidak ada stream untuk di-download."
                                    } else {
                                        downloadJob = DownloadStore.start(
                                            title = movie.title,
                                            url = resolved.first,
                                            headers = mediaHeaders(resolved.second),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    currentJob?.takeIf { it.status == DownloadStatus.Failed }?.error?.let { message ->
                        Spacer(Modifier.height(Spacing.xs))
                        Text(message, style = EditorialType.caption, color = TextSecondary)
                    }

                    if (dubChoices.size > 1) {
                        Spacer(Modifier.height(Spacing.xl))
                        SectionEyebrow("Audio")
                        Spacer(Modifier.height(Spacing.md))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            items(dubChoices) { dub ->
                                ChoicePill(dub.label, selected = dub.subjectId == activeSubjectId) {
                                    if (dub.subjectId != activeSubjectId) {
                                        activeSubjectId = dub.subjectId
                                        activeResourceId = null
                                        activeSeason = 1
                                    }
                                }
                            }
                        }
                    }

                    val resources = extras?.resources ?: emptyList()
                    if (resources.size > 1) {
                        Spacer(Modifier.height(Spacing.lg))
                        SectionEyebrow("Server")
                        Spacer(Modifier.height(Spacing.md))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            items(resources) { res ->
                                ChoicePill(res.name, selected = res.resourceId == activeResourceId) {
                                    if (res.resourceId != activeResourceId) {
                                        activeResourceId = res.resourceId
                                        reload++
                                    }
                                }
                            }
                        }
                    }

                    if (movie.provider == Provider.MovieBox && seasons.isNotEmpty()) {
                        if (seasons.size > 1) {
                            Spacer(Modifier.height(Spacing.lg))
                            SectionEyebrow("Season")
                            Spacer(Modifier.height(Spacing.md))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                items(seasons) { season ->
                                    ChoicePill("S${season.se}", selected = season.se == activeSeason) {
                                        activeSeason = season.se
                                    }
                                }
                            }
                        }
                        if (episodeCount > 0) {
                            Spacer(Modifier.height(Spacing.lg))
                            SectionEyebrow("Episode · S$activeSeason")
                            Spacer(Modifier.height(Spacing.md))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                items((1..episodeCount.coerceAtMost(100)).toList()) { ep ->
                                    DarkPill("E$ep") { play(activeSeason, ep) }
                                }
                            }
                        }
                        playError?.let { message ->
                            Spacer(Modifier.height(Spacing.sm))
                            Text(message, style = EditorialType.caption, color = TextSecondary)
                        }
                    }

                    if (info.description.isNotBlank()) {
                        Spacer(Modifier.height(Spacing.xl))
                        Text(
                            text = info.description,
                            style = EditorialType.body,
                            color = TextSecondary,
                            maxLines = 12,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (related.isNotEmpty()) {
                        Spacer(Modifier.height(Spacing.xxl))
                        SectionEyebrow("More like this")
                        Spacer(Modifier.height(Spacing.lg))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            items(related) { item ->
                                PosterCard(
                                    title = item.title,
                                    meta = item.year ?: "",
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
}
