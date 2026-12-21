package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import com.anyfilm.app.data.ArchiveApi
import com.anyfilm.app.data.DubOption
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.MovieDetail
import com.anyfilm.app.data.PlaybackRequest
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.download.DownloadJob
import com.anyfilm.app.data.download.DownloadStatus
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.data.download.PlatformFiles
import com.anyfilm.app.data.mediaHeaders
import com.anyfilm.app.data.provider.MovieBoxDetailExtras
import com.anyfilm.app.data.provider.MovieBoxSeason
import com.anyfilm.app.data.provider.MovieBoxSubtitle
import com.anyfilm.app.data.provider.PlayStream
import com.anyfilm.app.data.provider.MovieBoxWebClient
import com.anyfilm.app.data.provider.ResourceItem
import com.anyfilm.app.data.provider.SharedMovieBoxClient
import com.anyfilm.app.data.provider.SharedMovieBoxWebClient
import com.anyfilm.app.data.provider.parseSeasons
import com.anyfilm.app.data.provider.playableStreams
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.LiveRed
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.ChoicePill
import com.anyfilm.app.ui.components.DarkPill
import com.anyfilm.app.ui.components.ErrorBlock
import com.anyfilm.app.ui.components.LoadingBlock
import com.anyfilm.app.ui.components.NetworkImage
import com.anyfilm.app.ui.components.PosterCard
import com.anyfilm.app.ui.components.SectionEyebrow
import com.anyfilm.app.ui.formatBytes
import com.anyfilm.app.ui.formatEta
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(
    movie: Movie,
    onBack: () -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    onOpen: (Movie) -> Unit,
    onGoDownloads: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (movie.provider == Provider.AniFam) {
        AniFamDetailScreen(movie = movie, onBack = onBack, onPlay = onPlay, modifier = modifier)
        return
    }
    var detail by remember(movie.id) { mutableStateOf<MovieDetail?>(null) }
    var related by remember(movie.id) { mutableStateOf<List<Movie>>(emptyList()) }
    var loading by remember(movie.id) { mutableStateOf(true) }
    var error by remember(movie.id) { mutableStateOf<String?>(null) }
    var reload by remember(movie.id) { mutableStateOf(0) }
    var extras by remember(movie.id) { mutableStateOf<MovieBoxDetailExtras?>(null) }
    var activeSubjectId by remember(movie.id) { mutableStateOf(movie.id) }
    var activeResourceId by remember(movie.id) { mutableStateOf<String?>(null) }
    var seasons by remember(movie.id) { mutableStateOf<List<MovieBoxSeason>>(emptyList()) }
    var activeSeason by remember(movie.id) { mutableStateOf(1) }
    var selectedEpisode by remember(movie.id) { mutableStateOf(1) }
    var playError by remember(movie.id) { mutableStateOf<String?>(null) }
    var downloadJob by remember(movie.id) { mutableStateOf<DownloadJob?>(null) }
    var downloadOptions by remember(movie.id) { mutableStateOf<ResolvedMedia?>(null) }
    var downloadIndex by remember(movie.id) { mutableStateOf(0) }
    var showDownloadSheet by remember(movie.id) { mutableStateOf(false) }
    var resolvingDownload by remember(movie.id) { mutableStateOf(false) }
    var downloadSeason by remember(movie.id) { mutableStateOf(1) }
    var downloadEpisode by remember(movie.id) { mutableStateOf(1) }
    var downloadSubjectId by remember(movie.id) { mutableStateOf(movie.id) }
    var downloadResourceId by remember(movie.id) { mutableStateOf<String?>(null) }
    var downloadSubtitles by remember(movie.id) { mutableStateOf<List<MovieBoxSubtitle>>(emptyList()) }
    var downloadSubtitle by remember(movie.id) { mutableStateOf<MovieBoxSubtitle?>(null) }
    var downloadSeasons by remember(movie.id) { mutableStateOf<List<MovieBoxSeason>>(emptyList()) }
    var freeSpaceBytes by remember(movie.id) { mutableStateOf(-1L) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(movie.id, activeSubjectId, reload) {
        loading = true
        error = null
        detail = null
        seasons = emptyList()
        playError = null
        if (movie.provider == Provider.MovieBox) {
            runCatching {
                val client = SharedMovieBoxClient
                val ex = client.detailExtras(activeSubjectId)
                extras = ex
                if (activeResourceId == null) activeResourceId = ex.resourceId
                val rid = activeResourceId ?: ex.resourceId
                val tv = ex.isTvShow || ex.seNum > 0
                val playStreams = if (rid != null) {
                    client.playStreams(
                        activeSubjectId,
                        rid,
                        se = if (tv) 1 else 0,
                        ep = if (tv) 1 else 0,
                    )
                } else {
                    emptyList()
                }
                val mirror = if (playStreams.isEmpty() && rid != null) {
                    client.resourceMirrors(activeSubjectId).firstOrNull()
                } else null

                if (rid != null && tv) {
                    val parsed = runCatching { parseSeasons(client.seasonInfo(activeSubjectId)) }
                        .getOrDefault(emptyList())
                    val fallbackEp = ex.resources.firstOrNull { it.resourceId == rid }?.totalEpisode
                        ?: ex.seNum
                    seasons = parsed.ifEmpty {
                        if (fallbackEp > 0) listOf(MovieBoxSeason(1, fallbackEp)) else emptyList()
                    }
                    if (seasons.none { it.se == activeSeason }) activeSeason = 1
                    if (episodeCountFor(seasons, activeSeason) < selectedEpisode) selectedEpisode = 1
                } else {
                    seasons = emptyList()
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

    val isSeries = seasons.isNotEmpty() || extras?.isTvShow == true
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
        isSeries = isSeries,
        dubs = dubChoices,
        cookie = cookie,
        posterUrl = movie.posterUrl,
        episodeNumbers = (1..episodeCountFor(seasons, activeSeason)).toList(),
    )

    /**
     * Fresh streams for the exact season/episode. Order: mobile BFF → public web
     * contract → resource mirror (mirrors can be previews/audio-only).
     */
    suspend fun resolve(
        se: Int,
        ep: Int,
        subjectId: String = activeSubjectId,
        resourceId: String? = activeResourceId,
    ): ResolvedMedia? {
        if (movie.provider != Provider.MovieBox) {
            val url = detail?.streamUrl ?: return null
            return ResolvedMedia(url, "", emptyList(), null)
        }
        val rid = resourceId ?: return null
        val client = SharedMovieBoxClient
        val mobile = client.playStreams(
            subjectId,
            rid,
            se = if (isSeries) se else 0,
            ep = if (isSeries) ep else 0,
        ).playableStreams()

        // The mobile API often only has HEVC/DASH; the web contract usually has H.264.
        val web = if (mobile.none { it.isH264 }) {
            runCatching {
                SharedMovieBoxWebClient.resolvePlay(
                    subjectId = subjectId,
                    title = movie.title,
                    detailUrl = extras?.detailUrl,
                    se = if (isSeries) se else 0,
                    ep = if (isSeries) ep else 0,
                )
            }.getOrNull()
        } else {
            null
        }
        val webStreams = web?.streams?.map { webStream ->
            PlayStream(
                format = "MP4",
                url = webStream.url,
                resolutions = webStream.resolution.toString(),
                size = webStream.size,
                id = webStream.id,
                codecName = webStream.codecName,
                signCookie = MovieBoxWebClient.WEB_MEDIA_COOKIE,
            )
        } ?: emptyList()

        // Movies have no seasons: resource/v2 must not receive se/ep filters.
        val mirror = if (mobile.isEmpty() && webStreams.isEmpty()) {
            client.resourceMirrors(
                subjectId,
                se = if (isSeries) se else 0,
                ep = if (isSeries) ep else 0,
            ).firstOrNull()
        } else {
            null
        }
        val mirrorStreams = listOfNotNull(
            mirror?.let { PlayStream(format = "MP4", url = it.playUrl, signCookie = it.signCookie) },
        )

        val ordered = (
            mobile.filter { it.isH264 } + webStreams + mobile.filterNot { it.isH264 } + mirrorStreams
            ).distinctBy { it.url }
        val stream = ordered.firstOrNull() ?: return null
        return ResolvedMedia(stream.url, stream.signCookie, ordered, mirror)
    }

    /** (Re)loads the download sheet for an exact season/episode/audio choice. */
    fun loadDownloadOptions(se: Int, ep: Int, subjectId: String, resourceId: String?) {
        scope.launch {
            resolvingDownload = true
            playError = null
            freeSpaceBytes = PlatformFiles.freeSpace()
            if (downloadSeasons.isEmpty() && isSeries) {
                downloadSeasons = runCatching { parseSeasons(SharedMovieBoxClient.seasonInfo(subjectId)) }
                    .getOrDefault(emptyList())
                    .ifEmpty { seasons }
            }
            var rid = resourceId
            if (rid == null) {
                rid = runCatching { SharedMovieBoxClient.detailExtras(subjectId).resourceId }.getOrNull()
            }
            downloadResourceId = rid
            val media = if (rid != null) resolve(se, ep, subjectId, rid) else null
            downloadOptions = media
            downloadIndex = 0
            downloadSubtitles = if (rid != null) {
                runCatching {
                    SharedMovieBoxClient.subtitleTracks(
                        subjectId = subjectId,
                        resourceId = rid,
                        se = if (isSeries) se else 0,
                        ep = if (isSeries) ep else 0,
                        streamId = media?.streams?.firstOrNull()?.streamKey,
                    )
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            downloadSubtitle = null
            if (media == null) playError = "Tidak ada stream untuk di-download."
            resolvingDownload = false
        }
    }

    fun play(se: Int, ep: Int) {
        scope.launch {
            val resolved = resolve(se, ep)
            if (resolved == null) {
                playError = if (isSeries) {
                    "Tidak ada stream untuk S${se}E$ep. Coba server atau audio lain."
                } else {
                    "Tidak ada stream untuk judul ini. Coba server atau audio lain."
                }
                return@launch
            }
            playError = null
            onPlay(request(se, ep, resolved.url, resolved.cookie))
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
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        NetworkImage(
                            url = info.movie.posterUrl,
                            modifier = Modifier.width(180.dp).aspectRatio(2f / 3f),
                            contentDescription = info.movie.title,
                        )
                    }
                    Spacer(Modifier.height(Spacing.lg))
                    Text(info.movie.title, style = EditorialType.headlineLg, color = TextHeadline)
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = listOfNotNull(
                            movie.year,
                            extras?.resources?.size?.takeIf { it > 1 }?.let { "$it server" },
                            if (episodeCount > 0) "S$activeSeason · $episodeCount eps" else null,
                            if (isSeries) "E$selectedEpisode dipilih" else null,
                        ).joinToString(" · "),
                        style = EditorialType.caption,
                        color = TextSecondary,
                    )

                    Spacer(Modifier.height(Spacing.lg))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        DarkPill(if (isSeries) "Play S${activeSeason}E$selectedEpisode" else "Play") {
                            play(activeSeason, selectedEpisode)
                        }
                        val downloadLabel = when {
                            resolvingDownload -> "Menyiapkan…"
                            currentJob?.status == DownloadStatus.Running -> "Downloading ${(currentJob.progress * 100).toInt()}%"
                            currentJob?.status == DownloadStatus.Failed -> "Retry download"
                            downloaded -> "Saved ✓"
                            else -> "Download"
                        }
                        DarkPill(downloadLabel) {
                            if (currentJob?.status != DownloadStatus.Running && !resolvingDownload) {
                                downloadSeason = activeSeason
                                downloadEpisode = selectedEpisode
                                downloadSubjectId = activeSubjectId
                                downloadResourceId = activeResourceId
                                downloadSeasons = seasons
                                showDownloadSheet = true
                                loadDownloadOptions(downloadSeason, downloadEpisode, downloadSubjectId, downloadResourceId)
                            }
                        }
                    }
                    currentJob?.takeIf { it.status == DownloadStatus.Failed }?.error?.let { message ->
                        Spacer(Modifier.height(Spacing.xs))
                        Text(message, style = EditorialType.caption, color = TextSecondary)
                    }

                    if (showDownloadSheet && downloadOptions != null) {
                        val choices = downloadChoices(downloadOptions!!)
                        val selected = choices.getOrNull(downloadIndex)
                        Spacer(Modifier.height(Spacing.lg))
                        HorizontalDivider(color = HairlineDark)
                        Spacer(Modifier.height(Spacing.md))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionEyebrow("Download")
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "✕",
                                style = EditorialType.bodySm,
                                color = TextSecondary,
                                modifier = Modifier.clickable { showDownloadSheet = false },
                            )
                        }
                        Spacer(Modifier.height(Spacing.md))
                        Text(
                            text = if (isSeries) {
                                "${movie.title} · S${downloadSeason}E$downloadEpisode"
                            } else {
                                movie.title
                            },
                            style = EditorialType.headlineSm,
                            color = TextHeadline,
                        )
                        if (resolvingDownload) {
                            Spacer(Modifier.height(Spacing.sm))
                            Text("Memuat pilihan…", style = EditorialType.caption, color = TextSecondary)
                        }

                        if (downloadSeasons.size > 1) {
                            PickerLabel("Season")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                items(downloadSeasons) { season ->
                                    ChoicePill("S${season.se}", selected = season.se == downloadSeason) {
                                        downloadSeason = season.se
                                        downloadEpisode = 1
                                        loadDownloadOptions(downloadSeason, downloadEpisode, downloadSubjectId, downloadResourceId)
                                    }
                                }
                            }
                        }
                        val downloadEpisodeCount = episodeCountFor(downloadSeasons, downloadSeason)
                        if (downloadEpisodeCount > 0) {
                            PickerLabel("Episode")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                items((1..downloadEpisodeCount.coerceAtMost(100)).toList()) { episode ->
                                    ChoicePill("E$episode", selected = episode == downloadEpisode) {
                                        downloadEpisode = episode
                                        loadDownloadOptions(downloadSeason, downloadEpisode, downloadSubjectId, downloadResourceId)
                                    }
                                }
                            }
                        }
                        if (dubChoices.size > 1) {
                            PickerLabel("Audio")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                items(dubChoices) { dub ->
                                    ChoicePill(dub.label, selected = dub.subjectId == downloadSubjectId) {
                                        downloadSubjectId = dub.subjectId
                                        downloadResourceId = null
                                        loadDownloadOptions(downloadSeason, downloadEpisode, dub.subjectId, null)
                                    }
                                }
                            }
                        }

                        PickerLabel("Resolusi")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            itemsIndexed(choices) { index, option ->
                                ChoicePill(
                                    text = option.label + if (option.sizeBytes > 0) " · ${formatBytes(option.sizeBytes)}" else "",
                                    selected = index == downloadIndex,
                                ) { downloadIndex = index }
                            }
                        }

                        if (downloadSubtitles.isNotEmpty()) {
                            PickerLabel("Subtitle")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                item {
                                    ChoicePill("None", selected = downloadSubtitle == null) {
                                        downloadSubtitle = null
                                    }
                                }
                                items(downloadSubtitles, key = { it.url }) { subtitle ->
                                    ChoicePill(subtitle.label, selected = downloadSubtitle?.url == subtitle.url) {
                                        downloadSubtitle = subtitle
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(Spacing.md))
                        val speed = currentJob?.speedBytesPerSec?.takeIf { it > 0 } ?: 2_500_000L
                        Text(
                            text = when {
                                selected == null && downloadOptions!!.streams.any { it.isAdaptive } ->
                                    "HLS belum bisa di-download. Pilih server atau audio lain yang menyediakan MP4."
                                selected == null -> "Tidak ada sumber download."
                                selected.sizeBytes > 0 ->
                                    "Estimasi ${formatBytes(selected.sizeBytes)} · ± ${formatEta(selected.sizeBytes / speed)} " +
                                        "(@ ${formatBytes(speed)}/s)"
                                else -> "Ukuran tidak diketahui · estimasi mengikuti kecepatan jaringan"
                            },
                            style = EditorialType.caption,
                            color = TextSecondary,
                        )
                        if (freeSpaceBytes > 0) {
                            Spacer(Modifier.height(Spacing.xs))
                            Text(
                                text = "Sisa storage: ${formatBytes(freeSpaceBytes)}",
                                style = EditorialType.caption,
                                color = if (selected != null && selected.sizeBytes > freeSpaceBytes) {
                                    LiveRed
                                } else {
                                    TextSecondary
                                },
                            )
                        }
                        Spacer(Modifier.height(Spacing.md))
                        DarkPill("Download") {
                            val target = choices.getOrNull(downloadIndex) ?: return@DarkPill
                            if (freeSpaceBytes > 0 && target.sizeBytes > freeSpaceBytes) {
                                playError = "Storage tidak cukup untuk ukuran ini."
                                return@DarkPill
                            }
                            val title = if (isSeries) {
                                "${movie.title} S${downloadSeason}E$downloadEpisode"
                            } else {
                                movie.title
                            }
                            downloadJob = DownloadStore.start(
                                title = title,
                                url = target.url,
                                headers = mediaHeaders(target.cookie),
                                key = "$downloadSubjectId-S${downloadSeason}E$downloadEpisode",
                                subtitleUrl = downloadSubtitle?.url,
                                preferredHeight = target.preferredHeight,
                            )
                            showDownloadSheet = false
                            onGoDownloads()
                        }
                        Spacer(Modifier.height(Spacing.md))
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
                                        selectedEpisode = 1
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
                                        if (season.se != activeSeason) {
                                            activeSeason = season.se
                                            selectedEpisode = 1
                                        }
                                    }
                                }
                            }
                        }
                        if (episodeCount > 0) {
                            Spacer(Modifier.height(Spacing.lg))
                            SectionEyebrow("Episode · S$activeSeason")
                            Spacer(Modifier.height(Spacing.md))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                (1..episodeCount.coerceAtMost(100)).forEach { ep ->
                                    ChoicePill("E$ep", selected = ep == selectedEpisode) {
                                        selectedEpisode = ep
                                        play(activeSeason, ep)
                                    }
                                }
                            }
                        }
                    }

                    playError?.let { message ->
                        Spacer(Modifier.height(Spacing.sm))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(6.dp).background(LiveRed, CircleShape))
                            Spacer(Modifier.width(Spacing.xs))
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

/** Streams resolved for one season/episode, with the mirror fallback kept for downloads. */
private data class ResolvedMedia(
    val url: String,
    val cookie: String,
    val streams: List<PlayStream>,
    val mirror: ResourceItem?,
)

private data class DownloadOption(
    val label: String,
    val url: String,
    val cookie: String,
    val sizeBytes: Long,
    val preferredHeight: Int = 0,
)

private fun episodeCountFor(seasons: List<MovieBoxSeason>, season: Int): Int =
    seasons.firstOrNull { it.se == season }?.maxEp ?: 0

/** Small uppercase label above a picker row inside the download sheet. */
@Composable
private fun PickerLabel(text: String) {
    Spacer(Modifier.height(Spacing.md))
    Text(text.uppercase(), style = EditorialType.labelBlack, color = TextSecondary)
    Spacer(Modifier.height(Spacing.xs))
}

private fun downloadChoices(media: ResolvedMedia): List<DownloadOption> {
    // Highest resolution first (a download is not bound to AVPlayer's codec limits).
    val progressive = media.streams.filterNot { it.isAdaptive }
        .sortedWith(
            compareByDescending<PlayStream> { it.resolution }
                .thenByDescending { if (it.isH264) 1 else 0 },
        )
        .map { stream ->
            DownloadOption(
                label = stream.label + if (!stream.isH264 && stream.codecName.isNotBlank()) {
                    " ${stream.codecName.uppercase()}"
                } else {
                    ""
                },
                url = stream.url,
                cookie = stream.signCookie,
                sizeBytes = stream.size.toLongOrNull() ?: 0L,
            )
        }
    // Adaptive HLS downloads the best variant the playlist offers.
    val adaptive = media.streams.filter { it.isAdaptive }.map { stream ->
        DownloadOption("HLS · terbaik", stream.url, stream.signCookie, 0L)
    }
    if (progressive.isNotEmpty() || adaptive.isNotEmpty()) return progressive + adaptive
    val mirror = media.mirror ?: return emptyList()
    return listOf(DownloadOption("Mirror", mirror.playUrl, mirror.signCookie, 0L))
}
