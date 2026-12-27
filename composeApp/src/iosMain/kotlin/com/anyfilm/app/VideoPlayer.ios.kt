@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import com.anyfilm.app.data.SubtitleStyle
import kotlin.math.abs
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
// AVFoundation splits many members into ObjC categories, which cinterop
// exposes as extensions; the star import keeps both mappings in scope.
import platform.AVFoundation.*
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
import com.anyfilm.app.ui.components.friendlyErrorMessage
import platform.AVFoundation.seekToTime
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVKit.AVPlayerViewController
import platform.MediaPlayer.MPVolumeView
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
// Foundation splits URL/String helpers across ObjC categories, so star import
// keeps NSURL, NSString, NSCharacterSet, NSError and category extensions in scope.
import platform.Foundation.*
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.UIColor
import platform.UIKit.UIControl
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIFont
import platform.UIKit.UIGestureRecognizerStateBegan
import platform.UIKit.UIGestureRecognizerStateCancelled
import platform.UIKit.UIGestureRecognizerStateChanged
import platform.UIKit.UIGestureRecognizerStateEnded
import platform.UIKit.UIGestureRecognizerStateFailed
import platform.UIKit.UILabel
import platform.UIKit.UILongPressGestureRecognizer
import platform.UIKit.UIPanGestureRecognizer
import platform.UIKit.UIScreen
import platform.UIKit.UISlider
import platform.UIKit.UITapGestureRecognizer
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleTopMargin
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.darwin.NSObject

// Fast enough to follow playback; slow polling while paused keeps the main
// thread quiet (the position only changes on seek then).
private const val PLAYING_POLL_INTERVAL_MS = 250L
private const val PAUSED_POLL_INTERVAL_MS = 1000L
private const val DEFAULT_IOS_USER_AGENT =
    "MovieBoxPro/16.2.1 (Android 14; com.community.mbox.in)"

/**
 * Validates and normalizes a playback URL before creating AVURLAsset/AVPlayerItem.
 * Returns null for blank or malformed/unsupported URLs so AVPlayer is never fed
 * an empty or scheme-less NSURL (which immediately fails with NSURLError -1002).
 */
private fun resolveMediaUrl(rawUrl: String): NSURL? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.startsWith("file://", ignoreCase = true)) {
        val path = trimmed.substring(7)
        return if (path.isBlank()) null else NSURL.fileURLWithPath(path)
    }
    if (trimmed.startsWith("/") && !trimmed.startsWith("//")) {
        return NSURL.fileURLWithPath(trimmed)
    }
    val normalized = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
    val parsed = NSURL.URLWithString(normalized) ?: run {
        val encoded = (normalized as NSString)
            .stringByAddingPercentEncodingWithAllowedCharacters(NSCharacterSet.URLQueryAllowedCharacterSet)
        encoded?.let { NSURL.URLWithString(it) }
    } ?: return null
    val scheme = parsed.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return null
    if (parsed.host.isNullOrBlank()) return null
    return parsed
}

/** Maps AVPlayerItem NSError codes (including NSURLError -1002/-1009/-1001/-1200) to Bahasa Indonesia. */
private fun mapIosPlaybackError(error: NSError?): String {
    if (error == null) return "Playback gagal. Coba stream lain atau coba lagi."
    val code = error.code.toInt()
    when (code) {
        -1002 -> return "Tautan video tidak didukung. Coba stream lain."
        -1009 -> return "Tidak ada koneksi internet. Periksa jaringan lalu coba lagi."
        -1001 -> return "Koneksi ke server video timeout. Coba lagi."
        -1003, -1004 -> return "Tidak dapat terhubung ke server video. Periksa koneksi lalu coba lagi."
        -1005 -> return "Koneksi internet terputus saat memutar video. Coba lagi."
        -1200, -1201, -1202, -1203, -1204, -1205, -1206 ->
            return "Koneksi aman (TLS/SSL) ke server video gagal. Coba stream lain."
        -1100, -1102 -> return "Sumber video tidak ditemukan atau tidak dapat diakses."
    }
    val desc = error.localizedDescription
    val lower = desc.lowercase()
    return when {
        lower.contains("unsupported url") -> "Tautan video tidak didukung. Coba stream lain."
        lower.contains("offline") || lower.contains("internet connection") ->
            "Tidak ada koneksi internet. Periksa jaringan lalu coba lagi."
        lower.contains("timed out") || lower.contains("timeout") ->
            "Koneksi ke server video timeout. Coba lagi."
        lower.contains("ssl") || lower.contains("tls") || lower.contains("certificate") ->
            "Koneksi aman (TLS/SSL) ke server video gagal. Coba stream lain."
        lower.contains("401") || lower.contains("403") || lower.contains("410") ->
            "Server menolak tautan video. Tautan mungkin sudah kedaluwarsa; coba stream lain."
        lower.contains("404") -> "Sumber video tidak ditemukan (HTTP 404)."
        desc.isBlank() -> "Playback gagal. Coba stream lain atau coba lagi."
        else -> friendlyErrorMessage(desc)
    }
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
    private var loadedUrl: String = initialUrl.trim()
    private var loadedHeaders: Map<String, String> = initialHeaders

    /** Adaptive rendition cap requested through [setPreferredResolution]; 0 means Auto. */
    private var preferredHeight: Int = 0

    /** Outgoing item kept referenced until the swap finished, then released. */
    private var retiredItem: AVPlayerItem? = null

    /**
     * Offscreen MPVolumeView: its slider mirrors the system media volume and
     * writing to it changes the volume, like the hardware buttons.
     */
    internal val volumeView: MPVolumeView = MPVolumeView()

    init {
        activateAudioSession()
        val trimmed = initialUrl.trim()
        if (trimmed.isBlank()) {
            player = AVPlayer()
            state.isBuffering = false
        } else {
            val nsUrl = resolveMediaUrl(trimmed)
            if (nsUrl != null) {
                player = AVPlayer(createPlayerItem(nsUrl, initialHeaders))
                state.isBuffering = true
            } else {
                player = AVPlayer()
                state.isBuffering = false
                state.errorMessage = "Tautan video tidak valid atau tidak didukung. Coba stream lain."
            }
        }
    }

    internal fun setMedia(url: String, headers: Map<String, String>) {
        val trimmed = url.trim()
        val sameMedia = trimmed == loadedUrl && headers == loadedHeaders
        if (sameMedia && state.errorMessage == null && (trimmed.isEmpty() || player.currentItem != null)) {
            return
        }
        loadedUrl = trimmed
        loadedHeaders = headers
        state.durationMs = 0L
        state.videoSize = ""
        state.errorMessage = null
        state.isPlaying = false
        player.pause()
        retiredItem = player.currentItem
        if (trimmed.isBlank()) {
            state.isBuffering = false
            player.replaceCurrentItemWithPlayerItem(null)
            retiredItem?.asset?.cancelLoading()
            retiredItem = null
            return
        }
        val nsUrl = resolveMediaUrl(trimmed)
        if (nsUrl == null) {
            state.isBuffering = false
            state.errorMessage = "Tautan video tidak valid atau tidak didukung. Coba stream lain."
            player.replaceCurrentItemWithPlayerItem(null)
            retiredItem?.asset?.cancelLoading()
            retiredItem = null
            return
        }
        state.isBuffering = true
        val item = createPlayerItem(nsUrl, headers)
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

    /**
     * Hosts [volumeView] in the player view: its slider only exists and works
     * once the view is part of the window hierarchy.
     */
    internal fun attachVolumeView(parent: UIView) {
        if (volumeView.superview != null) return
        volumeView.setFrame(CGRectMake(-2000.0, -2000.0, 1.0, 1.0))
        parent.addSubview(volumeView)
    }

    private fun volumeSlider(): UISlider? =
        volumeView.subviews.filterIsInstance<UISlider>().firstOrNull()

    private var desiredRate = 1f

    override fun play() {
        player.rate = desiredRate.takeIf { it > 0f } ?: 1f
    }

    override fun pause() {
        player.pause()
    }

    override fun stop() {
        player.pause()
        player.replaceCurrentItemWithPlayerItem(null)
        state.isPlaying = false
        state.isBuffering = false
        state.durationMs = 0L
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

    override val rate: Float get() = desiredRate

    override var brightness: Float
        get() = UIScreen.mainScreen.brightness.toFloat()
        set(value) {
            UIScreen.mainScreen.brightness = value.coerceIn(0f, 1f).toDouble()
        }

    override var volume: Float
        get() = volumeSlider()?.value ?: 1f
        set(value) {
            val slider = volumeSlider() ?: return
            val clamped = value.coerceIn(0f, 1f)
            slider.value = clamped
            // The slider only forwards the change to the system on a touch event.
            slider.sendActionsForControlEvents(UIControlEventTouchUpInside)
        }

    override fun setBackgroundAudioEnabled(enabled: Boolean) {
        // Background audio is driven by the playback audio session plus
        // UIBackgroundModes=audio in Info.plist; no per-player policy needed.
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
    val state = controller.state
    val seconds = CMTimeGetSeconds(player.currentTime())
    if (!seconds.isNaN() && seconds >= 0) {
        val positionMs = (seconds * 1000).toLong()
        if (state.positionMs != positionMs) state.positionMs = positionMs
    }
    val item = player.currentItem
    if (item != null) {
        val duration = CMTimeGetSeconds(item.duration)
        if (!duration.isNaN() && duration > 0) {
            val durationMs = (duration * 1000).toLong()
            if (state.durationMs != durationMs) state.durationMs = durationMs
        }
        val errorMessage = when (item.status) {
            AVPlayerItemStatusFailed -> mapIosPlaybackError(item.error)
            else -> null
        }
        if (state.errorMessage != errorMessage) state.errorMessage = errorMessage
        val (videoWidth, videoHeight) = item.presentationSize.useContents { width to height }
        val videoSize = if (videoWidth > 0.0 && videoHeight > 0.0) {
            "${videoWidth.toInt()}×${videoHeight.toInt()}"
        } else if (item.status == AVPlayerItemStatusReadyToPlay) {
            "audio-only"
        } else {
            ""
        }
        if (state.videoSize != videoSize) state.videoSize = videoSize
    } else {
        if (state.durationMs != 0L) state.durationMs = 0L
    }
    val isPlaying = player.rate > 0f
    if (state.isPlaying != isPlaying) state.isPlaying = isPlaying
    // Real buffering state from AVPlayerItem, independent of duration (which can
    // be indefinite on HLS): loading until AVPlayer reports ready or failed.
    // Only symbols already compiled in the base revision are used here.
    val buffering = item != null &&
        state.errorMessage == null &&
        item.status != AVPlayerItemStatusFailed &&
        item.status != AVPlayerItemStatusReadyToPlay
    if (state.isBuffering != buffering) state.isBuffering = buffering
}

/** Without a playback audio session AVPlayer can render video silently. */
private fun activateAudioSession() {
    runCatching {
        AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryPlayback, null)
    }
}

private fun createPlayerItem(nsUrl: NSURL, headers: Map<String, String>): AVPlayerItem {
    val effectiveHeaders = linkedMapOf<String, String>()
    effectiveHeaders.putAll(headers)
    if (effectiveHeaders.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
        effectiveHeaders["User-Agent"] = DEFAULT_IOS_USER_AGENT
    }
    // AVURLAsset reads HTTP headers (User-Agent, Referer, Origin, Cookie) via this options key.
    val options: Map<Any?, Any> = mapOf("AVURLAssetHTTPHeaderFieldsKey" to effectiveHeaders)
    return AVPlayerItem(AVURLAsset(nsUrl, options))
}

@Composable
actual fun rememberPlayerController(url: String, headers: Map<String, String>): PlayerController {
    // One controller (and one AVPlayer) per composable; media changes reuse it.
    val controller = remember { IosPlayerController(url, headers) }

    LaunchedEffect(controller, url, headers) {
        controller.setMedia(url, headers)
    }

    // Poll playback state: fast while playing, slow while paused. The polling
    // job is cancelled before the controller is released on dispose, so no
    // state update can land after teardown.
    val scope = rememberCoroutineScope()
    DisposableEffect(controller) {
        val poll = scope.launch {
            while (isActive) {
                syncState(controller)
                delay(
                    if (controller.state.isPlaying) PLAYING_POLL_INTERVAL_MS
                    else PAUSED_POLL_INTERVAL_MS,
                )
            }
        }
        onDispose {
            poll.cancel()
            controller.release()
        }
    }

    return controller
}

/**
 * UIKit target for the gestures installed on AVPlayerViewController's view:
 * double-tap seek, vertical pan for brightness (left half) / volume (right
 * half) and long-press for a temporary 2x speed. Compose never sees these
 * touches because the interop view consumes them first.
 */
private class PlayerGestureTarget(private val controller: PlayerController) : NSObject() {
    /** Vertical pan bookkeeping: 0 undecided, 1 active, 2 rejected for this touch. */
    private var panMode = 0
    private var panAdjustsBrightness = true
    private var panStartValue = 0f

    /** Rate to restore when the long-press boost ends, or null when inactive. */
    private var rateBeforeBoost: Float? = null

    @ObjCAction
    fun onDoubleTap(recognizer: UITapGestureRecognizer) {
        if (!controller.state.gesturesEnabled) return
        val view = recognizer.view ?: return
        val x = recognizer.locationInView(view).useContents { this.x }
        val width = view.bounds.useContents { size.width }
        if (width <= 0.0) return
        controller.state.hudProgress = null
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

    @ObjCAction
    fun onVerticalPan(recognizer: UIPanGestureRecognizer) {
        if (!controller.state.gesturesEnabled) return
        val view = recognizer.view ?: return
        when (recognizer.state) {
            UIGestureRecognizerStateBegan -> {
                panMode = 0
                val width = view.bounds.useContents { size.width }
                val location = recognizer.locationInView(view)
                panAdjustsBrightness = width > 0.0 && location.useContents { x } < width / 2.0
                // Snapshot the starting value once; the whole drag is relative to it.
                panStartValue = if (panAdjustsBrightness) controller.brightness else controller.volume
                // Leave the transport controls alone (scrubber, buttons, ...).
                if (view.hitTest(location, null) is UIControl) panMode = 2
            }
            UIGestureRecognizerStateChanged -> {
                if (panMode == 2) return
                val (dx, dy) = recognizer.translationInView(view).useContents { x to y }
                if (panMode == 0) {
                    if (abs(dx) < 10.0 && abs(dy) < 10.0) return
                    // Only vertical drags adjust brightness/volume; horizontal ones are ignored.
                    panMode = if (abs(dy) > abs(dx)) 1 else 2
                    if (panMode == 2) return
                }
                val height = view.bounds.useContents { size.height }
                if (height <= 0.0) return
                val value = (panStartValue - (dy / (height * 0.75)).toFloat()).coerceIn(0f, 1f)
                if (panAdjustsBrightness) controller.brightness = value else controller.volume = value
                controller.state.hudProgress = value
                controller.state.gestureLabel =
                    (if (panAdjustsBrightness) "Brightness " else "Volume ") + "${(value * 100).toInt()}%"
            }
            UIGestureRecognizerStateEnded,
            UIGestureRecognizerStateCancelled,
            UIGestureRecognizerStateFailed -> panMode = 0
            else -> Unit
        }
    }

    @ObjCAction
    fun onLongPress(recognizer: UILongPressGestureRecognizer) {
        when (recognizer.state) {
            UIGestureRecognizerStateBegan -> {
                if (!controller.state.gesturesEnabled) return
                if (rateBeforeBoost != null || !controller.state.isPlaying) return
                rateBeforeBoost = controller.rate
                controller.setRate(2f)
                controller.state.hudProgress = null
                controller.state.gestureLabel = "2x"
            }
            UIGestureRecognizerStateEnded,
            UIGestureRecognizerStateCancelled,
            UIGestureRecognizerStateFailed -> {
                // Restore even if the player got locked while the press was active.
                val previous = rateBeforeBoost ?: return
                rateBeforeBoost = null
                controller.setRate(previous)
                controller.state.gestureLabel = null
            }
            else -> Unit
        }
    }
}

/** Tag used to find the subtitle label again from the UIKitViewController blocks. */
private const val SUBTITLE_LABEL_TAG = 4242L

private const val SUBTITLE_INSET = 16.0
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
private fun layoutSubtitleLabel(label: UILabel, overlay: UIView, bottomPaddingDp: Int) {
    val bottomMargin = SUBTITLE_HEIGHT + bottomPaddingDp.coerceIn(4, 140).toDouble()
    val (width, height) = overlay.bounds.useContents { size.width to size.height }
    if (width <= 0.0 || height <= 0.0) {
        // Before the first layout pass the overlay has no size. Starting from a
        // zero-width frame at minus the bottom margin, the flexible autoresizing
        // mask stretches it into a full-width band at the bottom of the overlay.
        label.setFrame(CGRectMake(0.0, -bottomMargin, 0.0, SUBTITLE_HEIGHT))
        return
    }
    label.setFrame(
        CGRectMake(
            SUBTITLE_INSET,
            height - bottomMargin,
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
        remember(url) { resolveMediaUrl(url)?.let { AVPlayer(uRL = it) } ?: AVPlayer() }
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

    val gestureTarget = remember(controller) { controller?.let { PlayerGestureTarget(it) } }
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
                    layoutSubtitleLabel(label, overlay, subtitleStyle.bottomPaddingDp)
                    overlay.addSubview(label)
                }

                if (gestureTarget != null) {
                    val doubleTap = UITapGestureRecognizer(
                        target = gestureTarget,
                        action = NSSelectorFromString("onDoubleTap:"),
                    )
                    doubleTap.numberOfTapsRequired = 2uL
                    doubleTap.cancelsTouchesInView = false
                    view.addGestureRecognizer(doubleTap)

                    // Vertical swipe: left half is brightness, right half volume.
                    val verticalPan = UIPanGestureRecognizer(
                        target = gestureTarget,
                        action = NSSelectorFromString("onVerticalPan:"),
                    )
                    verticalPan.cancelsTouchesInView = false
                    view.addGestureRecognizer(verticalPan)

                    // Long-press: temporary 2x speed while held.
                    val longPress = UILongPressGestureRecognizer(
                        target = gestureTarget,
                        action = NSSelectorFromString("onLongPress:"),
                    )
                    longPress.minimumPressDuration = 0.4
                    longPress.cancelsTouchesInView = false
                    view.addGestureRecognizer(longPress)
                }
                // Hosted offscreen so its slider can drive the system volume.
                iosController?.attachVolumeView(view)
            }
        },
        modifier = modifier,
        update = { controller ->
            controller.player = player
            controller.contentOverlayView?.let { overlay ->
                val label = controller.subtitleLabel() ?: createSubtitleLabel(subtitleStyle).also {
                    layoutSubtitleLabel(it, overlay, subtitleStyle.bottomPaddingDp)
                    overlay.addSubview(it)
                }
                applySubtitleStyle(label, subtitleStyle)
                label.text = subtitleText
                label.hidden = subtitleText.isNullOrBlank()
                layoutSubtitleLabel(label, overlay, subtitleStyle.bottomPaddingDp)
            }
        },
        onRelease = { controller ->
            controller.player = null
        },
    )
}
