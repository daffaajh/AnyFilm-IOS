package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import platform.AVKit.AVPlayerViewController
import platform.AVFoundation.AVPlayer
import platform.Foundation.NSURL

@Composable
actual fun VideoPlayer(url: String, modifier: Modifier) {
    val player = remember(url) {
        val nsUrl = when {
            url.startsWith("file://") -> NSURL.fileURLWithPath(url.removePrefix("file://"))
            url.startsWith("/") -> NSURL.fileURLWithPath(url)
            else -> NSURL(string = url)
        }
        AVPlayer(uRL = nsUrl)
    }
    UIKitViewController(
        factory = {
            AVPlayerViewController().apply {
                this.player = player
                showsPlaybackControls = true
                allowsPictureInPicturePlayback = true
            }
        },
        modifier = modifier,
        update = { controller ->
            controller.player = player
        },
        onRelease = { controller ->
            controller.player = null
        },
    )
}
