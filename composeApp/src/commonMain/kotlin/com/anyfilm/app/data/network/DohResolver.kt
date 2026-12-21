package com.anyfilm.app.data.network

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    Quad9("Quad9", "https://dns.quad9.net/dns-query"),
    AdGuard("AdGuard", "https://dns.adguard-dns.com/dns-query"),
    Off("Off", null),
}

@Serializable
private data class DohResponse(val Answer: List<DohAnswer> = emptyList())

@Serializable
private data class DohAnswer(val data: String = "", val type: Int = 0)

object DohResolver {
    private const val CACHE_MAX_ENTRIES = 256
    private val CACHE_TTL = 5.minutes

    private data class CacheEntry(val ip: String, val storedAt: TimeMark)

    private val json = Json { ignoreUnknownKeys = true }

    private val client = HttpClient {
        install(HttpTimeout) {
            requestTimeoutMillis = 8_000
            connectTimeoutMillis = 6_000
        }
    }

    /**
     * Bounded, TTL'd answer cache. [Mutex] (not a plain map) because resolve()
     * can be called from several proxy connections/dispatchers at once.
     */
    private val cacheMutex = Mutex()
    private val cache = mutableMapOf<String, CacheEntry>()

    /** Resolves [host] to an IPv4 address using [provider], or null when unavailable. */
    suspend fun resolve(host: String, provider: DohProvider = DohProvider.Cloudflare): String? {
        val endpoint = provider.endpoint ?: return null
        val key = "${provider.name}:$host"
        cached(key)?.let { return it }

        val text = try {
            client.get(endpoint) {
                parameter("name", host)
                parameter("type", "A")
                header("Accept", "application/dns-json")
            }.bodyAsText()
        } catch (e: CancellationException) {
            // Never swallow cancellation (e.g. when the proxy scope is stopped).
            throw e
        } catch (_: Exception) {
            return null
        }

        val ip = runCatching {
            json.decodeFromString<DohResponse>(text)
                .Answer
                .firstOrNull { it.type == 1 }
                ?.data
                ?.takeIf { it.matches(Regex("\\d+\\.\\d+\\.\\d+\\.\\d+")) }
        }.getOrNull()

        if (ip != null) store(key, ip)
        return ip
    }

    suspend fun clearCache() {
        cacheMutex.withLock { cache.clear() }
    }

    private suspend fun cached(key: String): String? = cacheMutex.withLock {
        val entry = cache[key] ?: return@withLock null
        if (entry.storedAt.elapsedNow() > CACHE_TTL) {
            cache.remove(key)
            null
        } else {
            entry.ip
        }
    }

    private suspend fun store(key: String, ip: String) {
        cacheMutex.withLock {
            cache[key] = CacheEntry(ip, TimeSource.Monotonic.markNow())
            if (cache.size <= CACHE_MAX_ENTRIES) return@withLock

            // Evict expired answers first, then arbitrary entries until back under the cap.
            val iterator = cache.entries.iterator()
            while (cache.size > CACHE_MAX_ENTRIES && iterator.hasNext()) {
                if (iterator.next().value.storedAt.elapsedNow() > CACHE_TTL) iterator.remove()
            }
            if (cache.size > CACHE_MAX_ENTRIES) {
                cache.keys.take(cache.size - CACHE_MAX_ENTRIES).forEach { cache.remove(it) }
            }
        }
    }
}
