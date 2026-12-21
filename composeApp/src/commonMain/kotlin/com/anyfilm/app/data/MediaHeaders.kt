package com.anyfilm.app.data

/**
 * Request headers for MovieBox CDN media (playback and downloads).
 * The CDN answers 429 unless Referer/Origin carried in the stream cookie are forwarded.
 */
fun mediaHeaders(
    cookie: String,
    userAgent: String = "MovieBoxPro/16.2.1 (Android 14; com.community.mbox.in)",
): Map<String, String> {
    val headers = linkedMapOf("User-Agent" to userAgent)
    if (cookie.isBlank()) return headers
    val extraCookies = mutableListOf<String>()
    cookie.split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { pair ->
        val lower = pair.lowercase()
        when {
            lower.startsWith("user-agent=") -> headers["User-Agent"] = pair.substringAfter('=').trim()
            lower.startsWith("referer=") -> headers["Referer"] = pair.substringAfter('=').trim()
            lower.startsWith("origin=") -> headers["Origin"] = pair.substringAfter('=').trim()
            else -> extraCookies.add(pair)
        }
    }
    if (extraCookies.isNotEmpty()) headers["Cookie"] = extraCookies.joinToString("; ")
    return headers
}
