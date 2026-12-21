package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.anyfilm.app.data.SubtitleStyle

/**
 * Real video playback.
 * iOS: AVPlayerViewController hosted through Compose UIKit interop.
 * Desktop: placeholder (playback is only implemented for iOS in this port).
 *
 * When a [controller] is supplied the player is driven by it, so common code can
 * seek/play/pause.
 *
 * [subtitleText] is the subtitle currently active. Platforms that own a native
 * video surface render it inside their player (iOS draws it in AVKit's overlay),
 * so it stays visible in fullscreen; the desktop preview ignores it.
 *
 * [subtitleStyle] controls how the native player draws the subtitle text.
 * Platforms without a native video surface ignore it.
 */
@Composable
expect fun VideoPlayer(
    url: String,
    modifier: Modifier,
    controller: PlayerController? = null,
    subtitleText: String? = null,
    subtitleStyle: SubtitleStyle = SubtitleStyle(),
)
