package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.anyfilm.app.data.AppStorage

/** Observable playback state shared by the platform player and the Compose controls. */
class PlayerUiState {
    var positionMs by mutableStateOf(0L)
    var durationMs by mutableStateOf(0L)
    var isPlaying by mutableStateOf(false)

    /** True only while the native player is actually loading/stalled (not based on duration). */
    var isBuffering by mutableStateOf(false)

    /** Short HUD text ("-10s", "+10s", "Pause") set by gestures; cleared by the UI. */
    var gestureLabel by mutableStateOf<String?>(null)

    /** 0..1 progress bar drawn under [gestureLabel] (brightness/volume), or null. */
    var hudProgress by mutableStateOf<Float?>(null)

    /** Native playback failure (unsupported codec, HTTP error, …), if any. */
    var errorMessage by mutableStateOf<String?>(null)

    /** Decoded video dimensions ("1280×720") or "audio-only" when there is no video track. */
    var videoSize by mutableStateOf("")

    /** False while the player is locked (gestures ignored). */
    var gesturesEnabled by mutableStateOf(true)

    /** Initially hidden; single tap on video surface shows/hides HUD. */
    var controlsVisible by mutableStateOf(false)

    /** 0 = Sesuai (Fit), 1 = Penuhi (Zoom), 2 = Regang (Fill). */
    var resizeMode by mutableStateOf(0)
}

/**
 * Handle over the native player so common code can drive playback
 * (seek bar, skip buttons, double-tap gestures) without knowing the platform API.
 */
interface PlayerController {
    val state: PlayerUiState
    fun play()
    fun pause()

    /** Hard stop: tears down current media so a 409 conflict can never keep playing. */
    fun stop() {}
    fun seekTo(positionMs: Long)
    fun setRate(rate: Float)

    /**
     * Caps adaptive (HLS) playback to at most [height] pixels tall.
     * No-op on platforms or streams that don't support adaptive quality.
     */
    fun setPreferredResolution(height: Int) {}

    /** Playback speed currently requested; 1 on platforms without speed control. */
    val rate: Float get() = 1f

    /**
     * Screen brightness (0..1), driven by the left side of the vertical swipe.
     * Read-only (always 1) on platforms that cannot control it.
     */
    var brightness: Float
        get() = 1f
        set(value) {}

    /**
     * Media volume (0..1), driven by the right side of the vertical swipe.
     * Read-only (always 1) on platforms that cannot control it.
     */
    var volume: Float
        get() = 1f
        set(value) {}

    /** Keeps audio playing when the app is backgrounded (iOS). No-op by default. */
    fun setBackgroundAudioEnabled(enabled: Boolean) {}
}

fun PlayerController.toggle() {
    if (state.isPlaying) pause() else play()
}

fun PlayerController.seekBy(deltaMs: Long) {
    seekTo((state.positionMs + deltaMs).coerceAtLeast(0L))
}

/**
 * Player preferences persisted across launches: the last playback speed.
 * The subtitle look is persisted separately by SubtitleStyleStore.
 */
object PlayerPrefs {
    private const val SPEED_KEY = "player_speed"

    fun loadSpeed(): Float =
        AppStorage.getString(SPEED_KEY)?.toFloatOrNull()?.coerceIn(0.25f, 4f) ?: 1f

    fun saveSpeed(speed: Float) {
        AppStorage.putString(SPEED_KEY, speed.toString())
    }
}

@Composable
expect fun rememberPlayerController(url: String, headers: Map<String, String> = emptyMap()): PlayerController
