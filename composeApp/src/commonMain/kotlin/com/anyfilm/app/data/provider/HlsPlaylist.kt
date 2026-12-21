package com.anyfilm.app.data.provider

/** One rendition advertised by an HLS master playlist. */
data class HlsVariant(
    val height: Int,
    val bandwidth: Long,
    val url: String,
)

/** One media segment of an HLS media playlist. */
data class HlsSegment(val url: String, val durationSec: Double)

/** Parsed HLS media playlist (VOD). */
data class HlsMediaPlaylist(
    val segments: List<HlsSegment>,
    val initUrl: String?,
    val totalDurationSec: Double,
    val encrypted: Boolean,
    val ended: Boolean,
)

fun isHlsMaster(playlist: String): Boolean =
    playlist.contains("#EXT-X-STREAM-INF", ignoreCase = true)

private fun resolveHlsUrl(baseUrl: String, target: String): String =
    if (target.startsWith("http")) target
    else baseUrl.substringBeforeLast('/') + "/" + target.trimStart('/')

/** Parses a media playlist; returns null for master playlists or empty ones. */
fun parseHlsMediaPlaylist(playlist: String, baseUrl: String = ""): HlsMediaPlaylist? {
    if (isHlsMaster(playlist)) return null
    val lines = playlist.replace("\r\n", "\n").split('\n').map { it.trim() }
    val segments = mutableListOf<HlsSegment>()
    var initUrl: String? = null
    var encrypted = false
    var ended = false
    var pendingDuration = -1.0
    for (line in lines) {
        when {
            line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                val method = Regex("METHOD=([^,]*)", RegexOption.IGNORE_CASE)
                    .find(line)?.groupValues?.get(1)
                if (method != null && !method.equals("NONE", ignoreCase = true)) encrypted = true
            }
            line.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
                Regex("URI=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                    .find(line)?.groupValues?.get(1)
                    ?.let { initUrl = resolveHlsUrl(baseUrl, it) }
            }
            line.startsWith("#EXTINF:", ignoreCase = true) -> {
                pendingDuration = line.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: 0.0
            }
            line.startsWith("#EXT-X-ENDLIST", ignoreCase = true) -> ended = true
            line.isEmpty() || line.startsWith("#") -> {}
            else -> {
                if (pendingDuration >= 0) {
                    segments.add(HlsSegment(resolveHlsUrl(baseUrl, line), pendingDuration))
                    pendingDuration = -1.0
                }
            }
        }
    }
    if (segments.isEmpty()) return null
    return HlsMediaPlaylist(
        segments = segments,
        initUrl = initUrl,
        totalDurationSec = segments.sumOf { it.durationSec },
        encrypted = encrypted,
        ended = ended,
    )
}

/**
 * Parses `#EXT-X-STREAM-INF` entries so the player can offer real resolution
 * choices for adaptive HLS (selection is applied via preferredMaximumResolution).
 */
fun parseHlsVariants(playlist: String, baseUrl: String = ""): List<HlsVariant> {
    val lines = playlist.replace("\r\n", "\n").split('\n')
    val variants = mutableListOf<HlsVariant>()
    var pendingHeight = -1
    var pendingBandwidth = 0L

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
            val attrs = trimmed.substringAfter(':')
            pendingHeight = Regex("RESOLUTION=\\d+x(\\d+)", RegexOption.IGNORE_CASE)
                .find(attrs)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
                ?: -1
            pendingBandwidth = Regex("BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE)
                .find(attrs)
                ?.groupValues
                ?.get(1)
                ?.toLongOrNull()
                ?: 0L
        } else if (pendingHeight >= 0 && trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
            val url = when {
                trimmed.startsWith("http") -> trimmed
                baseUrl.isNotEmpty() -> baseUrl.substringBeforeLast('/') + "/" + trimmed.trimStart('/')
                else -> trimmed
            }
            variants.add(HlsVariant(pendingHeight, pendingBandwidth, url))
            pendingHeight = -1
            pendingBandwidth = 0L
        }
    }
    return variants.distinctBy { it.height }.sortedByDescending { it.height }
}
