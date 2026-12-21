@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import com.anyfilm.app.data.SubtitleStyle
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.coroutines.delay
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.presentationSize
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.asset
import platform.AVFoundation.cancelLoading
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.preferredMaximumResolution
import platform.AVFoundation.rate
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import com.anyfilm.app.data.SubtitleColor
import platform.AVFoundation.seekToTime
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVKit.AVPlayerViewController
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSURL
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UILabel
import platform.UIKit.UITapGestureRecognizer
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleTopMargin
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.darwin.NSObject

private fun mediaUrl(url: String): NSURL = when {
    url.startsWith("file://") -> NSURL.fileURLWithPath(url.removePrefix("file://"))
    url.startsWith("/") -> NSURL.fileURLWithPath(url)
    else -> NSURL(string = url)
}

/**
 * Owns one AVPlayer for the whole lifetime of the composable. Switching media
 * only replaces the player item, so the AVPlayerViewController keeps its player
 * and the previous HLS session is torn down instead of leaking.
 */
private class IosPlayerController(
    initialUrl: String,
    initialHeaders: Map<String, String>,
) : PlayerController {
    override val state: PlayerUiState = PlayerUiState()

    internal val player: AVPlayer

    /** Media currently loaded, so repeated setMedia calls for the same source are no-ops. */
    private var loadedUrl: String = initialUrl
    private var loadedHeaders: Map<String, String> = initialHeaders

    /** Adaptive rendition cap requested through [setPreferredResolution]; 0 means Auto. */
    private var preferredHeight: Int = 0

    /** Outgoing item kept referenced until the swap finished, then released. */
    private var retiredItem: AVPlayerItem? = null

    init {
        activateAudioSession()
        player = AVPlayer(createPlayerItem(initialUrl, initialHeaders))
    }

    internal fun setMedia(url: String, headers: Map<String, String>) {
        if (url == loadedUrl && headers == loadedHeaders) return
        loadedUrl = url
        loadedHeaders = headers
        player.pause()
        retiredItem = player.currentItem
        val item = createPlayerItem(url, headers)
        applyPreferredResolution(item)
        player.replaceCurrentItemWithPlayerItem(item)
        // Cancel pending asset loads, then drop the reference so ARC frees the old item.
        retiredItem?.asset?.cancelLoading()
        retiredItem = null
    }

    internal fun release() {
        player.pause()
        player.replaceCurrentItemWithPlayerItem(null)
        retiredItem = null
    }

    private var desiredRate = 1f

    override fun play() {
        player.rate = desiredRate.takeIf { it > 0f } ?: 1f
    }

    override fun pause() {
        player.pause()
    }

    override fun seekTo(positionMs: Long) {
        player.seekToTime(CMTimeMakeWithSeconds(positionMs / 1000.0, 600))
    }

    override fun setRate(rate: Float) {
        desiredRate = rate.coerceIn(0.25f, 4f)
        if (player.rate > 0f) player.rate = desiredRate
    }

    override fun setPreferredResolution(height: Int) {
        preferredHeight = height
        applyPreferredResolution(player.currentItem)
    }

    /** Caps HLS variant selection; AVPlayer ignores this for progressive MP4. */
    private fun applyPreferredResolution(item: AVPlayerItem?) {
        val target = item ?: return
        target.preferredMaximumResolution = if (preferredHeight > 0) {
            // Assume 16:9 so a single height maps to a sane width cap.
            CGSizeMake(preferredHeight * 16.0 / 9.0, preferredHeight.toDouble())
        } else {
            CGSizeMake(0.0, 0.0)
        }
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
        val (videoWidth, videoHeight) = item.presentationSize.useContents { width to height }
        controller.state.videoSize = if (videoWidth > 0.0 && videoHeight > 0.0) {
            "${videoWidth.toInt()}×${videoHeight.toInt()}"
        } else if (item.status == AVPlayerItemStatusReadyToPlay) {
            "audio-only"
        } else {
            ""
        }
    } else {
        controller.state.durationMs = 0L
        controller.state.errorMessage = null
    }
    controller.state.isPlaying = player.rate > 0f
}

/** Without a playback audio session AVPlayer can render video silently. */
private fun activateAudioSession() {
    runCatching {
        AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryPlayback, null)
    }
}

private fun createPlayerItem(url: String, headers: Map<String, String>): AVPlayerItem {
    val nsUrl = mediaUrl(url)
    // AVURLAsset reads the media request headers from this options key.
    val options: Map<Any?, Any> = if (headers.isEmpty()) {
        emptyMap()
    } else {
        mapOf("AVURLAssetHTTPHeaderFieldsKey" to headers)
    }
    return AVPlayerItem(AVURLAsset(nsUrl, options))
}

@Composable
actual fun rememberPlayerController(url: String, headers: Map<String, String>): PlayerController {
    // One controller (and one AVPlayer) per composable; media changes reuse it.
    val controller = remember { IosPlayerController(url, headers) }

    LaunchedEffect(controller, url, headers) {
        controller.setMedia(url, headers)
    }

    // Poll playback state: fast while playing, slower while paused. Cancelled on dispose.
    LaunchedEffect(controller) {
        while (true) {
            syncState(controller)
            delay(if (controller.state.isPlaying) 250L else 500L)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}

/** UIKit target for the double-tap seek gesture (+/-10s, center toggles play). */
private class DoubleTapTarget(private val controller: PlayerController) : NSObject() {
    @ObjCAction
    fun onDoubleTap(recognizer: UITapGestureRecognizer) {
        if (!controller.state.gesturesEnabled) return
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

/** Tag used to find the subtitle label again from the UIKitViewController blocks. */
private const val SUBTITLE_LABEL_TAG = 4242L

private const val SUBTITLE_INSET = 16.0
private const val SUBTITLE_BOTTOM_MARGIN = 120.0
private const val SUBTITLE_HEIGHT = 100.0

/**
 * Subtitle label hosted inside AVPlayerViewController's contentOverlayView.
 * That overlay sits above the video surface and is kept by AVKit across the
 * fullscreen transition, unlike a Compose Text drawn on top of the interop view.
 */
private fun createSubtitleLabel(style: SubtitleStyle): UILabel = UILabel().apply {
    tag = SUBTITLE_LABEL_TAG
    textColor = UIColor.whiteColor
    numberOfLines = 0
    textAlignment = NSTextAlignmentCenter
    autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleTopMargin
    hidden = true
    applySubtitleStyle(this, style)
}

/** Applies the user's font size, weight and background opacity to [label]. */
private fun applySubtitleStyle(label: UILabel, style: SubtitleStyle) {
    val size = style.fontSize.coerceAtLeast(1).toDouble()
    label.font = if (style.bold) {
        UIFont.boldSystemFontOfSize(size)
    } else {
        UIFont.systemFontOfSize(size)
    }
    label.backgroundColor = UIColor.blackColor.colorWithAlphaComponent(
        style.backgroundAlpha.coerceIn(0f, 1f).toDouble(),
    )
    label.textColor = when (style.color) {
        SubtitleColor.White -> UIColor.whiteColor
        SubtitleColor.Yellow -> UIColor.yellowColor
        SubtitleColor.Cyan -> UIColor.cyanColor
    }
}

/** Keeps the label anchored to the lower area of [overlay] as the player resizes. */
private fun layoutSubtitleLabel(label: UILabel, overlay: UIView) {
    val (width, height) = overlay.bounds.useContents { size.width to size.height }
    if (width <= 0.0 || height <= 0.0) {
        // Before the first layout pass the overlay has no size. Starting from a
        // zero-width frame at minus the bottom margin, the flexible autoresizing
        // mask stretches it into a full-width band at the bottom of the overlay.
        label.setFrame(CGRectMake(0.0, -SUBTITLE_BOTTOM_MARGIN, 0.0, SUBTITLE_HEIGHT))
        return
    }
    label.setFrame(
        CGRectMake(
            SUBTITLE_INSET,
            height - SUBTITLE_BOTTOM_MARGIN,
            width - 2 * SUBTITLE_INSET,
            SUBTITLE_HEIGHT,
        ),
    )
}

/** Subtitle label previously installed in this controller's overlay, if any. */
private fun AVPlayerViewController.subtitleLabel(): UILabel? =
    contentOverlayView?.viewWithTag(SUBTITLE_LABEL_TAG) as? UILabel

@Composable
actual fun VideoPlayer(
    url: String,
    modifier: Modifier,
    controller: PlayerController?,
    subtitleText: String?,
    subtitleStyle: SubtitleStyle,
) {
    val iosController = controller as? IosPlayerController
    // Standalone preview player used only when no controller is supplied.
    val fallbackPlayer = if (iosController == null) {
        remember(url) { AVPlayer(uRL = mediaUrl(url)) }
    } else {
        null
    }
    val player: AVPlayer = iosController?.player ?: checkNotNull(fallbackPlayer)

    if (fallbackPlayer != null) {
        DisposableEffect(fallbackPlayer) {
            onDispose {
                fallbackPlayer.pause()
                fallbackPlayer.replaceCurrentItemWithPlayerItem(null)
            }
        }
    }

    val gestureTarget = remember(controller) { controller?.let { DoubleTapTarget(it) } }
    UIKitViewController(
        factory = {
            AVPlayerViewController().apply {
                this.player = player
                showsPlaybackControls = true
                allowsPictureInPicturePlayback = true

                // contentOverlayView only exists once the controller's view is
                // loaded; it is the layer AVKit keeps above the video in fullscreen.
                val overlay = contentOverlayView ?: run {
                    view.layoutIfNeeded()
                    contentOverlayView
                }
                if (overlay != null) {
                    val label = createSubtitleLabel(subtitleStyle)
                    layoutSubtitleLabel(label, overlay)
                    overlay.addSubview(label)
                }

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
            controller.contentOverlayView?.let { overlay ->
                val label = controller.subtitleLabel() ?: createSubtitleLabel(subtitleStyle).also {
                    layoutSubtitleLabel(it, overlay)
                    overlay.addSubview(it)
                }
                applySubtitleStyle(label, subtitleStyle)
                label.text = subtitleText
                label.hidden = subtitleText.isNullOrBlank()
                layoutSubtitleLabel(label, overlay)
            }
        },
        onRelease = { controller ->
            controller.player = null
        },
    )
}
