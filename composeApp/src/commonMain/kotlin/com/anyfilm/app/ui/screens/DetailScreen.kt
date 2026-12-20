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
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.data.provider.MovieBoxDetailExtras
import com.anyfilm.app.data.provider.PlayStream
import com.anyfilm.app.data.provider.SharedMovieBoxClient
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
    var downloading by remember(movie.id) { mutableStateOf(false) }
    var downloadProgress by remember(movie.id) { mutableStateOf(0f) }
    var downloaded by remember(movie.id) { mutableStateOf(false) }
    var extras by remember(movie.id) { mutableStateOf<MovieBoxDetailExtras?>(null) }
    var activeSubjectId by remember(movie.id) { mutableStateOf(movie.id) }
    var activeResourceId by remember(movie.id) { mutableStateOf<String?>(null) }
    var streams by remember(movie.id) { mutableStateOf<List<PlayStream>>(emptyList()) }
    var mirrorUrl by remember(movie.id) { mutableStateOf<String?>(null) }
    var playError by remember(movie.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(movie.id, activeSubjectId, reload) {
        loading = true
        error = null
        detail = null
        streams = emptyList()
        mirrorUrl = null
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
                val mirror = if (playStreams.isEmpty()) {
                    client.resourceMirrors(activeSubjectId).firstOrNull()?.playUrl
                } else null
                mirrorUrl = mirror
                playError = if (playStreams.isEmpty() && mirror == null) {
                    "Tidak ada stream untuk pilihan ini. Coba server atau audio lain."
                } else {
                    null
                }
                MovieDetail(
                    movie = movie,
                    description = ex.description,
                    streamUrl = playStreams.firstOrNull()?.url ?: mirror,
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

    val detailUrl = detail?.streamUrl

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
                        text = listOfNotNull(movie.year, info.sizeHint?.let { "MP4" }).joinToString(" · "),
                        style = EditorialType.caption,
                        color = TextSecondary,
                    )

                    Spacer(Modifier.height(Spacing.lg))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        if (detailUrl != null) {
                            DarkPill("Play") {
                                onPlay(
                                    PlaybackRequest(
                                        title = movie.title,
                                        streamUrl = detailUrl,
                                        provider = movie.provider,
                                        subjectId = activeSubjectId.takeIf { movie.provider == Provider.MovieBox },
                                        resourceId = activeResourceId,
                                        dubs = dubChoices,
                                    ),
                                )
                            }
                        } else {
                            DarkPill("No stream") {}
                        }
                        DarkPill(
                            when {
                                downloading -> "Downloading ${(downloadProgress * 100).toInt()}%"
                                downloaded -> "Saved ✓"
                                else -> "Download"
                            },
                        ) {
                            if (detailUrl != null && !downloading) {
                                scope.launch {
                                    downloading = true
                                    downloaded = false
                                    val entry = DownloadStore.download(info.movie.title, detailUrl) {
                                        downloadProgress = it
                                    }
                                    downloading = false
                                    downloaded = entry != null
                                }
                            }
                        }
                        DarkPill("Cast") {}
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

                    val episodeCount = extras?.resources
                        ?.firstOrNull { it.resourceId == activeResourceId }
                        ?.totalEpisode
                        ?.takeIf { it > 0 }
                        ?: extras?.seNum
                        ?: 0
                    if (movie.provider == Provider.MovieBox && episodeCount > 0 && activeResourceId != null) {
                        Spacer(Modifier.height(Spacing.lg))
                        SectionEyebrow("Episodes")
                        Spacer(Modifier.height(Spacing.md))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            items((1..episodeCount.coerceAtMost(60)).toList()) { ep ->
                                DarkPill("E$ep") {
                                    scope.launch {
                                        val client = SharedMovieBoxClient
                                        val epStreams = client.playStreams(
                                            activeSubjectId, activeResourceId!!, se = 1, ep = ep,
                                        )
                                        val epMirror = if (epStreams.isEmpty()) {
                                            client.resourceMirrors(activeSubjectId, se = 1, ep = ep)
                                                .firstOrNull()?.playUrl
                                        } else null
                                        val url = epStreams.firstOrNull()?.url ?: epMirror
                                        if (url != null) {
                                            playError = null
                                            onPlay(
                                                PlaybackRequest(
                                                    title = movie.title,
                                                    streamUrl = url,
                                                    provider = movie.provider,
                                                    subjectId = activeSubjectId,
                                                    resourceId = activeResourceId,
                                                    se = 1,
                                                    ep = ep,
                                                    dubs = dubChoices,
                                                ),
                                            )
                                        } else {
                                            playError = "Episode $ep tidak punya stream yang bisa diputar."
                                        }
                                    }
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
