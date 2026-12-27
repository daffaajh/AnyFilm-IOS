package com.anyfilm.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.RealtimeEvent
import com.anyfilm.app.data.RealtimeHub
import com.anyfilm.app.data.SyncService
import com.anyfilm.app.data.WatchEntry
import com.anyfilm.app.data.WatchHistory
import com.anyfilm.app.data.backend.SharedBackendClient
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.data.provider.SharedMovieBoxClient
import com.anyfilm.app.theme.Amber
import com.anyfilm.app.theme.AnyFilmTheme
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.LiveRed
import com.anyfilm.app.theme.Slate
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.Success
import com.anyfilm.app.theme.SurfaceDark
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.BottomBar
import com.anyfilm.app.ui.components.DarkPill
import com.anyfilm.app.ui.components.DownloadBanner
import com.anyfilm.app.ui.components.MinTouchTarget
import com.anyfilm.app.ui.screens.DetailScreen
import com.anyfilm.app.ui.screens.DownloadsScreen
import com.anyfilm.app.ui.screens.HomeScreen
import com.anyfilm.app.ui.screens.PlayerScreen
import com.anyfilm.app.ui.screens.ProfileScreen
import com.anyfilm.app.ui.screens.SearchScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface Route {
    data object Home : Route
    data object Search : Route
    data object Downloads : Route
    data object Profile : Route
    data class Detail(val movie: Movie) : Route
    data class Player(val request: PlaybackRequest) : Route
}

private val Tabs = listOf(Route.Home, Route.Search, Route.Downloads, Route.Profile)

/** How long each realtime banner stays before dismissing itself. */
private const val EVENT_BANNER_MS = 8_000L
private const val HANDOFF_BANNER_MS = 15_000L

/** isLoggedIn is a plain getter, so the shell polls it. */
private const val LOGIN_POLL_MS = 2_000L

/** Same film, even when the metadata differs between entry points. */
private fun isSameDetail(a: Route, b: Route): Boolean =
    a is Route.Detail && b is Route.Detail &&
        a.movie.id == b.movie.id && a.movie.provider == b.movie.provider

@Composable
fun App() {
    AnyFilmTheme {
        val backStack = remember { mutableStateListOf<Route>(Route.Home) }
        val current = backStack.last()
        var realtimeBanner by remember { mutableStateOf<RealtimeEvent?>(null) }
        val handoffScope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            DownloadStore.load()
            WatchHistory.load()
        }

        // isLoggedIn is a plain getter, not snapshot state, and login/logout can
        // happen on any screen; poll it so the shell follows the account.
        var loggedIn by remember { mutableStateOf(SharedBackendClient.isLoggedIn) }
        LaunchedEffect(Unit) {
            while (true) {
                loggedIn = SharedBackendClient.isLoggedIn
                delay(LOGIN_POLL_MS)
            }
        }

        // Backend sync and the realtime channel live exactly while the account
        // is signed in: the keyed effect stops both on logout and the services'
        // own guards make a repeated start a no-op.
        LaunchedEffect(loggedIn) {
            if (!loggedIn) {
                // Logged out: drop the stale connection state and any banner.
                RealtimeHub.lastEvent = null
                realtimeBanner = null
                return@LaunchedEffect
            }
            try {
                SyncService.start()
                RealtimeHub.start()
                awaitCancellation()
            } finally {
                RealtimeHub.stop()
                SyncService.stop()
            }
        }

        // Only events that deserve a banner replace the current one; a ready
        // event also (re)starts history sync after an in-app login, since
        // isLoggedIn is not observable state. ready/presence/handoff-sent
        // otherwise just update the hub state.
        LaunchedEffect(RealtimeHub.lastEvent) {
            val event = RealtimeHub.lastEvent
            when (event?.type) {
                RealtimeEvent.Type.Ready -> SyncService.start()
                RealtimeEvent.Type.NewFilm -> realtimeBanner = event
                RealtimeEvent.Type.PlaybackConflict -> realtimeBanner = event
                RealtimeEvent.Type.Handoff -> {
                    // A handoff requested by this very device must not banner here.
                    val target = event.session?.deviceId
                    if (target.isNullOrEmpty() || target != SharedBackendClient.currentDevice?.id) {
                        realtimeBanner = event
                    }
                }
                else -> Unit
            }
        }

        // One banner at a time: a newer event replaces the current banner, and
        // each banner dismisses itself after a short read window (longer for a
        // handoff, which carries an action).
        LaunchedEffect(realtimeBanner) {
            val banner = realtimeBanner ?: return@LaunchedEffect
            delay(if (banner.type == RealtimeEvent.Type.Handoff) HANDOFF_BANNER_MS else EVENT_BANNER_MS)
            if (realtimeBanner === banner) realtimeBanner = null
        }

        // Push without piling duplicates: an identical route on top is a no-op
        // and reopening an already-open Detail pops back to it instead.
        val push: (Route) -> Unit = { route ->
            val existing = when {
                backStack.last() == route -> backStack.lastIndex
                route is Route.Detail -> backStack.indexOfLast { isSameDetail(it, route) }
                else -> -1
            }
            if (existing >= 0) {
                while (backStack.lastIndex > existing) backStack.removeAt(backStack.lastIndex)
            } else {
                backStack.add(route)
            }
        }
        val pop: () -> Unit = {
            if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        }
        // Tabs are roots: selecting one replaces the stack instead of stacking,
        // and selecting the current tab changes nothing.
        val selectTab: (Int) -> Unit = { index ->
            val tab = Tabs[index]
            if (backStack.last() != tab) {
                backStack.clear()
                backStack.add(tab)
            }
        }
        // The banner opens Downloads on top of the current screen so back
        // returns to where it was opened from.
        val openDownloads: () -> Unit = {
            if (backStack.last() != Route.Downloads) push(Route.Downloads)
        }
        // Tapping the connection strip forces a fresh handshake. Clearing the
        // last event turns the dot offline until the new connection reports in.
        val reconnectRealtime: () -> Unit = {
            RealtimeHub.stop()
            RealtimeHub.lastEvent = null
            RealtimeHub.start()
        }

        // Handoff: continue the other device's session here. Always resolve a
        // fresh stream on the receiving device (streamUrl = "") when subjectId
        // is known so we never hit another device's expired/IP-bound CDN link.
        val playHandoff: (RealtimeEvent) -> Unit = { event ->
            val session = event.session
            if (session != null) {
                handoffScope.launch {
                    val known = WatchHistory.entries.firstOrNull { entry ->
                        (!session.subjectId.isNullOrBlank() && entry.subjectId == session.subjectId) ||
                            (entry.title.isNotBlank() && entry.title.equals(session.title, ignoreCase = true))
                    }
                    var subjectId = session.subjectId?.takeIf { it.isNotBlank() }
                        ?: known?.subjectId?.takeIf { it.isNotBlank() }
                    var se = session.se ?: known?.se ?: 1
                    var ep = session.ep ?: known?.ep ?: 1
                    var isSeries = session.isSeries ?: known?.isSeries ?: (se > 1 || ep > 1)

                    if (subjectId.isNullOrBlank() && SharedBackendClient.isLoggedIn && session.title.isNotBlank()) {
                        try {
                            val remoteMatch = SharedBackendClient.getHistory(limit = 15, offset = 0)
                                .firstOrNull {
                                    it.title.isNotBlank() && it.title.equals(session.title, ignoreCase = true)
                                }
                            if (remoteMatch != null) {
                                if (remoteMatch.subjectId.isNotBlank()) subjectId = remoteMatch.subjectId
                                if (session.se == null && remoteMatch.season > 0) se = remoteMatch.season
                                if (session.ep == null && remoteMatch.episode > 0) ep = remoteMatch.episode
                                if (session.isSeries == null) {
                                    isSeries = isSeries || remoteMatch.season > 1 || remoteMatch.episode > 1
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        }
                    }

                    if (subjectId.isNullOrBlank() && session.streamUrl.isBlank() && session.title.isNotBlank()) {
                        try {
                            val results = SharedMovieBoxClient.searchMovies(session.title)
                            val match = results.firstOrNull { it.title.equals(session.title, ignoreCase = true) }
                                ?: results.firstOrNull()
                            if (match != null) subjectId = match.id
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        }
                    }

                    val resolvedUrl = if (!subjectId.isNullOrBlank()) {
                        ""
                    } else {
                        session.streamUrl.ifBlank { known?.streamUrl.orEmpty() }
                    }
                    val request = PlaybackRequest(
                        title = session.title.ifBlank { known?.title ?: "Lanjutkan menonton" },
                        streamUrl = resolvedUrl,
                        provider = if (!subjectId.isNullOrBlank()) Provider.MovieBox else Provider.Archive,
                        subjectId = subjectId?.takeIf { it.isNotBlank() },
                        resourceId = session.resourceId ?: known?.resourceId,
                        se = se,
                        ep = ep,
                        isSeries = isSeries,
                        cookie = if (resolvedUrl.isBlank()) "" else session.cookie.ifBlank { known?.cookie.orEmpty() },
                        posterUrl = session.posterUrl.ifBlank { known?.posterUrl.orEmpty() },
                    )
                    if (session.positionMs > 0) {
                        val historyId = request.subjectId ?: request.streamUrl
                        if (historyId.isNotBlank()) {
                            WatchHistory.save(
                                WatchEntry(
                                    key = WatchHistory.keyOf(historyId, request.se, request.ep),
                                    title = request.title,
                                    subjectId = request.subjectId.orEmpty(),
                                    resourceId = request.resourceId,
                                    se = request.se,
                                    ep = request.ep,
                                    isSeries = request.isSeries,
                                    positionMs = session.positionMs,
                                    durationMs = session.durationMs,
                                    posterUrl = request.posterUrl,
                                    streamUrl = request.streamUrl,
                                    cookie = request.cookie,
                                ),
                            )
                        }
                    }
                    if (backStack.lastOrNull() is Route.Player) {
                        backStack[backStack.lastIndex] = Route.Player(request)
                    } else {
                        push(Route.Player(request))
                    }
                }
            }
            realtimeBanner = null
        }

        val tabIndex = Tabs.indexOfFirst { it::class == current::class }
        // Pushed tab screens need a way back; Search draws its own header.
        val showShellBack = backStack.size > 1 && tabIndex >= 0 && current != Route.Search

        Column(Modifier.fillMaxSize().background(CanvasDark)) {
            if (showShellBack) {
                Text(
                    text = "‹ Back",
                    style = EditorialType.bodySm,
                    color = TextSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = pop)
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                )
                HorizontalDivider(color = HairlineDark)
            }
            realtimeBanner?.let { event ->
                RealtimeBanner(
                    event = event,
                    onDismiss = { realtimeBanner = null },
                    onPlayHandoff = { playHandoff(event) },
                )
            }
            Box(Modifier.weight(1f)) {
                when (current) {
                    Route.Home -> HomeScreen(
                        onSearch = { push(Route.Search) },
                        onOpen = { push(Route.Detail(it)) },
                        onResume = { entry ->
                            val freshMovieBox = entry.subjectId.isNotBlank()
                            push(
                                Route.Player(
                                    PlaybackRequest(
                                        title = entry.title,
                                        streamUrl = if (freshMovieBox) "" else entry.streamUrl,
                                        provider = if (freshMovieBox) Provider.MovieBox else Provider.Archive,
                                        subjectId = entry.subjectId.takeIf { it.isNotBlank() },
                                        resourceId = entry.resourceId,
                                        se = entry.se,
                                        ep = entry.ep,
                                        isSeries = entry.isSeries || entry.se > 1 || entry.ep > 1,
                                        cookie = if (freshMovieBox) "" else entry.cookie,
                                        posterUrl = entry.posterUrl,
                                    ),
                                ),
                            )
                        },
                    )

                    Route.Search -> SearchScreen(
                        onBack = pop,
                        onOpen = { push(Route.Detail(it)) },
                    )

                    Route.Downloads -> DownloadsScreen(
                        onPlay = { entry ->
                            push(
                                Route.Player(
                                    PlaybackRequest(
                                        title = entry.title,
                                        streamUrl = DownloadStore.pathOf(entry),
                                        localSubtitleFile = entry.subtitleFileName,
                                    ),
                                ),
                            )
                        },
                    )

                    Route.Profile -> ProfileScreen(onOpenDownloads = { push(Route.Downloads) })

                    is Route.Detail -> DetailScreen(
                        movie = current.movie,
                        onBack = pop,
                        onPlay = { push(Route.Player(it)) },
                        onOpen = { push(Route.Detail(it)) },
                        onGoDownloads = { push(Route.Downloads) },
                    )

                    is Route.Player -> PlayerScreen(
                        request = current.request,
                        onBack = pop,
                    )
                }
            }
            DownloadBanner(onOpenDownloads = openDownloads)
            if (tabIndex >= 0) {
                if (loggedIn) {
                    ConnectionIndicator(
                        online = RealtimeHub.lastEvent != null,
                        onReconnect = reconnectRealtime,
                    )
                }
                BottomBar(activeIndex = tabIndex, onSelect = selectTab)
            }
        }
    }
}

/**
 * Quiet connection strip above the tab bar: a dot plus the last known realtime
 * state. Tapping it forces a reconnect; it never navigates.
 */
@Composable
private fun ConnectionIndicator(online: Boolean, onReconnect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = if (online) "Sambung ulang" else "Coba sambung ulang",
                onClick = onReconnect,
            )
            .padding(horizontal = Spacing.lg, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .background(if (online) Success else Slate, CircleShape),
        )
        Spacer(Modifier.width(Spacing.xs))
        Text(
            text = if (online) "Backend online" else "Backend offline",
            style = EditorialType.caption,
            color = TextSecondary,
        )
    }
}

/**
 * In-app strip for backend events (never a system notification): a 2dp accent
 * rule, the event label, the headline, one line of context and the handoff
 * action. Dismissing only hides the strip; navigation is untouched.
 */
@Composable
private fun RealtimeBanner(
    event: RealtimeEvent,
    onDismiss: () -> Unit,
    onPlayHandoff: () -> Unit,
) {
    val handoff = event.type == RealtimeEvent.Type.Handoff
    val conflict = event.type == RealtimeEvent.Type.PlaybackConflict
    val accent = when {
        handoff -> Amber
        conflict -> LiveRed
        else -> JazeeraOrange
    }
    val ownerName = event.deviceName.ifBlank { "Perangkat lain" }
    val conflictMessage = event.message.ifBlank { "$ownerName sedang menonton, silahkan keluar" }
    Column(Modifier.fillMaxWidth().background(SurfaceDark)) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(accent))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = when {
                        handoff -> "LANJUTKAN"
                        conflict -> "SESI BENTROK"
                        else -> "FILM BARU"
                    },
                    style = EditorialType.labelBlack,
                    color = accent,
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = when {
                        handoff -> "Lanjutkan dari ${event.deviceName.ifBlank { "perangkat lain" }}"
                        conflict -> conflictMessage
                        else -> event.title.ifBlank { "Film baru tersedia" }
                    },
                    style = EditorialType.headlineSm,
                    color = TextHeadline,
                )
                val detail = when {
                    handoff -> {
                        val session = event.session
                        if (session == null) {
                            ""
                        } else {
                            val position = if (session.positionMs > 0) " · ${clockLabel(session.positionMs)}" else ""
                            "${session.title.ifBlank { "Sesi aktif" }}$position"
                        }
                    }
                    conflict -> "Hanya satu perangkat yang bisa menonton dalam satu akun."
                    else -> event.message
                }
                if (detail.isNotBlank()) {
                    Spacer(Modifier.height(Spacing.xxs))
                    Text(
                        text = detail,
                        style = EditorialType.bodySm,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (handoff) {
                    Spacer(Modifier.height(Spacing.sm))
                    DarkPill("Putar di sini", onClick = onPlayHandoff)
                }
            }
            Spacer(Modifier.width(Spacing.sm))
            Box(
                modifier = Modifier
                    .size(MinTouchTarget)
                    .clickable(onClickLabel = "Tutup", onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "✕", style = EditorialType.bodySm, color = TextSecondary)
            }
        }
        HorizontalDivider(color = HairlineDark)
    }
}

/** mm:ss (or h:mm:ss) for a millisecond position. */
private fun clockLabel(positionMs: Long): String {
    val totalSeconds = (positionMs / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "$minutes:${seconds.toString().padStart(2, '0')}"
    }
}
