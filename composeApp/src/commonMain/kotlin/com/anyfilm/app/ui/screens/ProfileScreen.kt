package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anyfilm.app.data.Notifications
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

@Composable
fun ProfileScreen(modifier: Modifier = Modifier) {
    LaunchedEffect(Unit) { DownloadStore.load() }
    val entries = DownloadStore.entries
    val totalBytes = entries.sumOf { it.sizeBytes }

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

        SettingsSection("Playback") {
            SettingRow("Provider", "MovieBox · Internet Archive")
            SettingRow("Player", "AVPlayer · AirPlay")
            SettingRow("DNS", "Cloudflare · DoH proxy")
            SettingRow("Region", "Indonesia (ID)")
        }

        SettingsSection("Offline") {
            SettingRow("Downloads", "${entries.size} judul · ${formatBytes(totalBytes)}")
            SettingRow("Storage", "Documents/AnyFilm")
        }

        Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xl)) {
            SectionEyebrow("Notifications")
            Spacer(Modifier.height(Spacing.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                DarkPill("Enable") { Notifications.requestPermission() }
                DarkPill("Send test") {
                    Notifications.notify("AnyFilm", "Notifikasi lokal iOS berjalan.")
                }
            }
        }
        HorizontalDivider(color = HairlineDark)

        SettingsSection("About") {
            SettingRow("Version", "1.0 · M2")
            SettingRow("Minimum iOS", "15.0")
            SettingRow("Made with", "Compose Multiplatform")
        }
        Spacer(Modifier.height(Spacing.huge))
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xl)) {
        SectionEyebrow(title)
        Spacer(Modifier.height(Spacing.sm))
    }
    content()
}

@Composable
private fun SettingRow(label: String, value: String) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = EditorialType.headlineSm, color = TextHeadline, modifier = Modifier.weight(1f))
            Text(value, style = EditorialType.bodySm, color = TextSecondary)
        }
        HorizontalDivider(color = HairlineDark)
    }
}
