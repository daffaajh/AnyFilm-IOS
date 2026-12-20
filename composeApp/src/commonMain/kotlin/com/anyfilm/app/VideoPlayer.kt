package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Real video playback.
 * iOS: AVPlayerViewController hosted through Compose UIKit interop.
 * Desktop: placeholder (playback is only implemented for iOS in this port).
 */
@Composable
expect fun VideoPlayer(url: String, modifier: Modifier)
