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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Platform image decode (skiko on iOS and desktop). */
expect fun decodeImage(bytes: ByteArray): ImageBitmap?

// Bounded FIFO cache: full-resolution bitmaps are heavy and this used to grow forever.
private const val MAX_CACHED_IMAGES = 60
private val imageCache = linkedMapOf<String, ImageBitmap>()

// Never decode more than a few posters at once (memory spikes on device).
private val decodeGate = Semaphore(4)

@Composable
fun NetworkImage(
    url: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
) {
    var bitmap by remember(url) { mutableStateOf(imageCache[url]) }
    LaunchedEffect(url) {
        imageCache[url]?.let {
            bitmap = it
            return@LaunchedEffect
        }
        // Fetch + decode off the main thread, with bounded concurrency.
        val decoded = withContext(Dispatchers.Default) {
            decodeGate.withPermit {
                runCatching { decodeImage(ArchiveApi.imageBytes(url)) }.getOrNull()
            }
        }
        if (decoded != null) {
            if (imageCache.size >= MAX_CACHED_IMAGES) {
                imageCache.keys.firstOrNull()?.let { imageCache.remove(it) }
            }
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
