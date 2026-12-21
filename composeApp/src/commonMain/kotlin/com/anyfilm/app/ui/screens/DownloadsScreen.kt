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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.anyfilm.app.data.download.DownloadEntry
import com.anyfilm.app.data.download.DownloadJob
import com.anyfilm.app.data.download.DownloadStatus
import com.anyfilm.app.data.download.DownloadStore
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

@Composable
fun DownloadsScreen(
    onPlay: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { DownloadStore.load() }
    val entries = DownloadStore.entries
    val active = DownloadStore.active
    var deleteTarget by remember { mutableStateOf<DownloadEntry?>(null) }

    Column(
        modifier
            .fillMaxSize()
            .background(CanvasDark),
    ) {
        Column(Modifier.padding(horizontal = Spacing.lg)) {
            Spacer(Modifier.height(Spacing.xl))
            Text("Downloads", style = EditorialType.headlineLg, color = TextHeadline)
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = if (entries.isEmpty()) {
                    "Watch offline, anywhere"
                } else {
                    "${entries.size} judul · ${formatBytes(entries.sumOf { it.sizeBytes })} tersimpan"
                },
                style = EditorialType.caption,
                color = TextSecondary,
            )
            Spacer(Modifier.height(Spacing.xl))
        }
        HorizontalDivider(color = HairlineDark)

        LazyColumn(Modifier.weight(1f)) {
            if (active.isNotEmpty()) {
                item { SectionHeader("In progress") }
                items(active, key = { it.id }) { job ->
                    ActiveDownloadRow(job)
                    HorizontalDivider(color = HairlineDark)
                }
            }

            if (entries.isEmpty() && active.isEmpty()) {
                item {
                    Column(Modifier.padding(horizontal = Spacing.lg)) {
                        Spacer(Modifier.height(Spacing.xxl))
                        SectionEyebrow("Storage")
                        Spacer(Modifier.height(Spacing.md))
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
                item { SectionHeader("Offline library") }
                items(entries, key = { it.fileName }) { entry ->
                    DownloadedRow(
                        entry = entry,
                        onPlay = { onPlay(entry.title, DownloadStore.pathOf(entry)) },
                        onDelete = { deleteTarget = entry },
                    )
                    HorizontalDivider(color = HairlineDark)
                }
            }

            item { Spacer(Modifier.height(Spacing.huge)) }
        }
    }

    val target = deleteTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = SurfaceDark,
            title = { Text("Hapus download?", style = EditorialType.headlineSm, color = TextHeadline) },
            text = {
                Text(
                    text = "\"${target.title}\" (${formatBytes(target.sizeBytes)}) akan dihapus dari perangkat.",
                    style = EditorialType.bodySm,
                    color = TextSecondary,
                )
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

@Composable
private fun SectionHeader(label: String) {
    Column(Modifier.padding(horizontal = Spacing.lg)) {
        Spacer(Modifier.height(Spacing.lg))
        SectionEyebrow(label)
        Spacer(Modifier.height(Spacing.sm))
    }
}

@Composable
private fun DownloadedRow(
    entry: DownloadEntry,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(entry.title, style = EditorialType.headlineSm, color = TextHeadline)
            Spacer(Modifier.height(Spacing.xxs))
            Text(
                text = "${formatBytes(entry.sizeBytes)} · tersimpan offline",
                style = EditorialType.caption,
                color = TextSecondary,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            DarkPill("Play") { onPlay() }
            Text(
                text = "Hapus",
                style = EditorialType.caption,
                color = TextSecondary,
                modifier = Modifier
                    .clickable(onClick = onDelete)
                    .padding(horizontal = Spacing.xs, vertical = Spacing.sm),
            )
        }
    }
}

@Composable
private fun ActiveDownloadRow(job: DownloadJob) {
    Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(job.title, style = EditorialType.headlineSm, color = TextHeadline)
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = jobStatusText(job),
                    style = EditorialType.caption,
                    color = if (job.status == DownloadStatus.Failed) LiveRed else TextSecondary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                when (job.status) {
                    DownloadStatus.Running -> DarkPill("Pause") { DownloadStore.pause(job) }
                    DownloadStatus.Paused -> DarkPill("Resume") { DownloadStore.resume(job) }
                    DownloadStatus.Failed -> DarkPill("Retry") { DownloadStore.resume(job) }
                    DownloadStatus.Queued -> Text("Queued", style = EditorialType.caption, color = TextSecondary)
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
        }
        if (job.status != DownloadStatus.Failed) {
            Spacer(Modifier.height(Spacing.sm))
            Box(Modifier.fillMaxWidth().height(2.dp).background(Graphite)) {
                Box(
                    Modifier
                        .fillMaxWidth(job.progress.coerceIn(0f, 1f))
                        .height(2.dp)
                        .background(TextPrimary),
                )
            }
        }
    }
}

private fun jobStatusText(job: DownloadJob): String = when (job.status) {
    DownloadStatus.Queued -> "Menunggu antrean…"
    DownloadStatus.Running -> buildString {
        append("${(job.progress * 100).toInt()}% · ${formatBytes(job.bytesReceived)}")
        if (job.totalBytes > 0) append(" / ${formatBytes(job.totalBytes)}")
        if (job.speedBytesPerSec > 0) append(" · ${formatBytes(job.speedBytesPerSec)}/s")
        if (job.etaSeconds >= 0) append(" · sisa ${formatEta(job.etaSeconds)}")
    }
    DownloadStatus.Paused -> buildString {
        append("Dijeda · ${formatBytes(job.bytesReceived)}")
        if (job.totalBytes > 0) append(" / ${formatBytes(job.totalBytes)}")
    }
    DownloadStatus.Failed -> job.error ?: "Download gagal"
    DownloadStatus.Completed -> "Selesai"
}
