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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.DarkPill
import com.anyfilm.app.ui.components.SectionEyebrow

@Composable
fun DownloadsScreen(
    onPlay: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { DownloadStore.load() }
    val entries = DownloadStore.entries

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
            Text("Watch offline, anywhere", style = EditorialType.caption, color = TextSecondary)
            Spacer(Modifier.height(Spacing.xl))
        }
        HorizontalDivider(color = HairlineDark)

        if (entries.isEmpty()) {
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
        } else {
            Column(Modifier.padding(horizontal = Spacing.lg)) {
                Spacer(Modifier.height(Spacing.lg))
                SectionEyebrow("Offline library")
                Spacer(Modifier.height(Spacing.sm))
            }
            entries.forEach { entry ->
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
                            text = "${entry.sizeBytes / (1024 * 1024)} MB · offline",
                            style = EditorialType.caption,
                            color = TextSecondary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                        DarkPill("Play") { onPlay(entry.title, DownloadStore.pathOf(entry)) }
                        Text(
                            text = "✕",
                            style = EditorialType.bodySm,
                            color = TextSecondary,
                            modifier = Modifier.clickable { DownloadStore.delete(entry) },
                        )
                    }
                }
                HorizontalDivider(color = HairlineDark)
            }
            Spacer(Modifier.height(Spacing.huge))
        }
    }
}
