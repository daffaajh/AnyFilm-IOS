package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Observable playback state shared by the platform player and the Compose controls. */
class PlayerUiState {
    var positionMs by mutableStateOf(0L)
    var durationMs by mutableStateOf(0L)
    var isPlaying by mutableStateOf(false)

    /** Short HUD text ("-10s", "+10s", "Pause") set by gestures; cleared by the UI. */
    var gestureLabel by mutableStateOf<String?>(null)

    /** Native playback failure (unsupported codec, HTTP error, …), if any. */
    var errorMessage by mutableStateOf<String?>(null)

    /** Decoded video dimensions ("1280×720") or "audio-only" when there is no video track. */
    var videoSize by mutableStateOf("")

    /** False while the player is locked (gestures ignored). */
    var gesturesEnabled by mutableStateOf(true)
}

/**
 * Handle over the native player so common code can drive playback
 * (seek bar, skip buttons, double-tap gestures) without knowing the platform API.
 */
interface PlayerController {
    val state: PlayerUiState
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun setRate(rate: Float)

    /**
     * Caps adaptive (HLS) playback to at most [height] pixels tall.
     * No-op on platforms or streams that don't support adaptive quality.
     */
    fun setPreferredResolution(height: Int) {}
}

fun PlayerController.toggle() {
    if (state.isPlaying) pause() else play()
}

fun PlayerController.seekBy(deltaMs: Long) {
    seekTo((state.positionMs + deltaMs).coerceAtLeast(0L))
}

@Composable
expect fun rememberPlayerController(url: String, headers: Map<String, String> = emptyMap()): PlayerController
