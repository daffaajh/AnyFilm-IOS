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

/**
 * Platform image decode (skiko on iOS and desktop).
 *
 * Implementations must downscale the decoded bitmap so its longest side is at
 * most [maxDimension] pixels before returning it.
 */
expect fun decodeImage(bytes: ByteArray, maxDimension: Int): ImageBitmap?

/** Longest side kept for regular artwork (backdrops, episode thumbnails, avatars). */
internal const val MAX_IMAGE_DIMENSION = 1280

/** Posters are only ever shown in small cards, so they need far less detail. */
internal const val POSTER_MAX_IMAGE_DIMENSION = 720

/**
 * Longest side to keep for an image of [width]×[height] decoded with a
 * [requested] cap. Portrait artwork is treated as a poster and capped harder.
 */
internal fun imageDimensionCap(width: Int, height: Int, requested: Int): Int {
    val cap = requested.coerceAtLeast(1)
    return if (height > width) minOf(cap, POSTER_MAX_IMAGE_DIMENSION) else cap
}

// Decoded pixels are RGBA (N32 premul), 4 bytes each: this is what actually
// bounds how many bitmaps we can keep around.
private const val BYTES_PER_PIXEL = 4

// Byte budget instead of entry count: one 1280px bitmap can be several MB, so
// a fixed number of entries says nothing about memory usage.
private const val IMAGE_CACHE_BUDGET_BYTES = 48L * 1024 * 1024

// Decoding several large images at once spikes peak memory on device.
private const val MAX_PARALLEL_DECODES = 2

// LRU cache of decoded bitmaps. Insertion order is reused as recency order:
// a hit moves the entry to the end, eviction drops the first (oldest) entry.
// All access happens on the composition's main thread; only the decode itself
// runs on Dispatchers.Default.
private val imageCache = LinkedHashMap<String, ImageBitmap>()
private var imageCacheBytes = 0L

private val decodeGate = Semaphore(MAX_PARALLEL_DECODES)

private fun ImageBitmap.estimatedBytes(): Long =
    width.toLong().coerceAtLeast(0) * height.toLong().coerceAtLeast(0) * BYTES_PER_PIXEL

private fun cacheGet(url: String): ImageBitmap? {
    val cached = imageCache.remove(url) ?: return null
    imageCache[url] = cached // Re-insert as the most recently used entry.
    return cached
}

private fun cachePut(url: String, bitmap: ImageBitmap) {
    imageCache.remove(url)?.let { imageCacheBytes -= it.estimatedBytes() }
    imageCache[url] = bitmap
    imageCacheBytes += bitmap.estimatedBytes()
    while (imageCacheBytes > IMAGE_CACHE_BUDGET_BYTES) {
        val eldestKey = imageCache.keys.firstOrNull() ?: break
        val evicted = imageCache.remove(eldestKey) ?: break
        imageCacheBytes -= evicted.estimatedBytes()
    }
}

@Composable
fun NetworkImage(
    url: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    maxDimension: Int = MAX_IMAGE_DIMENSION,
) {
    var bitmap by remember(url) { mutableStateOf(cacheGet(url)) }
    LaunchedEffect(url, maxDimension) {
        cacheGet(url)?.let {
            bitmap = it
            return@LaunchedEffect
        }
        // Fetch + decode off the main thread, with bounded concurrency.
        val decoded = withContext(Dispatchers.Default) {
            decodeGate.withPermit {
                runCatching { decodeImage(ArchiveApi.imageBytes(url), maxDimension) }.getOrNull()
            }
        } ?: return@LaunchedEffect
        // Another request may have filled the cache while this one decoded.
        val cached = cacheGet(url)
        if (cached != null) {
            bitmap = cached
            return@LaunchedEffect
        }
        cachePut(url, decoded)
        bitmap = decoded
    }
    val loaded = bitmap
    if (loaded != null) {
        Image(loaded, contentDescription, modifier, contentScale = contentScale)
    } else {
        Box(modifier.background(SurfaceHigher))
    }
}
