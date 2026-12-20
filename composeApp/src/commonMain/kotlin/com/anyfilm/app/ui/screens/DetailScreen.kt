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
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.MovieDetail
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.data.provider.SharedMovieBoxClient
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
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
    onPlay: (String) -> Unit,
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
    var resourceId by remember(movie.id) { mutableStateOf<String?>(null) }
    var episodeCount by remember(movie.id) { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(movie.id, reload) {
        loading = true
        error = null
        if (movie.provider == Provider.MovieBox) {
            runCatching {
                val client = SharedMovieBoxClient
                val raw = client.detail(movie.id)
                val rid = Regex("\"resourceId\"\\s*:\\s*\"?(-?\\d+)")
                    .find(raw)?.groupValues?.get(1)
                resourceId = rid
                episodeCount = Regex("\"seNum\"\\s*:\\s*(\\d+)")
                    .find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val streams = if (rid != null) client.playStreams(movie.id, rid) else emptyList()
                val mirror = if (streams.isEmpty()) {
                    client.resourceMirrors(movie.id).firstOrNull()?.playUrl
                } else null
                val description = Regex("\"description\"\\s*:\\s*\"([^\"]*)\"")
                    .find(raw)?.groupValues?.get(1)
                    ?.replace("\\u0026", "&")
                    ?.replace("&#x20;", " ")
                    ?: ""
                MovieDetail(
                    movie = movie,
                    description = description,
                    streamUrl = streams.firstOrNull()?.url ?: mirror,
                    sizeHint = streams.firstOrNull()?.resolutions,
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
                        val streamUrl = info.streamUrl
                        if (streamUrl != null) {
                            DarkPill("Play") { onPlay(streamUrl) }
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
                            if (streamUrl != null && !downloading) {
                                scope.launch {
                                    downloading = true
                                    downloaded = false
                                    val entry = DownloadStore.download(info.movie.title, streamUrl) {
                                        downloadProgress = it
                                    }
                                    downloading = false
                                    downloaded = entry != null
                                }
                            }
                        }
                        DarkPill("Cast") {}
                    }

                    if (movie.provider == Provider.MovieBox && episodeCount > 0 && resourceId != null) {
                        Spacer(Modifier.height(Spacing.lg))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            items((1..episodeCount.coerceAtMost(24)).toList()) { ep ->
                                DarkPill("E$ep") {
                                    scope.launch {
                                        val streams = SharedMovieBoxClient.playStreams(
                                            movie.id, resourceId!!, se = 1, ep = ep,
                                        )
                                        val mirror = if (streams.isEmpty()) {
                                            SharedMovieBoxClient.resourceMirrors(movie.id, se = 1, ep = ep)
                                                .firstOrNull()?.playUrl
                                        } else null
                                        val url = streams.firstOrNull()?.url ?: mirror
                                        if (url != null) onPlay(url)
                                    }
                                }
                            }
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
