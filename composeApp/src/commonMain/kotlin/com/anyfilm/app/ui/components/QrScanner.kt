package com.anyfilm.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Native camera QR scanner.
 *
 * On iOS this renders the camera preview via AVFoundation and reports each
 * scanned QR payload once (until the composable is recreated). When the camera
 * permission is denied or no camera is available it shows an Indonesian
 * message with recovery actions instead of a manual code field. Other targets
 * (desktop preview) show an explanatory placeholder.
 */
@Composable
expect fun QrScannerView(
    modifier: Modifier = Modifier,
    onQrScanned: (String) -> Unit,
)
