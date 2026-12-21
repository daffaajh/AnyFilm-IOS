package com.anyfilm.app

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.TextSecondary

@Composable
actual fun AirPlayButton(modifier: Modifier) {
    Text("AirPlay", style = EditorialType.caption, color = TextSecondary, modifier = modifier)
}
