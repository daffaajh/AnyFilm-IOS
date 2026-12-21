@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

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
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.rate
import platform.AVFoundation.seekToTime
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVKit.AVPlayerViewController
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSURL
import platform.UIKit.UITapGestureRecognizer
import platform.darwin.NSObject

private fun mediaUrl(url: String): NSURL = when {
    url.startsWith("file://") -> NSURL.fileURLWithPath(url.removePrefix("file://"))
    url.startsWith("/") -> NSURL.fileURLWithPath(url)
    else -> NSURL(string = url)
}

private class IosPlayerController(internal val player: AVPlayer) : PlayerController {
    override val state: PlayerUiState = PlayerUiState()

    override fun play() {
        player.play()
    }

    override fun pause() {
        player.pause()
    }

    override fun seekTo(positionMs: Long) {
        player.seekToTime(CMTimeMakeWithSeconds(positionMs / 1000.0, 600))
    }
}

private fun syncState(controller: IosPlayerController) {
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
        controller.state.errorMessage = when (item.status) {
            AVPlayerItemStatusFailed -> item.error?.localizedDescription ?: "Playback gagal"
            else -> null
        }
    }
    controller.state.isPlaying = player.rate > 0f
}

/** Without an active playback audio session AVPlayer can render video silently. */
private fun activateAudioSession() {
    runCatching {
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, null)
        session.setActive(true, null)
    }
}

private fun createPlayer(url: String, headers: Map<String, String>): AVPlayer {
    activateAudioSession()
    val nsUrl = mediaUrl(url)
    if (headers.isEmpty()) return AVPlayer(uRL = nsUrl)
    // AVURLAsset reads the media request headers from this options key.
    val asset = AVURLAsset(nsUrl, mapOf("AVURLAssetHTTPHeaderFieldsKey" to headers))
    return AVPlayer(AVPlayerItem(asset))
}

@Composable
actual fun rememberPlayerController(url: String, headers: Map<String, String>): PlayerController {
    val controller = remember(url, headers) { IosPlayerController(createPlayer(url, headers)) }
    LaunchedEffect(controller) {
        while (true) {
            syncState(controller)
            delay(250)
        }
    }
    return controller
}

/** UIKit target for the double-tap seek gesture (+/-10s, center toggles play). */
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
    val player = (controller as? IosPlayerController)?.player
        ?: remember(url) { AVPlayer(uRL = mediaUrl(url)) }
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
