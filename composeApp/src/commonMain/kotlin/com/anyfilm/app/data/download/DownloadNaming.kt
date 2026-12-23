package com.anyfilm.app.data.download

import com.anyfilm.app.util.md5Hex

private val INVALID_NAME_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")
private val WHITESPACE = Regex("\\s+")

// Only keep extensions that make sense for offline media; anything else
// (php, json, html endpoints) falls back to .mp4.
private val MEDIA_EXTENSIONS = setOf(
    "mp4", "m4v", "mkv", "webm", "mov", "avi", "flv", "ts", "m2ts",
    "mp3", "m4a", "aac", "ogg", "oga", "wav", "flac",
)

// Longest title fragment; counts code points, not UTF-16 units.
private const val MAX_TITLE_LENGTH = 60

// Device names Windows refuses no matter the extension.
private val RESERVED_NAMES: Set<String> =
    setOf("con", "prn", "aux", "nul") + (1..9).map { "com$it" } + (1..9).map { "lpt$it" }

/** Filesystem-safe title fragment. */
internal fun sanitizeDownloadTitle(title: String): String {
    val cleaned = title
        .replace(INVALID_NAME_CHARS, "_")
        .replace(WHITESPACE, " ")
        .trim()
        .trim('.', ' ')
    val limited = cleaned
        .takeCodePoints(MAX_TITLE_LENGTH)
        .trimEnd('.', ' ')
        .ifBlank { "film" }
    return if (limited.lowercase() in RESERVED_NAMES) "_$limited" else limited
}

/**
 * Truncates by code points so a surrogate pair (emoji, rare script) is never
 * split into an invalid half.
 */
private fun String.takeCodePoints(max: Int): String {
    if (length <= max) return this
    var index = 0
    var count = 0
    while (index < length && count < max) {
        val c = this[index]
        val pair = c in '\uD800'..'\uDBFF' &&
            index + 1 < length &&
            this[index + 1] in '\uDC00'..'\uDFFF'
        index += if (pair) 2 else 1
        count += 1
    }
    return substring(0, index)
}

internal fun downloadExtension(url: String): String {
    val path = url.substringBefore('#').substringBefore('?')
    val name = path.substringAfterLast('/')
    val extension = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
    return if (extension in MEDIA_EXTENSIONS) ".$extension" else ".mp4"
}

/**
 * Unique, stable file name for a download: sanitized title + short hash of the
 * source key (or URL when no key is given) + the media extension. Two different
 * sources with the same title can never collide and overwrite each other.
 */
internal fun downloadFileName(title: String, url: String, key: String = ""): String {
    val seed = key.ifBlank { url }
    val hash = md5Hex(seed).take(8)
    return sanitizeDownloadTitle(title) + "-" + hash + downloadExtension(url)
}
