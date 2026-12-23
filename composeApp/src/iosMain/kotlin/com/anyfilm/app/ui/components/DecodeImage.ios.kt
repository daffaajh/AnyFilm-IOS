package com.anyfilm.app.ui.components

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlin.math.roundToInt
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface

/**
 * Decodes [bytes] and shrinks the bitmap so its longest side is at most
 * [maxDimension]. Full-resolution artwork (often 3000px+ wide) is what used to
 * blow up memory; a capped bitmap keeps the same visual quality in the UI.
 */
actual fun decodeImage(bytes: ByteArray, maxDimension: Int): ImageBitmap? = runCatching {
    val image = Image.makeFromEncoded(bytes)
    val longestSide = maxOf(image.width, image.height)
    val cap = imageDimensionCap(image.width, image.height, maxDimension)
    if (longestSide <= cap) {
        // Hand ownership of the decoded image to the returned ImageBitmap.
        image.toComposeImageBitmap()
    } else {
        val scale = cap.toFloat() / longestSide
        val width = (image.width * scale).roundToInt().coerceAtLeast(1)
        val height = (image.height * scale).roundToInt().coerceAtLeast(1)
        val surface = Surface.makeRasterN32Premul(width, height)
        try {
            val paint = Paint()
            try {
                surface.canvas.drawImageRect(
                    image,
                    Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
                    Rect.makeWH(width.toFloat(), height.toFloat()),
                    SamplingMode.LINEAR,
                    paint,
                    true,
                )
            } finally {
                paint.close()
            }
            surface.makeImageSnapshot().toComposeImageBitmap()
        } finally {
            surface.close()
            image.close()
        }
    }
}.getOrNull()
