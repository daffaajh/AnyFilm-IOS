package com.anyfilm.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.anyfilm.app.data.SubtitleStyle
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.TextSecondary

private class DesktopPlayerController : PlayerController {
    override val state: PlayerUiState = PlayerUiState()

    override fun play() {
        state.isPlaying = true
    }

    override fun pause() {
        state.isPlaying = false
    }

    override fun seekTo(positionMs: Long) {
        state.positionMs = positionMs
    }

    override fun setRate(rate: Float) {
        // Desktop preview has no real playback.
    }

    override fun setPreferredResolution(height: Int) {
        // Desktop preview has no real playback or adaptive stream.
    }

    override var brightness: Float
        get() = 1f
        set(value) {
            // Desktop preview has no screen brightness control.
        }

    override var volume: Float
        get() = 1f
        set(value) {
            // Desktop preview has no media volume control.
        }

    override fun setBackgroundAudioEnabled(enabled: Boolean) {
        // Desktop preview has no real playback to keep in the background.
    }
}

@Composable
actual fun rememberPlayerController(url: String, headers: Map<String, String>): PlayerController =
    remember(url, headers) { DesktopPlayerController() }

@Composable
actual fun VideoPlayer(
    url: String,
    modifier: Modifier,
    controller: PlayerController?,
    subtitleText: String?,
    subtitleStyle: SubtitleStyle,
) {
    // No real playback on desktop, so there is no video to overlay subtitles on
    // and the subtitle style has nothing to apply to.
    Box(modifier.background(Graphite), contentAlignment = Alignment.Center) {
        Text(
            text = "Video playback is available on iOS only.\n$url",
            color = TextSecondary,
        )
    }
}
