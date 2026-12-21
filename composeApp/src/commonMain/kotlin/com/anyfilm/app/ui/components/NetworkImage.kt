package com.anyfilm.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.anyfilm.app.data.ArchiveApi
import com.anyfilm.app.theme.SurfaceHigher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Platform image decode (skiko on iOS and desktop). */
expect fun decodeImage(bytes: ByteArray): ImageBitmap?

/** URL-keyed bitmap cache shared by all posters. */
private val imageCache = mutableMapOf<String, ImageBitmap>()

@Composable
fun NetworkImage(
    url: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
) {
    var bitmap by remember(url) { mutableStateOf(imageCache[url]) }
    LaunchedEffect(url) {
        if (imageCache[url] != null) {
            bitmap = imageCache[url]
            return@LaunchedEffect
        }
        // Fetch + decode off the main thread to avoid stalls and watchdog kills.
        val decoded = withContext(Dispatchers.Default) {
            runCatching { decodeImage(ArchiveApi.imageBytes(url)) }.getOrNull()
        }
        if (decoded != null) {
            imageCache[url] = decoded
            bitmap = decoded
        }
    }
    val loaded = bitmap
    if (loaded != null) {
        Image(loaded, contentDescription, modifier, contentScale = contentScale)
    } else {
        Box(modifier.background(SurfaceHigher))
    }
}
