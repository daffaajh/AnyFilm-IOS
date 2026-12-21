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
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anyfilm.app.data.Notifications
import com.anyfilm.app.data.WatchHistory
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.Paper
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.DarkPill
import com.anyfilm.app.ui.components.SectionEyebrow
import com.anyfilm.app.ui.formatBytes
import kotlinx.coroutines.delay

/**
 * Profile hub: playback info, offline library shortcut, notification
 * permission state and app metadata. One 24sp eyebrow max; every other
 * section uses the small black uppercase label with a hairline.
 */
@Composable
fun ProfileScreen(
    onOpenDownloads: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { DownloadStore.load() }
    val entries = DownloadStore.entries
    val totalBytes = entries.sumOf { it.sizeBytes }
    val history = WatchHistory.entries

    var permissionStatus by remember { mutableStateOf("Memeriksa…") }
    var permissionChecks by remember { mutableStateOf(0) }
    LaunchedEffect(permissionChecks) {
        // The iOS permission prompt answers asynchronously: give it a moment
        // before re-reading the status after "Minta izin" was tapped.
        if (permissionChecks > 0) delay(800)
        Notifications.authorizationStatus { permissionStatus = it }
    }

    Column(
        modifier
            .fillMaxSize()
            .background(CanvasDark)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.xl),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(48.dp).background(JazeeraOrange),
                contentAlignment = Alignment.Center,
            ) {
                Text("AF", style = EditorialType.headlineSm, color = Paper, fontSize = 20.sp)
            }
            Spacer(Modifier.width(Spacing.md))
            Column {
                Text("ANYFILM", style = EditorialType.headlineMd, color = TextHeadline, letterSpacing = 1.sp)
                Text("Streaming for iOS", style = EditorialType.caption, color = TextSecondary)
            }
        }
        HorizontalDivider(color = HairlineDark)

        // ── Pemutaran: the only 24sp eyebrow on this screen ──────────────
        Column(Modifier.padding(horizontal = Spacing.lg)) {
            Spacer(Modifier.height(Spacing.xxl))
            SectionEyebrow("Pemutaran")
        }
        SettingRow("Provider", "MovieBox · Internet Archive")
        SettingRow("Player", "AVPlayer · AirPlay")
        SettingRow("DNS", "Cloudflare · DoH proxy")
        SettingRow("Region", "Indonesia (ID)")

        // ── Offline ───────────────────────────────────────────────────────
        SmallSectionLabel("Offline")
        SettingRow("Downloads", "${entries.size} judul · ${formatBytes(totalBytes)}")
        ActionRow("Buka Downloads", onOpenDownloads)

        // ── Riwayat ───────────────────────────────────────────────────────
        SmallSectionLabel("Riwayat")
        SettingRow("Lanjutkan menonton", "${history.size} judul")
        history.take(3).forEach { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = EditorialType.headlineSm,
                        color = TextHeadline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${item.episodeLabel} · ${item.positionLabel}",
                        style = EditorialType.caption,
                        color = TextSecondary,
                    )
                }
                Text(
                    text = "✕",
                    style = EditorialType.bodySm,
                    color = TextSecondary,
                    modifier = Modifier
                        .clickable { WatchHistory.remove(item.key) }
                        .padding(horizontal = Spacing.xs, vertical = Spacing.sm),
                )
            }
            HorizontalDivider(color = HairlineDark)
        }
        if (history.isNotEmpty()) {
            ActionRow("Hapus riwayat") { WatchHistory.clear() }
        }

        // ── Notifikasi ────────────────────────────────────────────────────
        SmallSectionLabel("Notifikasi")
        SettingRow("Status izin", permissionStatus)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            DarkPill("Minta izin") {
                Notifications.requestPermission()
                permissionStatus = "Memeriksa…"
                permissionChecks += 1
            }
            DarkPill("Kirim test") {
                Notifications.notify("AnyFilm", "Notifikasi uji dari halaman Profil.")
            }
        }
        if (permissionStatus == "Ditolak") {
            Text(
                text = "Izinkan lewat Settings iOS → AnyFilm → Notifikasi.",
                style = EditorialType.caption,
                color = TextSecondary,
                modifier = Modifier
                    .padding(horizontal = Spacing.lg)
                    .padding(bottom = Spacing.lg),
            )
        }
        HorizontalDivider(color = HairlineDark)

        // ── Tentang ───────────────────────────────────────────────────────
        SmallSectionLabel("Tentang")
        SettingRow("Versi", "1.0 · M2")
        SettingRow("Minimum iOS", "15.0")
        SettingRow("Dibuat dengan", "Compose Multiplatform")

        Spacer(Modifier.height(Spacing.huge))
    }
}

/** One row of label + value; long values truncate instead of wrapping. */
@Composable
private fun SettingRow(label: String, value: String) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = EditorialType.headlineSm, color = TextHeadline)
            Spacer(Modifier.width(Spacing.lg))
            Text(
                text = value,
                style = EditorialType.bodySm,
                color = TextSecondary,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(color = HairlineDark)
    }
}

/** Tappable navigation row with an editorial chevron. */
@Composable
private fun ActionRow(label: String, onClick: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = EditorialType.headlineSm, color = TextHeadline, modifier = Modifier.weight(1f))
            Text("›", style = EditorialType.headlineSm, color = TextSecondary)
        }
        HorizontalDivider(color = HairlineDark)
    }
}

/** Sub-section label: 14sp black uppercase + hairline (no orange bar). */
@Composable
private fun SmallSectionLabel(title: String) {
    Column(Modifier.padding(horizontal = Spacing.lg)) {
        Spacer(Modifier.height(Spacing.xxl))
        Text(
            text = title.uppercase(),
            style = EditorialType.labelBlack,
            color = TextHeadline,
        )
        Spacer(Modifier.height(Spacing.sm))
        HorizontalDivider(color = HairlineDark)
    }
}
