package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.coroutines.delay
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerViewController
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.rate
import platform.AVFoundation.seekToTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSObject
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSURL
import platform.UIKit.UITapGestureRecognizer

private fun mediaUrl(url: String): NSURL = when {
    url.startsWith("file://") -> NSURL.fileURLWithPath(url.removePrefix("file://"))
    url.startsWith("/") -> NSURL.fileURLWithPath(url)
    else -> NSURL(string = url)
}

actual class PlayerController internal constructor(internal val player: AVPlayer) {
    actual val state: PlayerUiState = PlayerUiState()

    actual fun play() {
        player.play()
    }

    actual fun pause() {
        player.pause()
    }

    actual fun seekTo(positionMs: Long) {
        player.seekToTime(CMTimeMakeWithSeconds(positionMs / 1000.0, preferredTimescale = 600))
    }
}

private fun syncState(controller: PlayerController) {
    val player = controller.player
    val seconds = CMTimeGetSeconds(player.currentTime())
    if (!seconds.isNaN() && seconds >= 0) {
        controller.state.positionMs = (seconds * 1000).toLong()
    }
    val item = player.currentItem
    if (item != null) {
        val duration = CMTimeGetSeconds(item.duration)
        if (!duration.isNaN() && duration > 0) {
            controller.state.durationMs = (duration * 1000).toLong()
        }
    }
    controller.state.isPlaying = player.rate > 0f
}

@Composable
actual fun rememberPlayerController(url: String): PlayerController {
    val controller = remember(url) { PlayerController(AVPlayer(uRL = mediaUrl(url))) }
    LaunchedEffect(controller) {
        while (true) {
            syncState(controller)
            delay(250)
        }
    }
    return controller
}

/** UIKit target for the double-tap seek gesture (+/-10s, center toggles play). */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private class DoubleTapTarget(private val controller: PlayerController) : NSObject() {
    @ObjCAction
    fun onDoubleTap(recognizer: UITapGestureRecognizer) {
        val view = recognizer.view ?: return
        val x = recognizer.locationInView(view).useContents { this.x }
        val width = view.bounds.useContents { size.width }
        if (width <= 0.0) return
        when {
            x < width / 3 -> {
                controller.seekBy(-10_000)
                controller.state.gestureLabel = "-10s"
            }
            x > width * 2 / 3 -> {
                controller.seekBy(10_000)
                controller.state.gestureLabel = "+10s"
            }
            else -> {
                controller.toggle()
                controller.state.gestureLabel = if (controller.state.isPlaying) "Pause" else "Play"
            }
        }
    }
}

@Composable
actual fun VideoPlayer(url: String, modifier: Modifier, controller: PlayerController?) {
    val player = controller?.player ?: remember(url) { AVPlayer(uRL = mediaUrl(url)) }
    val gestureTarget = remember(controller) { controller?.let { DoubleTapTarget(it) } }
    UIKitViewController(
        factory = {
            AVPlayerViewController().apply {
                this.player = player
                showsPlaybackControls = true
                allowsPictureInPicturePlayback = true
                if (gestureTarget != null) {
                    val recognizer = UITapGestureRecognizer(
                        target = gestureTarget,
                        action = NSSelectorFromString("onDoubleTap:"),
                    )
                    recognizer.numberOfTapsRequired = 2uL
                    recognizer.cancelsTouchesInView = false
                    view.addGestureRecognizer(recognizer)
                }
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
