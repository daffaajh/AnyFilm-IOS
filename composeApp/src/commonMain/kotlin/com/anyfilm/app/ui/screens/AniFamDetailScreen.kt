package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyfilm.app.data.AppStorage
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.PlaybackRequest
import com.anyfilm.app.data.PlaybackSubtitle
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.WatchEntry
import com.anyfilm.app.data.WatchHistory
import com.anyfilm.app.data.backend.SharedBackendClient
import com.anyfilm.app.data.provider.AniFamEpisode
import com.anyfilm.app.data.provider.AniFamInfo
import com.anyfilm.app.data.provider.AniFamRelated
import com.anyfilm.app.data.provider.SharedAniFamClient
import com.anyfilm.app.theme.BadgeShape
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.CardShape
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.Ink
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.SurfaceDark
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextPrimary
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.ChoicePill
import com.anyfilm.app.ui.components.DarkPill
import com.anyfilm.app.ui.components.ErrorBlock
import com.anyfilm.app.ui.components.friendlyErrorMessage
import com.anyfilm.app.ui.components.LoadingBlock
import com.anyfilm.app.ui.components.NetworkImage
import com.anyfilm.app.ui.components.PlayMark
import com.anyfilm.app.ui.components.PosterCard
import com.anyfilm.app.ui.components.SectionEyebrow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Per-anime key for the last sub/dub choice. */
private fun aniFamTrackKey(animeId: String): String = "anifam_track_$animeId"

private fun savedAniFamTrack(animeId: String): String =
    AppStorage.getString(aniFamTrackKey(animeId))
        ?.takeIf { it == "sub" || it == "dub" }
        ?: "sub"

/**
 * AniFam anime detail: track (sub/dub) + titled episode list, last-track memory,
 * local continue-watching and related/recommended rows. Self-contained.
 */
@Composable
fun AniFamDetailScreen(
    movie: Movie,
    onBack: () -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    // The screen can open a related title without leaving the detail route.
    var activeMovie by remember(movie.id) { mutableStateOf(movie) }
    var backStack by remember(movie.id) { mutableStateOf<List<Movie>>(emptyList()) }
    var info by remember(activeMovie.id) { mutableStateOf<AniFamInfo?>(null) }
    var episodes by remember(activeMovie.id) { mutableStateOf<List<AniFamEpisode>>(emptyList()) }
    var track by remember(activeMovie.id) { mutableStateOf(savedAniFamTrack(activeMovie.id)) }
    var loading by remember(activeMovie.id) { mutableStateOf(true) }
    var error by remember(activeMovie.id) { mutableStateOf<String?>(null) }
    var reload by remember(activeMovie.id) { mutableStateOf(0) }
    var playError by remember(activeMovie.id) { mutableStateOf<String?>(null) }
    var selectedEpisode by remember(activeMovie.id) { mutableStateOf(1) }
    var busyEpisode by remember(activeMovie.id) { mutableStateOf<Int?>(null) }
    var watchlistSaved by remember(activeMovie.id) { mutableStateOf(false) }
    var watchlistBusy by remember(activeMovie.id) { mutableStateOf(false) }
    var watchlistMessage by remember(activeMovie.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    fun selectTrack(value: String) {
        track = value
        AppStorage.putString(aniFamTrackKey(activeMovie.id), value)
    }

    fun resetScroll() {
        scope.launch { runCatching { listState.scrollToItem(0) } }
    }

    fun goBack() {
        val previous = backStack.lastOrNull()
        if (previous == null) {
            onBack()
        } else {
            backStack = backStack.dropLast(1)
            activeMovie = previous
            resetScroll()
        }
    }

    fun openRelated(item: AniFamRelated) {
        val target = item.asMovie()
        if (target.id == activeMovie.id) return
        backStack = backStack + activeMovie
        activeMovie = target
        resetScroll()
    }

    LaunchedEffect(activeMovie.id, reload) {
        loading = true
        error = null
        playError = null
        info = null
        episodes = emptyList()
        runCatching {
            val id = activeMovie.id.toIntOrNull() ?: error("ID AniFam tidak valid")
            val detail = SharedAniFamClient.detail(id) ?: error("Detail AniFam tidak ditemukan")
            val list = SharedAniFamClient.episodes(id).sortedBy { it.number }
            info = detail
            episodes = list
            selectedEpisode = list.firstOrNull()?.number ?: 1
            // Keep the remembered track only while the title still provides it.
            if (track == "dub" && detail.dubCount == 0) selectTrack("sub")
            if (track == "sub" && detail.subCount == 0 && detail.dubCount > 0) selectTrack("dub")
        }.onFailure { error = it.message ?: "Network error" }
        loading = false
    }

    // Initial bookmark label for the title currently open (also when it changes via Related).
    LaunchedEffect(activeMovie.id) {
        if (!SharedBackendClient.isLoggedIn) return@LaunchedEffect
        val targetId = activeMovie.id
        try {
            val (watchlist, _) = SharedBackendClient.getLibrary()
            watchlistSaved = watchlist.any { it.id == targetId }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the "Simpan" label; the toggle itself reports real errors.
        }
    }

    fun toggleWatchlist() {
        if (watchlistBusy) return
        if (!SharedBackendClient.isLoggedIn) {
            watchlistMessage = "Masuk dulu di Profile"
            return
        }
        val target = activeMovie
        scope.launch {
            watchlistBusy = true
            watchlistMessage = null
            try {
                val ok = if (watchlistSaved) {
                    SharedBackendClient.removeWatchlist(target.id)
                } else {
                    SharedBackendClient.putWatchlist(
                        id = target.id,
                        title = target.title,
                        posterUrl = target.posterUrl,
                        provider = target.provider.name,
                    )
                }
                if (ok) {
                    watchlistSaved = !watchlistSaved
                } else {
                    watchlistMessage = "Server menolak perubahan watchlist."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                watchlistMessage = friendlyErrorMessage(error.message ?: "")
            } finally {
                watchlistBusy = false
            }
        }
    }

    fun playEpisode(episode: AniFamEpisode) {
        val useTrack = when {
            track == "dub" && episode.hasDub -> "dub"
            track == "sub" && episode.hasSub -> "sub"
            episode.hasSub -> "sub"
            episode.hasDub -> "dub"
            else -> track
        }
        if (useTrack != track) selectTrack(useTrack)
        selectedEpisode = episode.number
        val targetMovie = activeMovie
        val episodeNumbers = episodes.map { it.number }
        val episodeIds = episodes.associate { it.number to it.id }
        scope.launch {
            busyEpisode = episode.number
            playError = null
            runCatching {
                val play = SharedAniFamClient.play(episode.id, useTrack)
                    ?: error("Stream tidak tersedia untuk E${episode.number}")
                val source = play.sources.firstOrNull { it.url.isNotBlank() }
                    ?: error("Server tidak memberi stream")
                if (activeMovie.id != targetMovie.id) return@launch
                onPlay(
                    PlaybackRequest(
                        title = "${targetMovie.title} · E${episode.number}",
                        streamUrl = source.url,
                        provider = Provider.AniFam,
                        subjectId = targetMovie.id,
                        se = 1,
                        ep = episode.number,
                        isSeries = true,
                        cookie = source.headers.entries.joinToString("; ") { "${it.key}=${it.value}" },
                        posterUrl = targetMovie.posterUrl,
                        initialSubtitles = source.subtitles.map { PlaybackSubtitle(it.label, it.url) },
                        introStartSec = source.skipIntro?.first,
                        introEndSec = source.skipIntro?.second,
                        episodeNumbers = episodeNumbers,
                        aniFamEpisodeIds = episodeIds,
                        aniFamTrack = useTrack,
                    ),
                )
            }.onFailure { playError = it.message ?: "Gagal memutar episode" }
            busyEpisode = null
        }
    }

    val lastWatched: WatchEntry? = WatchHistory.entries
        .filter { it.subjectId == activeMovie.id || it.key.startsWith("${activeMovie.id}:") }
        .maxByOrNull { it.updatedAt }
    val continueEpisode = lastWatched?.let { entry ->
        episodes.firstOrNull { it.number == entry.ep }
            ?: episodes.minByOrNull { abs(it.number - entry.ep) }
    }

    Column(
        modifier
            .fillMaxSize()
            .background(CanvasDark),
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
                modifier = Modifier.clickable { goBack() },
            )
        }
        HorizontalDivider(color = HairlineDark)

        when {
            loading -> LoadingBlock()
            error != null -> ErrorBlock(error!!) { reload++ }
            info == null -> LoadingBlock(label = "No details")
            else -> {
                val detail = info!!
                val related = (detail.related + detail.recommended)
                    .distinctBy { it.id }
                    .filter { it.id != detail.id }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = Spacing.lg),
                ) {
                    item {
                        Spacer(Modifier.height(Spacing.lg))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            NetworkImage(
                                url = detail.posterUrl,
                                modifier = Modifier.width(118.dp).aspectRatio(2f / 3f),
                                contentDescription = detail.title,
                            )
                            Spacer(Modifier.width(Spacing.lg))
                            Column(Modifier.weight(1f)) {
                                Text(detail.title, style = EditorialType.headlineMd, color = TextHeadline)
                                Spacer(Modifier.height(Spacing.xs))
                                Text(
                                    text = listOfNotNull(
                                        detail.type.takeIf { it.isNotBlank() },
                                        detail.status.takeIf { it.isNotBlank() },
                                        detail.score.takeIf { it > 0 }?.let { "★ $it" },
                                        detail.duration.takeIf { it.isNotBlank() },
                                        episodes.size.takeIf { it > 0 }?.let { "$it eps" },
                                    ).joinToString(" · "),
                                    style = EditorialType.caption,
                                    color = TextSecondary,
                                )
                                if (detail.genres.isNotEmpty()) {
                                    Spacer(Modifier.height(Spacing.sm))
                                    Text(
                                        text = detail.genres.take(4).joinToString(" · "),
                                        style = EditorialType.caption,
                                        color = TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    if (detail.subCount > 0 || detail.dubCount > 0) {
                        item {
                            Spacer(Modifier.height(Spacing.lg))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                if (detail.subCount > 0) {
                                    ChoicePill("Sub", selected = track == "sub") { selectTrack("sub") }
                                }
                                if (detail.dubCount > 0) {
                                    ChoicePill("Dub", selected = track == "dub") { selectTrack("dub") }
                                }
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = listOfNotNull(
                                        detail.subCount.takeIf { it > 0 }?.let { "$it sub" },
                                        detail.dubCount.takeIf { it > 0 }?.let { "$it dub" },
                                    ).joinToString(" · "),
                                    style = EditorialType.caption,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }

                    item {
                        Spacer(Modifier.height(Spacing.md))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            DarkPill(
                                text = when {
                                    watchlistBusy -> "Memproses…"
                                    watchlistSaved -> "Tersimpan"
                                    else -> "Simpan"
                                },
                            ) { toggleWatchlist() }
                            val watchlistNote = watchlistMessage
                                ?: if (!SharedBackendClient.isLoggedIn) "Masuk dulu di Profile" else null
                            watchlistNote?.let { note ->
                                Text(
                                    text = note,
                                    style = EditorialType.caption,
                                    color = TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (lastWatched != null && continueEpisode != null) {
                        item {
                            Spacer(Modifier.height(Spacing.md))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(CardShape)
                                    .background(SurfaceDark)
                                    .clickable { playEpisode(continueEpisode) }
                                    .padding(Spacing.md),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = "Lanjut episode terakhir",
                                        style = EditorialType.caption,
                                        color = TextSecondary,
                                    )
                                    Spacer(Modifier.height(Spacing.xxs))
                                    Text(
                                        text = "E${continueEpisode.number} · ${continueEpisode.title}",
                                        style = EditorialType.headlineSm,
                                        color = TextHeadline,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (lastWatched.positionMs > 0) {
                                        Spacer(Modifier.height(Spacing.xxs))
                                        Text(
                                            text = "${lastWatched.positionLabel} · ${(lastWatched.progress * 100).toInt()}% ditonton",
                                            style = EditorialType.caption,
                                            color = TextSecondary,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(Spacing.md))
                                if (busyEpisode == continueEpisode.number) {
                                    Text("…", style = EditorialType.headlineSm, color = TextSecondary)
                                } else {
                                    PlayMark(Modifier.size(18.dp), tint = TextPrimary)
                                }
                            }
                        }
                    }

                    if (detail.synopsis.isNotBlank()) {
                        item {
                            Spacer(Modifier.height(Spacing.xl))
                            SectionEyebrow("Synopsis")
                            Spacer(Modifier.height(Spacing.sm))
                            Text(
                                text = detail.synopsis,
                                style = EditorialType.body,
                                color = TextSecondary,
                                maxLines = 10,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (episodes.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(Spacing.xl))
                            SectionEyebrow("Episode · ${episodes.size}")
                            Spacer(Modifier.height(Spacing.sm))
                        }
                        items(episodes, key = { it.id }) { episode ->
                            EpisodeRow(
                                episode = episode,
                                track = track,
                                busy = busyEpisode == episode.number,
                                selected = episode.number == selectedEpisode,
                                onClick = { playEpisode(episode) },
                            )
                        }
                    }

                    playError?.let { message ->
                        item {
                            Spacer(Modifier.height(Spacing.sm))
                            Text(message, style = EditorialType.caption, color = TextSecondary)
                        }
                    }

                    if (related.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(Spacing.xxl))
                            SectionEyebrow("Related")
                            Spacer(Modifier.height(Spacing.md))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                                items(related, key = { it.id }) { item ->
                                    PosterCard(
                                        title = item.title,
                                        meta = listOfNotNull(
                                            item.type.takeIf { it.isNotBlank() },
                                            item.episodeCount.takeIf { it > 0 }?.let { "$it eps" },
                                        ).joinToString(" · "),
                                        badge = item.relation
                                            .takeIf { it.isNotBlank() }
                                            ?.replace('_', ' ')
                                            ?.uppercase(),
                                        posterUrl = item.posterUrl.takeIf { it.isNotBlank() },
                                        onClick = { openRelated(item) },
                                    )
                                }
                            }
                        }
                    }

                    item { Spacer(Modifier.height(Spacing.huge)) }
                }
            }
        }
    }
}

/**
 * Episode row: number, title and per-episode sub/dub badges (the active track is
 * highlighted). Tapping it plays the episode on the best matching track.
 */
@Composable
private fun EpisodeRow(
    episode: AniFamEpisode,
    track: String,
    busy: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = episode.number.toString().padStart(2, '0'),
                style = EditorialType.headlineSm,
                color = if (selected) TextHeadline else TextSecondary,
                modifier = Modifier.width(42.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = episode.title.ifBlank { "Episode ${episode.number}" },
                    style = EditorialType.bodySm,
                    color = if (selected) TextHeadline else TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    if (episode.hasSub) TrackBadge("SUB", active = track == "sub")
                    if (episode.hasDub) TrackBadge("DUB", active = track == "dub")
                    if (!episode.hasSub && !episode.hasDub) {
                        Text("Belum ada track", style = EditorialType.caption, color = TextSecondary)
                    }
                }
            }
            Spacer(Modifier.width(Spacing.sm))
            if (busy) {
                Text("…", style = EditorialType.headlineSm, color = TextSecondary)
            } else {
                PlayMark(Modifier.size(12.dp), tint = if (selected) TextPrimary else TextSecondary)
            }
        }
        HorizontalDivider(color = HairlineDark)
    }
}

@Composable
private fun TrackBadge(label: String, active: Boolean) {
    Text(
        text = label,
        style = EditorialType.caption,
        color = if (active) Ink else TextSecondary,
        modifier = Modifier
            .clip(BadgeShape)
            .background(if (active) TextPrimary else Graphite)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}
