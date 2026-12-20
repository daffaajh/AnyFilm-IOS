package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.anyfilm.app.data.Notifications
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.DarkPill
import com.anyfilm.app.ui.components.SectionEyebrow

@Composable
fun ProfileScreen(modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .background(CanvasDark)
            .verticalScroll(rememberScrollState()),
    ) {
        Column(Modifier.padding(horizontal = Spacing.lg)) {
            Spacer(Modifier.height(Spacing.xl))
            Text("Profile", style = EditorialType.headlineLg, color = TextHeadline)
            Spacer(Modifier.height(Spacing.xs))
            Text("AnyFilm for iOS", style = EditorialType.caption, color = TextSecondary)
            Spacer(Modifier.height(Spacing.xl))
        }
        HorizontalDivider(color = HairlineDark)
        SettingRow("Provider", "Internet Archive · MovieBox")
        SettingRow("DNS", "Cloudflare · DoH")
        SettingRow("Region", "Indonesia (ID)")
        SettingRow("Minimum iOS", "15.0")
        SettingRow("Version", "1.0 · M1")
        SettingRow("Made with", "Compose Multiplatform")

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
    }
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
