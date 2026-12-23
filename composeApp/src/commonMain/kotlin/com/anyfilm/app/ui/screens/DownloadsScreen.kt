package com.anyfilm.app.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anyfilm.app.data.download.DownloadEntry
import com.anyfilm.app.data.download.DownloadJob
import com.anyfilm.app.data.download.DownloadStatus
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.data.download.PlatformFiles
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.LiveRed
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.SurfaceDark
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextPrimary
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.DarkPill
import com.anyfilm.app.ui.components.SectionEyebrow
import com.anyfilm.app.ui.formatBytes
import com.anyfilm.app.ui.formatEta
import kotlinx.coroutines.delay

@Composable
fun DownloadsScreen(
    onPlay: (DownloadEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { DownloadStore.load() }
    val entries = DownloadStore.entries
    val active = DownloadStore.active
    val groups = groupDownloads(entries.toList())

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

    val subtitle = when {
        entries.isEmpty() && active.isEmpty() -> "Watch offline, anywhere"
        entries.isEmpty() -> "${active.size} unduhan berjalan"
        else -> "${entries.size} file · ${formatBytes(entries.sumOf { it.sizeBytes })} tersimpan"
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
            StorageSummary(usedBytes = usedBytes, freeBytes = freeBytes)
            Spacer(Modifier.height(Spacing.xl))
        }
        HorizontalDivider(color = HairlineDark)

        LazyColumn(Modifier.weight(1f)) {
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
