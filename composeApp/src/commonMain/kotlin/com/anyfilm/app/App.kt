package com.anyfilm.app

import androidx.compose.runtime.Composable
import com.anyfilm.app.theme.AnyFilmTheme
import com.anyfilm.app.ui.screens.HomeScreen

@Composable
fun App() {
    AnyFilmTheme {
        HomeScreen()
    }
}
