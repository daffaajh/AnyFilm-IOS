package com.anyfilm.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.TextSecondary

@Composable
actual fun VideoPlayer(url: String, modifier: Modifier) {
    Box(modifier.background(Graphite), contentAlignment = Alignment.Center) {
        Text(
            text = "Video playback is available on iOS only.\n$url",
            color = TextSecondary,
        )
    }
}
