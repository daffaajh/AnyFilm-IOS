package com.anyfilm.app.data

/**
 * Request headers for MovieBox CDN media (playback and downloads).
 * The web CDN answers 429 unless Referer/Origin carried in the stream cookie are
 * forwarded, while the hakunaymatata edge (bcdn…/bcdnt) answers 429 when they ARE
 * present. When [url] is a hakunaymatata media edge, only the UA/cookies are kept.
 */
fun mediaHeaders(
    cookie: String,
    url: String = "",
    userAgent: String = "MovieBoxPro/16.2.1 (Android 14; com.community.mbox.in)",
): Map<String, String> {
    val host = url.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()
    val dropBrowserOrigin = host.startsWith("bcdn")
    val headers = linkedMapOf("User-Agent" to userAgent)
    if (cookie.isBlank()) return headers
    val extraCookies = mutableListOf<String>()
    cookie.split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { pair ->
        val lower = pair.lowercase()
        when {
            lower.startsWith("user-agent=") -> headers["User-Agent"] = pair.substringAfter('=').trim()
            lower.startsWith("referer=") -> if (!dropBrowserOrigin) {
                headers["Referer"] = pair.substringAfter('=').trim()
            }
            lower.startsWith("origin=") -> if (!dropBrowserOrigin) {
                headers["Origin"] = pair.substringAfter('=').trim()
            }
            lower.startsWith("cookie=") -> {
                val value = pair.substringAfter('=').trim()
                if (value.isNotEmpty()) extraCookies.add(value)
            }
            else -> extraCookies.add(pair)
        }
    }
    if (extraCookies.isNotEmpty()) headers["Cookie"] = extraCookies.joinToString("; ")
    return headers
}
