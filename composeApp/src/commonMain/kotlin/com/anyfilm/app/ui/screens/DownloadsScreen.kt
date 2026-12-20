package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.SectionEyebrow

@Composable
fun DownloadsScreen(modifier: Modifier = Modifier) {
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

        Column(Modifier.padding(horizontal = Spacing.lg)) {
            Spacer(Modifier.height(Spacing.xxl))
            SectionEyebrow("Storage")
            Spacer(Modifier.height(Spacing.md))
            Text(
                text = "Belum ada film yang di-download.",
                style = EditorialType.headlineSm,
                color = TextHeadline,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = "Download akan muncul di sini setelah engine offline aktif. File disimpan di folder Documents app sehingga bisa diputar tanpa internet.",
                style = EditorialType.bodySm,
                color = TextSecondary,
            )
            Spacer(Modifier.height(Spacing.xxl))
            SectionEyebrow("Offline library")
            Spacer(Modifier.height(Spacing.md))
            Text("0 films · 0 MB", style = EditorialType.bodySm, color = TextSecondary)
            Spacer(Modifier.height(Spacing.huge))
        }
    }
}
