package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anyfilm.app.data.AppStorage
import com.anyfilm.app.data.Notifications
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.WatchHistory
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.data.download.PlatformFiles
import com.anyfilm.app.data.network.DOH_PROVIDER_STORAGE_KEY
import com.anyfilm.app.data.network.DohProvider
import com.anyfilm.app.data.network.dnsProviders
import com.anyfilm.app.data.provider.DEFAULT_REGION
import com.anyfilm.app.data.provider.REGION_STORAGE_KEY
import com.anyfilm.app.data.provider.appliedMovieBoxRegion
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.LiveRed
import com.anyfilm.app.theme.Paper
import com.anyfilm.app.theme.Slate
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.SurfaceDark
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.ChoicePill
import com.anyfilm.app.ui.components.DarkPill
import com.anyfilm.app.ui.components.SectionEyebrow
import com.anyfilm.app.ui.formatBytes
import kotlinx.coroutines.delay

// Preferences live in AppStorage (NSUserDefaults on iOS) so they survive
// restarts. Region and DNS keys come from the code that reads them, so the
// picker and its consumer can never drift apart.
private const val KEY_PROVIDER = "pref_active_provider"

/** One selectable preference: the persisted value plus its Indonesian label. */
private data class PrefOption(val value: String, val label: String)

private val ProviderChoices = listOf(
    PrefOption(Provider.MovieBox.name, "MovieBox"),
    PrefOption(Provider.AniFam.name, "AniFam"),
    PrefOption(Provider.Archive.name, "Archive"),
)

private val RegionChoices = listOf(
    PrefOption(DEFAULT_REGION, "Indonesia (ID)"),
    PrefOption("SG", "Singapura (SG)"),
    PrefOption("US", "Amerika Serikat (US)"),
    PrefOption("JP", "Jepang (JP)"),
)

private val DnsChoices = dnsProviders.map { provider ->
    PrefOption(provider.name, if (provider == DohProvider.Off) "Nonaktif" else provider.label)
}

/**
 * Profile hub: source/network preferences, offline storage management,
 * watch history, notification permission state and app metadata. One 24sp
 * eyebrow max; every other section uses the small black uppercase label
 * with a hairline.
 */
@Composable
fun ProfileScreen(
    onOpenDownloads: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { DownloadStore.load() }
    val entries = DownloadStore.entries
    val active = DownloadStore.active
    val totalBytes = entries.sumOf { it.sizeBytes }
    val history = WatchHistory.entries
    var confirmClearDownloads by remember { mutableStateOf(false) }

    var freeBytes by remember { mutableStateOf(-1L) }
    LaunchedEffect(entries.size, active.size) {
        freeBytes = runCatching { PlatformFiles.freeSpace() }.getOrDefault(-1L)
    }

    var permissionStatus by remember { mutableStateOf("Memeriksa…") }
    var permissionChecks by remember { mutableStateOf(0) }
    LaunchedEffect(permissionChecks) {
        Notifications.authorizationStatus { permissionStatus = it }
        if (permissionChecks > 0) {
            // The iOS prompt answers asynchronously: re-read a few times
            // instead of guessing one delay after "Minta izin" was tapped.
            repeat(5) {
                delay(600)
                Notifications.authorizationStatus { permissionStatus = it }
            }
        }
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
                Text("Streaming untuk iOS", style = EditorialType.caption, color = TextSecondary)
            }
        }
        HorizontalDivider(color = HairlineDark)

        // ── Sumber & jaringan: the only 24sp eyebrow on this screen ──────
        Column(Modifier.padding(horizontal = Spacing.lg)) {
            Spacer(Modifier.height(Spacing.xxl))
            SectionEyebrow("Sumber & Jaringan")
        }
        ChoiceSetting(
            label = "Provider aktif",
            storageKey = KEY_PROVIDER,
            options = ProviderChoices,
            default = Provider.MovieBox.name,
            note = {
                "Disimpan untuk fitur berikutnya; pencarian dan pemutaran saat ini " +
                    "tetap memilih sumber otomatis per judul."
            },
        )
        ChoiceSetting(
            label = "Region",
            storageKey = REGION_STORAGE_KEY,
            options = RegionChoices,
            default = DEFAULT_REGION,
            note = { selected ->
                if (selected != appliedMovieBoxRegion) "Berlaku setelah app dibuka ulang." else null
            },
        )
        ChoiceSetting(
            label = "DNS provider",
            storageKey = DOH_PROVIDER_STORAGE_KEY,
            options = DnsChoices,
            default = DohProvider.Cloudflare.name,
        )
        SettingRow("Player", "AVPlayer · AirPlay")

        // ── Penyimpanan ──────────────────────────────────────────────────
        SmallSectionLabel("Penyimpanan")
        SettingRow("Download tersimpan", "${entries.size} judul · ${formatBytes(totalBytes)}")
        if (active.isNotEmpty()) {
            SettingRow("Unduhan berjalan", "${active.size} aktif")
        }
        SettingRow(
            "Ruang bebas",
            if (freeBytes >= 0) formatBytes(freeBytes) else "Tidak tersedia",
        )
        ActionRow("Buka Downloads", onClick = onOpenDownloads)
        ActionRow(
            label = "Hapus semua download",
            enabled = entries.isNotEmpty() || active.isNotEmpty(),
        ) { confirmClearDownloads = true }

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
                text = "Izinkan lewat Pengaturan iOS → AnyFilm → Notifikasi.",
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

    if (confirmClearDownloads) {
        AlertDialog(
            onDismissRequest = { confirmClearDownloads = false },
            containerColor = SurfaceDark,
            title = { Text("Hapus semua download?", style = EditorialType.headlineSm, color = TextHeadline) },
            text = {
                Text(
                    text = buildString {
                        append(
                            "Semua file offline (${entries.size} judul · ${formatBytes(totalBytes)}) " +
                                "akan dihapus dari perangkat.",
                        )
                        if (active.isNotEmpty()) append(" Unduhan yang sedang berjalan juga dibatalkan.")
                        append(" Tindakan ini tidak bisa dibatalkan.")
                    },
                    style = EditorialType.bodySm,
                    color = TextSecondary,
                )
            },
            confirmButton = {
                Text(
                    text = "Hapus semua",
                    style = EditorialType.button,
                    color = LiveRed,
                    modifier = Modifier
                        .clickable {
                            DownloadStore.active.toList().forEach { it.cancel() }
                            DownloadStore.entries.toList().forEach { DownloadStore.delete(it) }
                            confirmClearDownloads = false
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
                        .clickable { confirmClearDownloads = false }
                        .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                )
            },
        )
    }
}

/**
 * Selectable preference stored in AppStorage under [storageKey]. The pills
 * scroll horizontally so long labels never wrap on narrow screens; [note] can
 * show context for the current selection (e.g. "restart required").
 */
@Composable
private fun ChoiceSetting(
    label: String,
    storageKey: String,
    options: List<PrefOption>,
    default: String,
    note: ((selected: String) -> String?)? = null,
) {
    val initial = remember(storageKey) {
        AppStorage.getString(storageKey)
            ?.takeIf { saved -> options.any { it.value == saved } }
            ?: default
    }
    var selected by remember(storageKey) { mutableStateOf(initial) }
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
            Text(label, style = EditorialType.headlineSm, color = TextHeadline)
            Spacer(Modifier.height(Spacing.sm))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                options.forEach { option ->
                    ChoicePill(
                        text = option.label,
                        selected = option.value == selected,
                        onClick = {
                            selected = option.value
                            AppStorage.putString(storageKey, option.value)
                        },
                    )
                }
            }
            val noteText = note?.invoke(selected)
            if (noteText != null) {
                Spacer(Modifier.height(Spacing.sm))
                Text(text = noteText, style = EditorialType.caption, color = TextSecondary)
            }
        }
        HorizontalDivider(color = HairlineDark)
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

/** Tappable navigation row with an editorial chevron; dims when disabled. */
@Composable
private fun ActionRow(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = EditorialType.headlineSm,
                color = if (enabled) TextHeadline else Slate,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "›",
                style = EditorialType.headlineSm,
                color = if (enabled) TextSecondary else Graphite,
            )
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
