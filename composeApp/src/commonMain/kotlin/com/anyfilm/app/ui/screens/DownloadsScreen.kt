package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.backend.BackendLibraryItem
import com.anyfilm.app.data.backend.BackendNotification
import com.anyfilm.app.data.backend.SharedBackendClient
import com.anyfilm.app.data.download.DownloadEntry
import com.anyfilm.app.data.download.DownloadJob
import com.anyfilm.app.data.download.DownloadStatus
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.data.download.PlatformFiles
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.CardShape
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.LiveRed
import com.anyfilm.app.theme.Slate
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.SurfaceDark
import com.anyfilm.app.theme.SurfaceHigher
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextPrimary
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.ChoicePill
import com.anyfilm.app.ui.components.DarkPill
import com.anyfilm.app.ui.components.EmptyState
import com.anyfilm.app.ui.components.InlineError
import com.anyfilm.app.ui.components.LoadingBlock
import com.anyfilm.app.ui.components.NetworkImage
import com.anyfilm.app.ui.components.SectionEyebrow
import com.anyfilm.app.ui.formatBytes
import com.anyfilm.app.ui.formatEta
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Tabs of the library screen: offline downloads, account lists and the notification feed. */
private enum class DownloadsTab(val label: String) {
    Download("Download"),
    Watchlist("Watchlist"),
    Notifications("Notifikasi"),
}

@Composable
fun DownloadsScreen(
    onPlay: (DownloadEntry) -> Unit,
    modifier: Modifier = Modifier,
    onOpen: ((provider: String, id: String) -> Unit)? = null,
) {
    LaunchedEffect(Unit) { DownloadStore.load() }
    val entries = DownloadStore.entries
    val active = DownloadStore.active
    val groups = groupDownloads(entries.toList())

    var tab by remember { mutableStateOf(DownloadsTab.Download) }
    val backendScope = rememberCoroutineScope()

    // Watchlist/favourites from the account, reloaded when the tab opens or retry is pressed.
    var libraryLoading by remember { mutableStateOf(false) }
    var libraryError by remember { mutableStateOf<String?>(null) }
    var libraryNotice by remember { mutableStateOf<String?>(null) }
    var watchlist by remember { mutableStateOf(emptyList<BackendLibraryItem>()) }
    var favorites by remember { mutableStateOf(emptyList<BackendLibraryItem>()) }
    var libraryRefresh by remember { mutableStateOf(0) }
    var removingIds by remember { mutableStateOf(emptySet<String>()) }

    // Account notifications; read marks only live in this screen's state.
    var notificationsLoading by remember { mutableStateOf(false) }
    var notificationsError by remember { mutableStateOf<String?>(null) }
    var notifications by remember { mutableStateOf(emptyList<BackendNotification>()) }
    var notificationsRefresh by remember { mutableStateOf(0) }
    var readNotificationIds by remember { mutableStateOf(emptySet<String>()) }

    LaunchedEffect(tab, libraryRefresh) {
        if (tab != DownloadsTab.Watchlist) return@LaunchedEffect
        if (!SharedBackendClient.isLoggedIn) {
            watchlist = emptyList()
            favorites = emptyList()
            libraryError = null
            return@LaunchedEffect
        }
        libraryLoading = true
        libraryError = null
        try {
            val (watch, favs) = SharedBackendClient.getLibrary()
            watchlist = watch
            favorites = favs
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            libraryError = error.message?.takeIf { it.isNotBlank() } ?: "Gagal memuat watchlist."
        } finally {
            libraryLoading = false
        }
    }

    LaunchedEffect(tab, notificationsRefresh) {
        if (tab != DownloadsTab.Notifications) return@LaunchedEffect
        if (!SharedBackendClient.isLoggedIn) {
            notifications = emptyList()
            notificationsError = null
            return@LaunchedEffect
        }
        notificationsLoading = true
        notificationsError = null
        try {
            notifications = SharedBackendClient.getNotifications(limit = 50)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            notificationsError = error.message?.takeIf { it.isNotBlank() } ?: "Gagal memuat notifikasi."
        } finally {
            notificationsLoading = false
        }
    }

    fun removeFromWatchlist(item: BackendLibraryItem) {
        if (item.id in removingIds) return
        backendScope.launch {
            removingIds = removingIds + item.id
            libraryNotice = null
            try {
                if (SharedBackendClient.removeWatchlist(item.id)) {
                    watchlist = watchlist.filterNot { it.id == item.id }
                } else {
                    libraryNotice = "Server menolak menghapus \"${item.title.ifBlank { item.id }}\"."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                libraryNotice = error.message?.takeIf { it.isNotBlank() } ?: "Gagal menghapus, coba lagi."
            } finally {
                removingIds = removingIds - item.id
            }
        }
    }

    val clipboard = LocalClipboardManager.current
    var copiedPath by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(copiedPath) {
        if (copiedPath != null) {
            delay(2000)
            copiedPath = null
        }
    }
    val copyPath: (String) -> Unit = { path ->
        runCatching { clipboard.setText(AnnotatedString(path)) }
        // Fallback/share text: the path also lands in the console log.
        println("AnyFilm download path: $path")
        copiedPath = path
    }

    var freeBytes by remember { mutableStateOf(-1L) }
    LaunchedEffect(entries.size, active.size) {
        freeBytes = runCatching { PlatformFiles.freeSpace() }.getOrDefault(-1L)
    }
    val usedBytes = entries.sumOf { it.sizeBytes } + active.sumOf { it.bytesReceived }

    var deleteTarget by remember { mutableStateOf<DownloadEntry?>(null) }
    val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }
    // Read the expand state here so LazyColumn's item list is rebuilt on toggle.
    val expandedKeys = groups
        .filter { group -> expandedGroups[group.key] ?: (group.entries.size == 1) }
        .map { it.key }
        .toSet()

    val queued = active.filter { it.status == DownloadStatus.Queued }
    val activeSummary = buildList {
        val running = active.count { it.status == DownloadStatus.Running }
        if (running > 0) add("$running aktif")
        if (queued.isNotEmpty()) add("${queued.size} antre")
        val paused = active.count { it.status == DownloadStatus.Paused }
        if (paused > 0) add("$paused dijeda")
        val failed = active.count { it.status == DownloadStatus.Failed }
        if (failed > 0) add("$failed gagal")
    }.joinToString(" · ")

    val downloadSubtitle = when {
        entries.isEmpty() && active.isEmpty() -> "Watch offline, anywhere"
        entries.isEmpty() -> "${active.size} unduhan berjalan"
        else -> "${entries.size} file · ${formatBytes(entries.sumOf { it.sizeBytes })} tersimpan"
    }
    val subtitle = when (tab) {
        DownloadsTab.Download -> downloadSubtitle
        DownloadsTab.Watchlist -> "Daftar simpanan dari akun kamu"
        DownloadsTab.Notifications -> "Kabar terbaru dari akun kamu"
    }

    Column(
        modifier
            .fillMaxSize()
            .background(CanvasDark),
    ) {
        Column(Modifier.padding(horizontal = Spacing.lg)) {
            Spacer(Modifier.height(Spacing.xl))
            Text("Downloads", style = EditorialType.headlineLg, color = TextHeadline)
            Spacer(Modifier.height(Spacing.xs))
            Text(subtitle, style = EditorialType.caption, color = TextSecondary)
            Spacer(Modifier.height(Spacing.lg))
            if (tab == DownloadsTab.Download) {
                StorageSummary(usedBytes = usedBytes, freeBytes = freeBytes)
                Spacer(Modifier.height(Spacing.lg))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = Spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DownloadsTab.entries.forEach { option ->
                ChoicePill(option.label, selected = tab == option) { tab = option }
            }
        }
        Spacer(Modifier.height(Spacing.md))
        HorizontalDivider(color = HairlineDark)

        LazyColumn(Modifier.weight(1f)) {
            if (tab == DownloadsTab.Download) {
                if (active.isNotEmpty()) {
                    item(key = "header-active") {
                        SectionHeader("In progress", trailing = activeSummary.ifEmpty { null })
                    }
                    items(items = active, key = { "job-${it.id}" }) { job ->
                        ActiveDownloadRow(
                            job = job,
                            queuePosition = if (job.status == DownloadStatus.Queued) {
                                queued.indexOfFirst { it.id == job.id }.let { if (it >= 0) it + 1 else 0 }
                            } else {
                                0
                            },
                            copied = copiedPath == DownloadStore.pathOf(job),
                            onCopyPath = { copyPath(DownloadStore.pathOf(job)) },
                        )
                        HorizontalDivider(color = HairlineDark)
                    }
                }

                if (entries.isEmpty() && active.isEmpty()) {
                    item(key = "empty") {
                        Column(Modifier.padding(horizontal = Spacing.lg)) {
                            Spacer(Modifier.height(Spacing.xxl))
                            Text("Belum ada film yang di-download.", style = EditorialType.headlineSm, color = TextHeadline)
                            Spacer(Modifier.height(Spacing.xs))
                            Text(
                                text = "Buka detail film lalu tekan Download. File disimpan di folder Documents app sehingga bisa diputar tanpa internet.",
                                style = EditorialType.bodySm,
                                color = TextSecondary,
                            )
                        }
                    }
                } else if (entries.isNotEmpty()) {
                    item(key = "header-library") {
                        SectionHeader("Offline library", trailing = "${groups.size} judul · ${entries.size} file")
                    }
                    groups.forEach { group ->
                        if (group.isSeries) {
                            item(key = "group-${group.key}") {
                                DownloadGroupHeader(
                                    group = group,
                                    expanded = group.key in expandedKeys,
                                    onToggle = { expandedGroups[group.key] = group.key !in expandedKeys },
                                )
                                HorizontalDivider(color = HairlineDark)
                            }
                            if (group.key in expandedKeys) {
                                items(items = group.entries, key = { "entry-${it.fileName}" }) { entry ->
                                    DownloadedRow(
                                        entry = entry,
                                        label = episodeTag(entry.title),
                                        copied = copiedPath == DownloadStore.pathOf(entry),
                                        onPlay = { onPlay(entry) },
                                        onCopyPath = { copyPath(DownloadStore.pathOf(entry)) },
                                        onDelete = { deleteTarget = entry },
                                    )
                                    HorizontalDivider(color = HairlineDark)
                                }
                            }
                        } else {
                            items(items = group.entries, key = { "entry-${it.fileName}" }) { entry ->
                                DownloadedRow(
                                    entry = entry,
                                    label = null,
                                    copied = copiedPath == DownloadStore.pathOf(entry),
                                    onPlay = { onPlay(entry) },
                                    onCopyPath = { copyPath(DownloadStore.pathOf(entry)) },
                                    onDelete = { deleteTarget = entry },
                                )
                                HorizontalDivider(color = HairlineDark)
                            }
                        }
                    }
                }
            } else if (tab == DownloadsTab.Watchlist) {
                libraryTabContent(
                    loggedIn = SharedBackendClient.isLoggedIn,
                    loading = libraryLoading,
                    error = libraryError,
                    notice = libraryNotice,
                    watchlist = watchlist,
                    favorites = favorites,
                    removingIds = removingIds,
                    onRetry = {
                        libraryNotice = null
                        libraryRefresh += 1
                    },
                    onRemove = { item -> removeFromWatchlist(item) },
                    onOpen = onOpen,
                )
            } else {
                notificationsTabContent(
                    loggedIn = SharedBackendClient.isLoggedIn,
                    loading = notificationsLoading,
                    error = notificationsError,
                    notifications = notifications,
                    readIds = readNotificationIds,
                    onRetry = { notificationsRefresh += 1 },
                    onMarkRead = { id -> readNotificationIds = readNotificationIds + id },
                )
            }

            item(key = "bottom-spacer") { Spacer(Modifier.height(Spacing.huge)) }
        }
    }

    val target = deleteTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = SurfaceDark,
            title = { Text("Hapus download?", style = EditorialType.headlineSm, color = TextHeadline) },
            text = {
                Column {
                    Text(
                        text = "\"${target.title}\" (${formatBytes(target.sizeBytes)}) akan dihapus dari perangkat.",
                        style = EditorialType.bodySm,
                        color = TextSecondary,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(target.fileName, style = EditorialType.caption, color = TextSecondary)
                }
            },
            confirmButton = {
                Text(
                    text = "Hapus",
                    style = EditorialType.button,
                    color = LiveRed,
                    modifier = Modifier
                        .clickable {
                            DownloadStore.delete(target)
                            deleteTarget = null
                        }
                        .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                )
            },
            dismissButton = {
                Text(
                    text = "Batal",
                    style = EditorialType.button,
                    color = TextSecondary,
                    modifier = Modifier
                        .clickable { deleteTarget = null }
                        .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                )
            },
        )
    }
}

// ── Account tabs ────────────────────────────────────────────────────────

/** Watchlist and favourites rows; shows the login prompt, errors and retry inline. */
private fun LazyListScope.libraryTabContent(
    loggedIn: Boolean,
    loading: Boolean,
    error: String?,
    notice: String?,
    watchlist: List<BackendLibraryItem>,
    favorites: List<BackendLibraryItem>,
    removingIds: Set<String>,
    onRetry: () -> Unit,
    onRemove: (BackendLibraryItem) -> Unit,
    onOpen: ((provider: String, id: String) -> Unit)?,
) {
    if (!loggedIn) {
        item(key = "library-login") {
            EmptyState(
                title = "Belum masuk",
                message = "Masuk dulu di Profile untuk sinkronisasi",
                eyebrow = "Akun",
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )
        }
        return
    }
    if (error != null) {
        item(key = "library-error") {
            InlineError(
                message = error,
                label = "Watchlist offline",
                onRetry = onRetry,
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )
        }
    }
    if (notice != null) {
        item(key = "library-notice") {
            InlineError(
                message = notice,
                label = "Gagal menghapus",
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )
        }
    }
    if (loading && watchlist.isEmpty() && favorites.isEmpty() && error == null) {
        item(key = "library-loading") { LoadingBlock(label = "Memuat daftar dari akun…") }
        return
    }
    if (watchlist.isEmpty() && favorites.isEmpty()) {
        if (error == null) {
            item(key = "library-empty") {
                EmptyState(
                    title = "Daftar masih kosong",
                    message = "Simpan film dari halaman detail supaya muncul di sini.",
                    eyebrow = "Sinkronisasi",
                    modifier = Modifier.padding(horizontal = Spacing.lg),
                )
            }
        }
        return
    }
    if (watchlist.isNotEmpty()) {
        item(key = "library-header-watchlist") {
            SectionHeader("Watchlist", trailing = "${watchlist.size} judul")
        }
        items(items = watchlist, key = { "library-watchlist-${it.id}" }) { item ->
            LibraryRow(
                item = item,
                removing = item.id in removingIds,
                onOpen = openAction(item, onOpen),
                onRemove = { onRemove(item) },
            )
            HorizontalDivider(color = HairlineDark)
        }
    }
    if (favorites.isNotEmpty()) {
        item(key = "library-header-favorites") {
            SectionHeader("Favorit", trailing = "${favorites.size} judul")
        }
        items(items = favorites, key = { "library-favorite-${it.id}" }) { item ->
            LibraryRow(
                item = item,
                removing = false,
                onOpen = openAction(item, onOpen),
                onRemove = null,
            )
            HorizontalDivider(color = HairlineDark)
        }
    }
}

/** Notification feed rows with a local read mark per item. */
private fun LazyListScope.notificationsTabContent(
    loggedIn: Boolean,
    loading: Boolean,
    error: String?,
    notifications: List<BackendNotification>,
    readIds: Set<String>,
    onRetry: () -> Unit,
    onMarkRead: (String) -> Unit,
) {
    if (!loggedIn) {
        item(key = "notif-login") {
            EmptyState(
                title = "Belum masuk",
                message = "Masuk dulu di Profile untuk sinkronisasi",
                eyebrow = "Akun",
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )
        }
        return
    }
    if (error != null) {
        item(key = "notif-error") {
            InlineError(
                message = error,
                label = "Notifikasi offline",
                onRetry = onRetry,
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )
        }
    }
    if (loading && notifications.isEmpty() && error == null) {
        item(key = "notif-loading") { LoadingBlock(label = "Memuat notifikasi…") }
        return
    }
    if (notifications.isEmpty()) {
        if (error == null) {
            item(key = "notif-empty") {
                EmptyState(
                    title = "Belum ada notifikasi",
                    message = "Kabar film baru dan pembaruan akun muncul di sini.",
                    eyebrow = "Notifikasi",
                    modifier = Modifier.padding(horizontal = Spacing.lg),
                )
            }
        }
        return
    }
    val unread = notifications.count { it.id !in readIds }
    item(key = "notif-header") {
        SectionHeader("Notifikasi", trailing = if (unread > 0) "$unread belum dibaca" else "Semua dibaca")
    }
    items(items = notifications, key = { "notif-${it.id}" }) { notification ->
        NotificationRow(
            notification = notification,
            read = notification.id in readIds,
            onMarkRead = { onMarkRead(notification.id) },
        )
        HorizontalDivider(color = HairlineDark)
    }
}

/**
 * Detail action for a saved item, only when the caller can navigate and the
 * stored provider/id are known.
 */
private fun openAction(
    item: BackendLibraryItem,
    onOpen: ((provider: String, id: String) -> Unit)?,
): (() -> Unit)? {
    if (onOpen == null || item.id.isBlank()) return null
    val provider = Provider.entries.firstOrNull {
        it.name.equals(item.provider.trim(), ignoreCase = true)
    } ?: return null
    return { onOpen(provider.name, item.id) }
}

/** Simple Indonesian relative time for an epoch timestamp (millis, or seconds). */
private fun relativeTime(epoch: Long): String {
    if (epoch <= 0) return ""
    val millis = if (epoch < 10_000_000_000L) epoch * 1000 else epoch
    val diff = (Clock.System.now().toEpochMilliseconds() - millis).coerceAtLeast(0)
    val minutes = diff / 60_000
    val hours = diff / 3_600_000
    val days = diff / 86_400_000
    return when {
        minutes < 1 -> "baru saja"
        minutes < 60 -> "$minutes menit lalu"
        hours < 24 -> "$hours jam lalu"
        days < 7 -> "$days hari lalu"
        days < 30 -> "${days / 7} minggu lalu"
        days < 365 -> "${days / 30} bulan lalu"
        else -> "${days / 365} tahun lalu"
    }
}

@Composable
private fun LibraryRow(
    item: BackendLibraryItem,
    removing: Boolean,
    onOpen: (() -> Unit)?,
    onRemove: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(48.dp)
                .aspectRatio(2f / 3f)
                .clip(CardShape)
                .background(SurfaceHigher),
        ) {
            if (item.posterUrl.isNotBlank()) {
                NetworkImage(url = item.posterUrl, modifier = Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title.ifBlank { item.id },
                style = EditorialType.headlineSm,
                color = TextHeadline,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Spacing.xxs))
            Text(
                text = buildString {
                    append(item.provider.ifBlank { "Provider tidak diketahui" })
                    if (item.year.isNotBlank()) append(" · ${item.year}")
                },
                style = EditorialType.caption,
                color = TextSecondary,
            )
            if (onOpen != null) {
                Spacer(Modifier.height(Spacing.xxs))
                Text("Buka detail", style = EditorialType.caption, color = TextPrimary)
            }
        }
        if (onRemove != null) {
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = if (removing) "Menghapus…" else "Hapus",
                style = EditorialType.caption,
                color = if (removing) Slate else TextSecondary,
                modifier = Modifier
                    .clickable(enabled = !removing, onClick = onRemove)
                    .padding(vertical = Spacing.xs, horizontal = Spacing.xs),
            )
        }
    }
}

@Composable
private fun NotificationRow(
    notification: BackendNotification,
    read: Boolean,
    onMarkRead: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!read) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(JazeeraOrange),
                )
                Spacer(Modifier.width(Spacing.xs))
            }
            Text(
                text = notification.title.ifBlank { "Notifikasi" },
                style = EditorialType.headlineSm,
                color = if (read) TextSecondary else TextHeadline,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = relativeTime(notification.createdAt),
                style = EditorialType.caption,
                color = if (read) Slate else TextSecondary,
            )
        }
        if (notification.message.isNotBlank()) {
            Spacer(Modifier.height(Spacing.xxs))
            Text(
                text = notification.message,
                style = EditorialType.bodySm,
                color = TextSecondary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (notification.url.isNotBlank()) {
                Text(
                    text = notification.url,
                    style = EditorialType.caption,
                    color = Slate,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Spacing.sm))
            } else {
                Spacer(Modifier.weight(1f))
            }
            Text(
                text = if (read) "Dibaca" else "Tandai dibaca",
                style = EditorialType.caption,
                color = if (read) Slate else TextPrimary,
                modifier = Modifier
                    .then(if (read) Modifier else Modifier.clickable(onClick = onMarkRead))
                    .padding(vertical = Spacing.xs, horizontal = Spacing.xs),
            )
        }
    }
}

// ── Grouping ─────────────────────────────────────────────────────────────

private val EpisodeMarker = Regex("""\sS\d+E\d+""", RegexOption.IGNORE_CASE)

/** "Show S1E4" -> "S1E4"; null when the title is not an episode. */
private fun episodeTag(title: String): String? {
    val match = EpisodeMarker.find(title) ?: return null
    return title.substring(match.range.first).trim().ifEmpty { null }
}

/** "Show S1E4" -> "Show"; null when the title is not an episode. */
private fun seriesKey(title: String): String? {
    val match = EpisodeMarker.find(title) ?: return null
    return title.substring(0, match.range.first).trim().ifEmpty { null }
}

private data class DownloadGroup(
    val key: String,
    val entries: List<DownloadEntry>,
) {
    val isSeries: Boolean = entries.any { episodeTag(it.title) != null }
    val totalBytes: Long = entries.sumOf { it.sizeBytes }
}

/** Groups finished downloads by show title so episodes collapse under one row. */
private fun groupDownloads(entries: List<DownloadEntry>): List<DownloadGroup> {
    val grouped = LinkedHashMap<String, MutableList<DownloadEntry>>()
    entries.forEach { entry ->
        val key = seriesKey(entry.title) ?: entry.title
        grouped.getOrPut(key) { mutableListOf() }.add(entry)
    }
    return grouped.map { (key, items) -> DownloadGroup(key, items) }
}

// ── Sections ────────────────────────────────────────────────────────────

@Composable
private fun SectionHeader(label: String, trailing: String? = null) {
    Column(Modifier.padding(horizontal = Spacing.lg)) {
        Spacer(Modifier.height(Spacing.lg))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionEyebrow(label)
            if (trailing != null) {
                Spacer(Modifier.weight(1f))
                Text(trailing, style = EditorialType.caption, color = TextSecondary)
            }
        }
        Spacer(Modifier.height(Spacing.sm))
    }
}

@Composable
private fun StorageSummary(usedBytes: Long, freeBytes: Long) {
    val totalBytes = if (freeBytes >= 0) usedBytes + freeBytes else -1L
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionEyebrow("Storage")
            Spacer(Modifier.weight(1f))
            Text(
                text = if (totalBytes > 0) {
                    "${formatBytes(usedBytes)} / ${formatBytes(totalBytes)}"
                } else {
                    "${formatBytes(usedBytes)} terpakai"
                },
                style = EditorialType.caption,
                color = TextSecondary,
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        ProgressBar(
            progress = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f,
            height = 4.dp,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = if (freeBytes >= 0) {
                "${formatBytes(freeBytes)} ruang bebas"
            } else {
                "Ruang penyimpanan tidak tersedia"
            },
            style = EditorialType.caption,
            color = TextSecondary,
        )
    }
}

// ── Downloaded library ──────────────────────────────────────────────────

@Composable
private fun DownloadGroupHeader(
    group: DownloadGroup,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (expanded) "▾" else "▸",
            style = EditorialType.headlineSm,
            color = TextSecondary,
            modifier = Modifier.width(Spacing.xxl),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = group.key,
                style = EditorialType.headlineSm,
                color = TextHeadline,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Spacing.xxs))
            Text(
                text = "${group.entries.size} episode · ${formatBytes(group.totalBytes)}",
                style = EditorialType.caption,
                color = TextSecondary,
            )
        }
        Text(
            text = if (expanded) "Tutup" else "Buka",
            style = EditorialType.caption,
            color = TextSecondary,
        )
    }
}

@Composable
private fun DownloadedRow(
    entry: DownloadEntry,
    label: String?,
    copied: Boolean,
    onPlay: () -> Unit,
    onCopyPath: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = label ?: entry.title,
                    style = EditorialType.headlineSm,
                    color = TextHeadline,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = buildString {
                        append(formatBytes(entry.sizeBytes))
                        append(" · tersimpan offline")
                        if (entry.subtitleFileName.isNotBlank()) append(" · subtitle")
                    },
                    style = EditorialType.caption,
                    color = TextSecondary,
                )
            }
            Spacer(Modifier.width(Spacing.sm))
            DarkPill("Putar", onClick = onPlay)
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (copied) "Path disalin ✓" else "Salin path",
                style = EditorialType.caption,
                color = if (copied) TextPrimary else TextSecondary,
                modifier = Modifier
                    .clickable(onClick = onCopyPath)
                    .padding(vertical = Spacing.xs, horizontal = Spacing.xs),
            )
            Text(
                text = "Hapus",
                style = EditorialType.caption,
                color = TextSecondary,
                modifier = Modifier
                    .clickable(onClick = onDelete)
                    .padding(vertical = Spacing.xs, horizontal = Spacing.xs),
            )
        }
    }
}

// ── Active downloads ───────────────────────────────────────────────────

@Composable
private fun ActiveDownloadRow(
    job: DownloadJob,
    queuePosition: Int,
    copied: Boolean,
    onCopyPath: () -> Unit,
) {
    Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = job.title,
                style = EditorialType.headlineSm,
                color = TextHeadline,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.sm))
            when (job.status) {
                DownloadStatus.Running -> DarkPill("Pause") { DownloadStore.pause(job) }
                DownloadStatus.Paused -> DarkPill("Resume") { DownloadStore.resume(job) }
                DownloadStatus.Failed -> DarkPill("Retry") { DownloadStore.resume(job) }
                DownloadStatus.Queued -> Text("Antrean", style = EditorialType.caption, color = TextSecondary)
                DownloadStatus.Completed -> {}
            }
            Text(
                text = "✕",
                style = EditorialType.bodySm,
                color = TextSecondary,
                modifier = Modifier
                    .clickable { job.cancel() }
                    .padding(horizontal = Spacing.xs, vertical = Spacing.sm),
            )
        }
        Spacer(Modifier.height(Spacing.xxs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = jobStatusText(job, queuePosition),
                style = EditorialType.caption,
                color = if (job.status == DownloadStatus.Failed) LiveRed else TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = if (copied) "Path disalin ✓" else "Salin path",
                style = EditorialType.caption,
                color = if (copied) TextPrimary else TextSecondary,
                modifier = Modifier
                    .clickable(onClick = onCopyPath)
                    .padding(vertical = Spacing.xs, horizontal = Spacing.xs),
            )
        }
        if (job.status != DownloadStatus.Failed) {
            Spacer(Modifier.height(Spacing.sm))
            ProgressBar(progress = job.progress)
        }
    }
}

private fun jobStatusText(job: DownloadJob, queuePosition: Int): String = when (job.status) {
    DownloadStatus.Queued -> buildString {
        append("Menunggu antrean")
        if (queuePosition > 0) append(" · posisi #$queuePosition")
        if (job.bytesReceived > 0) append(" · ${formatBytes(job.bytesReceived)} tersimpan")
    }
    DownloadStatus.Running -> buildString {
        append("${(job.progress * 100).toInt()}% · ${formatBytes(job.bytesReceived)}")
        if (job.totalBytes > 0) append(" / ${formatBytes(job.totalBytes)}")
        if (job.speedBytesPerSec > 0) append(" · ${formatBytes(job.speedBytesPerSec)}/s")
        if (job.etaSeconds >= 0) append(" · sisa ${formatEta(job.etaSeconds)}")
    }
    DownloadStatus.Paused -> buildString {
        append("Dijeda · ${(job.progress * 100).toInt()}% · ${formatBytes(job.bytesReceived)}")
        if (job.totalBytes > 0) append(" / ${formatBytes(job.totalBytes)}")
    }
    DownloadStatus.Failed -> job.error ?: "Download gagal"
    DownloadStatus.Completed -> "Selesai"
}

@Composable
private fun ProgressBar(progress: Float, height: Dp = 2.dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .background(Graphite),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(height)
                .background(TextPrimary),
        )
    }
}
