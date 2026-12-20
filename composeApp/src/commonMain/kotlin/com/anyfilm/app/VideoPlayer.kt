package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Real video playback.
 * iOS: AVPlayerViewController hosted through Compose UIKit interop.
 * Desktop: placeholder (playback is only implemented for iOS in this port).
 *
 * When a [controller] is supplied the player is driven by it, so common code can
 * seek/play/pause and overlay subtitles on top of the video.
 */
@Composable
expect fun VideoPlayer(url: String, modifier: Modifier, controller: PlayerController? = null)
