package com.anyfilm.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Slate
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary

@Composable
fun LoadingBlock(modifier: Modifier = Modifier, label: String = "Loading…") {
    Box(modifier.fillMaxWidth().padding(Spacing.huge), contentAlignment = Alignment.Center) {
        Text(label, style = EditorialType.bodySm, color = TextSecondary)
    }
}

/** Turns raw exception text (HTTP/NSError/…) into one readable sentence. */
fun friendlyErrorMessage(raw: String): String = when {
    raw.contains("kCFErrorDomainCFNetwork") || raw.contains("NSURLError") ->
        "Koneksi ke server gagal. Periksa jaringan lalu coba lagi."
    raw.contains("timeout", ignoreCase = true) ->
        "Server terlalu lama merespons. Coba lagi."
    raw.contains("401") || raw.contains("441") ->
        "Sesi kedaluwarsa. Coba lagi untuk masuk ulang."
    raw.contains("404") ->
        "Konten tidak ditemukan di server."
    raw.isBlank() -> "Terjadi kesalahan yang tidak diketahui."
    else -> raw
}

@Composable
fun ErrorBlock(message: String, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    val friendly = friendlyErrorMessage(message)
    Column(
        modifier = modifier.fillMaxWidth().padding(Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Something went wrong", style = EditorialType.headlineSm, color = TextHeadline)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = friendly,
            style = EditorialType.bodySm,
            color = TextSecondary,
            textAlign = TextAlign.Center,
        )
        if (friendly != message) {
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = message,
                style = EditorialType.caption,
                color = Slate,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(Spacing.lg))
        DarkPill("Retry", onClick = onRetry)
    }
}
