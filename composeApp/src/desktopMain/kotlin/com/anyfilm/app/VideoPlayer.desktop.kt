package com.anyfilm.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.TextSecondary

actual class PlayerController internal constructor() {
    actual val state: PlayerUiState = PlayerUiState()

    actual fun play() {
        state.isPlaying = true
    }

    actual fun pause() {
        state.isPlaying = false
    }

    actual fun seekTo(positionMs: Long) {
        state.positionMs = positionMs
    }
}

@Composable
actual fun rememberPlayerController(url: String): PlayerController =
    remember(url) { PlayerController() }

@Composable
actual fun VideoPlayer(url: String, modifier: Modifier, controller: PlayerController?) {
    Box(modifier.background(Graphite), contentAlignment = Alignment.Center) {
        Text(
            text = "Video playback is available on iOS only.\n$url",
            color = TextSecondary,
        )
    }
}
