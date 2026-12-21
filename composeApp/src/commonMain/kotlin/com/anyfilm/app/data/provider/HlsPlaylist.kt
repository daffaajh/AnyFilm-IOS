package com.anyfilm.app.data.provider

/** One rendition advertised by an HLS master playlist. */
data class HlsVariant(
    val height: Int,
    val bandwidth: Long,
    val url: String,
)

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
                baseUrl.isNotEmpty() -> baseUrl.substringBeforeLast('/') + "/" + trimmed
                else -> trimmed
            }
            variants.add(HlsVariant(pendingHeight, pendingBandwidth, url))
            pendingHeight = -1
            pendingBandwidth = 0L
        }
    }
    return variants.distinctBy { it.height }.sortedByDescending { it.height }
}
