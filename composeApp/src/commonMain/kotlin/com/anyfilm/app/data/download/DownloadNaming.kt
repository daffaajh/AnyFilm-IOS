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

/** Filesystem-safe title fragment. */
internal fun sanitizeDownloadTitle(title: String): String =
    title.replace(INVALID_NAME_CHARS, "_")
        .replace(WHITESPACE, " ")
        .trim()
        .trimEnd('.', ' ')
        .take(60)
        .ifBlank { "film" }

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
