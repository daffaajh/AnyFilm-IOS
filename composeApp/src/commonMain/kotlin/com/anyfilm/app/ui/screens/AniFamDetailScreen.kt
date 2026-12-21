package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.PlaybackRequest
import com.anyfilm.app.data.PlaybackSubtitle
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.provider.AniFamEpisode
import com.anyfilm.app.data.provider.AniFamInfo
import com.anyfilm.app.data.provider.SharedAniFamClient
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.ChoicePill
import com.anyfilm.app.ui.components.ErrorBlock
import com.anyfilm.app.ui.components.LoadingBlock
import com.anyfilm.app.ui.components.NetworkImage
import com.anyfilm.app.ui.components.SectionEyebrow
import kotlinx.coroutines.launch

/** AniFam anime detail: track (sub/dub) + episode grid, self-contained. */
@Composable
fun AniFamDetailScreen(
    movie: Movie,
    onBack: () -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    var info by remember(movie.id) { mutableStateOf<AniFamInfo?>(null) }
    var episodes by remember(movie.id) { mutableStateOf<List<AniFamEpisode>>(emptyList()) }
    var track by remember(movie.id) { mutableStateOf("sub") }
    var loading by remember(movie.id) { mutableStateOf(true) }
    var error by remember(movie.id) { mutableStateOf<String?>(null) }
    var reload by remember(movie.id) { mutableStateOf(0) }
    var playError by remember(movie.id) { mutableStateOf<String?>(null) }
    var selectedEpisode by remember(movie.id) { mutableStateOf(1) }
    var busyEpisode by remember(movie.id) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(movie.id, reload) {
        loading = true
        error = null
        runCatching {
            val id = movie.id.toIntOrNull() ?: error("ID AniFam tidak valid")
            val detail = SharedAniFamClient.detail(id) ?: error("Detail AniFam tidak ditemukan")
            val eps = SharedAniFamClient.episodes(id)
            info = detail
            episodes = eps
            selectedEpisode = eps.firstOrNull()?.number ?: 1
        }.onFailure { error = it.message ?: "Network error" }
        loading = false
    }

    fun playEpisode(episode: AniFamEpisode) {
        scope.launch {
            busyEpisode = episode.number
            playError = null
            runCatching {
                val play = SharedAniFamClient.play(episode.id, track)
                    ?: error("Stream tidak tersedia untuk E${episode.number}")
                val source = play.sources.firstOrNull { it.url.isNotBlank() }
                    ?: error("Server tidak memberi stream")
                onPlay(
                    PlaybackRequest(
                        title = "${movie.title} · E${episode.number}",
                        streamUrl = source.url,
                        provider = Provider.AniFam,
                        subjectId = movie.id,
                        se = 1,
                        ep = episode.number,
                        isSeries = true,
                        cookie = source.headers.entries.joinToString("; ") { "${it.key}=${it.value}" },
                        posterUrl = movie.posterUrl,
                        initialSubtitles = source.subtitles.map { PlaybackSubtitle(it.label, it.url) },
                        introStartSec = source.skipIntro?.first,
                        introEndSec = source.skipIntro?.second,
                        episodeNumbers = episodes.map { it.number },
                        aniFamEpisodeIds = episodes.associate { it.number to it.id },
                        aniFamTrack = track,
                    ),
                )
            }.onFailure { playError = it.message ?: "Gagal memutar episode" }
            busyEpisode = null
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
            info == null -> LoadingBlock(label = "No details")
            else -> {
                val detail = info!!
                Column(Modifier.padding(horizontal = Spacing.lg)) {
                    Spacer(Modifier.height(Spacing.lg))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        NetworkImage(
                            url = detail.posterUrl,
                            modifier = Modifier.width(180.dp).aspectRatio(2f / 3f),
                            contentDescription = detail.title,
                        )
                    }
                    Spacer(Modifier.height(Spacing.lg))
                    Text(detail.title, style = EditorialType.headlineLg, color = TextHeadline)
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = listOfNotNull(
                            detail.type.takeIf { it.isNotBlank() },
                            detail.status.takeIf { it.isNotBlank() },
                            detail.score.takeIf { it > 0 }?.let { "★ $it" },
                            detail.duration.takeIf { it.isNotBlank() },
                        ).joinToString(" · "),
                        style = EditorialType.caption,
                        color = TextSecondary,
                    )

                    if (detail.genres.isNotEmpty()) {
                        Spacer(Modifier.height(Spacing.md))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            detail.genres.take(8).forEach { genre ->
                                Text(genre, style = EditorialType.caption, color = TextSecondary)
                            }
                        }
                    }

                    Spacer(Modifier.height(Spacing.lg))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        if (detail.subCount > 0) {
                            ChoicePill("Sub", selected = track == "sub") { track = "sub" }
                        }
                        if (detail.dubCount > 0) {
                            ChoicePill("Dub", selected = track == "dub") { track = "dub" }
                        }
                    }

                    if (detail.synopsis.isNotBlank()) {
                        Spacer(Modifier.height(Spacing.lg))
                        Text(
                            text = detail.synopsis,
                            style = EditorialType.body,
                            color = TextSecondary,
                            maxLines = 10,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (episodes.isNotEmpty()) {
                        Spacer(Modifier.height(Spacing.xl))
                        SectionEyebrow("Episode · ${episodes.size}")
                        Spacer(Modifier.height(Spacing.md))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            episodes.take(200).forEach { episode ->
                                ChoicePill(
                                    text = if (busyEpisode == episode.number) "…" else "E${episode.number}",
                                    selected = episode.number == selectedEpisode,
                                ) {
                                    selectedEpisode = episode.number
                                    playEpisode(episode)
                                }
                            }
                        }
                    }

                    playError?.let { message ->
                        Spacer(Modifier.height(Spacing.sm))
                        Text(message, style = EditorialType.caption, color = TextSecondary)
                    }
                    Spacer(Modifier.height(Spacing.huge))
                }
            }
        }
    }
}
