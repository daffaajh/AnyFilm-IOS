package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Native AirPlay route picker on iOS; a quiet label elsewhere. */
@Composable
expect fun AirPlayButton(modifier: Modifier = Modifier)
