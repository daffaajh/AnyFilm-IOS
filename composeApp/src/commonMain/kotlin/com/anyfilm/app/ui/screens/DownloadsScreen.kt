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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextPrimary
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.ChoicePill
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

    Column(
        modifier
            .fillMaxSize()
            .background(CanvasDark)
            .verticalScroll(rememberScrollState()),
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

        if (active.isNotEmpty()) {
            Column(Modifier.padding(horizontal = Spacing.lg)) {
                Spacer(Modifier.height(Spacing.lg))
                SectionEyebrow("In progress")
                Spacer(Modifier.height(Spacing.sm))
            }
            active.forEach { job ->
                ActiveDownloadRow(job)
                HorizontalDivider(color = HairlineDark)
            }
        }

        if (entries.isEmpty() && active.isEmpty()) {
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
                Spacer(Modifier.height(Spacing.huge))
            }
        } else if (entries.isNotEmpty()) {
            Column(Modifier.padding(horizontal = Spacing.lg)) {
                Spacer(Modifier.height(Spacing.lg))
                SectionEyebrow("Offline library")
                Spacer(Modifier.height(Spacing.sm))
            }
            entries.forEach { entry ->
                DownloadedRow(entry) { onPlay(entry.title, DownloadStore.pathOf(entry)) }
                HorizontalDivider(color = HairlineDark)
            }
            Spacer(Modifier.height(Spacing.huge))
        }
    }
}

@Composable
private fun DownloadedRow(entry: DownloadEntry, onPlay: () -> Unit) {
    var confirmDelete by remember(entry.fileName) { mutableStateOf(false) }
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
            ChoicePill(if (confirmDelete) "Hapus?" else "Delete", selected = confirmDelete) {
                if (confirmDelete) DownloadStore.delete(entry) else confirmDelete = true
            }
        }
    }
    if (confirmDelete) {
        Text(
            text = "Ketuk Hapus? sekali lagi untuk menghapus file.",
            style = EditorialType.caption,
            color = TextSecondary,
            modifier = Modifier.padding(horizontal = Spacing.lg).padding(bottom = Spacing.sm),
        )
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
                    text = when (job.status) {
                        DownloadStatus.Running -> buildString {
                            append("${(job.progress * 100).toInt()}% · ")
                            append(formatBytes(job.bytesReceived))
                            if (job.totalBytes > 0) append(" / ${formatBytes(job.totalBytes)}")
                            if (job.speedBytesPerSec > 0) append(" · ${formatBytes(job.speedBytesPerSec)}/s")
                            if (job.etaSeconds >= 0) append(" · sisa ${formatEta(job.etaSeconds)}")
                        }
                        DownloadStatus.Failed -> job.error ?: "Download gagal"
                        DownloadStatus.Completed -> "Selesai"
                    },
                    style = EditorialType.caption,
                    color = TextSecondary,
                )
            }
            when (job.status) {
                DownloadStatus.Running -> Text(
                    text = "✕",
                    style = EditorialType.bodySm,
                    color = TextSecondary,
                    modifier = Modifier.clickable { job.cancel() },
                )
                DownloadStatus.Failed -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    DarkPill("Retry") {
                        DownloadStore.start(job.title, job.url, job.headers)
                        DownloadStore.dismiss(job)
                    }
                    Text(
                        text = "✕",
                        style = EditorialType.bodySm,
                        color = TextSecondary,
                        modifier = Modifier.clickable { DownloadStore.dismiss(job) },
                    )
                }
                DownloadStatus.Completed -> {}
            }
        }
        if (job.status == DownloadStatus.Running) {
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

