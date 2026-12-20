package com.anyfilm.app.data.network

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * DNS-over-HTTPS resolver, ported from the Android client's AppDohDns.
 *
 * Note: Ktor's Darwin engine has no per-request DNS hook, so on iOS this
 * resolver is consumed by the local proxy milestone rather than by the
 * system resolver.
 */
enum class DohProvider(val label: String, val endpoint: String?) {
    Cloudflare("Cloudflare", "https://cloudflare-dns.com/dns-query"),
    Google("Google", "https://dns.google/resolve"),
    Quad9("Quad9", "https://dns.quad9.net:5053/dns-query"),
    AdGuard("AdGuard", "https://dns.adguard-dns.com/dns-query"),
    Off("Off", null),
}

@Serializable
private data class DohResponse(val Answer: List<DohAnswer> = emptyList())

@Serializable
private data class DohAnswer(val data: String = "", val type: Int = 0)

object DohResolver {
    private val json = Json { ignoreUnknownKeys = true }

    private val client = HttpClient {
        install(HttpTimeout) {
            requestTimeoutMillis = 8_000
            connectTimeoutMillis = 6_000
        }
    }

    private val cache = mutableMapOf<String, String>()

    /** Resolves [host] to an IPv4 address using [provider], or null when unavailable. */
    suspend fun resolve(host: String, provider: DohProvider = DohProvider.Cloudflare): String? {
        val endpoint = provider.endpoint ?: return null
        val key = "${provider.name}:$host"
        cache[key]?.let { return it }

        val text = runCatching {
            client.get(endpoint) {
                parameter("name", host)
                parameter("type", "A")
                header("Accept", "application/dns-json")
            }.bodyAsText()
        }.getOrNull() ?: return null

        val ip = runCatching {
            json.decodeFromString<DohResponse>(text)
                .Answer
                .firstOrNull { it.type == 1 }
                ?.data
                ?.takeIf { it.matches(Regex("\\d+\\.\\d+\\.\\d+\\.\\d+")) }
        }.getOrNull()

        if (ip != null) cache[key] = ip
        return ip
    }

    fun clearCache() = cache.clear()
}
