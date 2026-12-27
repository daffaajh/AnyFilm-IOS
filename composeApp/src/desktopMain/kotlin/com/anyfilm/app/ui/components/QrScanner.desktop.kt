package com.anyfilm.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary

/**
 * Desktop preview placeholder: desktop has no camera scanner. The real QR
 * scan runs in the iOS app; pairing is never done with a typed code.
 */
@Composable
actual fun QrScannerView(
    modifier: Modifier,
    onQrScanned: (String) -> Unit,
) {
    Box(
        modifier = modifier.background(Graphite).padding(Spacing.lg),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "Scanner QR",
                style = EditorialType.headlineSm,
                color = TextHeadline,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = "Pemindaian QR kamera hanya tersedia di aplikasi iPhone.",
                style = EditorialType.caption,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}
