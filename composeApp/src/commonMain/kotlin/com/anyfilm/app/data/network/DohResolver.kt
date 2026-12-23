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
 * DNS-over-HTTPS providers in preference order; [Off] disables DoH.
 *
 * The endpoints speak the JSON API (`Accept: application/dns-json`): Cloudflare
 * and Google natively, Quad9 through its unfiltered JSON resolver and AdGuard
 * through `/resolve`.
 */
enum class DohProvider(val label: String, val endpoint: String?) {
    Cloudflare("Cloudflare", "https://cloudflare-dns.com/dns-query"),
    Google("Google", "https://dns.google/resolve"),
    Quad9("Quad9", "https://dns11.quad9.net/dns-query"),
    AdGuard("AdGuard", "https://dns.adguard-dns.com/resolve"),
    Off("Off", null);

    /** False only for [Off], which has no endpoint to query. */
    val enabled: Boolean get() = endpoint != null

    companion object {
        /** Providers that can actually answer a query ([Off] excluded), in preference order. */
        val selectable: List<DohProvider> get() = DohProvider.entries.filter { it.enabled }

        /**
         * Provider tried when [provider] fails: the next enabled provider in
         * preference order, wrapping around. Null when there is no alternative.
         */
        fun fallbackFor(provider: DohProvider): DohProvider? {
            val pool = selectable
            if (pool.isEmpty()) return null
            val index = pool.indexOf(provider)
            if (index < 0) return pool.first()
            return if (pool.size == 1) null else pool[(index + 1) % pool.size]
        }

        /** Parses a provider name as persisted in AppStorage; null when unknown. */
        fun fromName(name: String?): DohProvider? =
            DohProvider.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}

@Serializable
private data class DohResponse(val Answer: List<DohAnswer> = emptyList())

@Serializable
private data class DohAnswer(val data: String = "", val type: Int = 0)

object DohResolver {
    private const val CACHE_MAX_ENTRIES = 256

    /** One primary attempt plus one failover attempt. */
    private const val MAX_PROVIDER_ATTEMPTS = 2

    private val CACHE_TTL = 5.minutes

    /** Per-attempt budget: a DoH answer normally arrives in well under a second. */
    private const val REQUEST_TIMEOUT_MS = 6_000L
    private const val CONNECT_TIMEOUT_MS = 4_000L

    private const val IPV4_TYPE = 1
    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    private data class CacheEntry(val ip: String, val storedAt: TimeMark)

    private val json = Json { ignoreUnknownKeys = true }

    private val client = HttpClient {
        install(HttpTimeout) {
            requestTimeoutMillis = REQUEST_TIMEOUT_MS
            connectTimeoutMillis = CONNECT_TIMEOUT_MS
        }
    }

    /**
     * Bounded, TTL'd answer cache. Every access goes through [cacheMutex]
     * because resolve() runs concurrently from proxy connections and app code.
     */
    private val cacheMutex = Mutex()
    private val cache = mutableMapOf<String, CacheEntry>()

    /** Per-key locks so concurrent lookups for the same host share one request. */
    private val lookupLocks = mutableMapOf<String, Mutex>()

    /**
     * Resolves [host] to an IPv4 address using [provider], failing over once to
     * the next enabled provider. Returns null when DoH is off or every attempt
     * failed.
     */
    suspend fun resolve(host: String, provider: DohProvider = DohProvider.Cloudflare): String? {
        if (!provider.enabled) return null
        val key = "${provider.name}:$host"
        cached(key)?.let { return it }

        val lock = cacheMutex.withLock { lookupLocks.getOrPut(key) { Mutex() } }
        try {
            return lock.withLock {
                // Re-check: another caller may have filled the cache while we waited.
                cached(key) ?: query(host, provider)?.also { store(key, it) }
            }
        } finally {
            cacheMutex.withLock {
                // Drop the lock only when nobody else holds or awaits it.
                if (!lock.isLocked) lookupLocks.remove(key)
            }
        }
    }

    suspend fun clearCache() {
        cacheMutex.withLock { cache.clear() }
    }

    private suspend fun query(host: String, provider: DohProvider): String? {
        var current: DohProvider? = provider
        var attempts = 0
        while (current != null && attempts < MAX_PROVIDER_ATTEMPTS) {
            queryOnce(host, current)?.let { return it }
            current = DohProvider.fallbackFor(current)
            attempts++
        }
        return null
    }

    private suspend fun queryOnce(host: String, provider: DohProvider): String? {
        val endpoint = provider.endpoint ?: return null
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

        return runCatching {
            json.decodeFromString<DohResponse>(text)
                .Answer
                .firstOrNull { it.type == IPV4_TYPE }
                ?.data
                ?.takeIf { IPV4.matches(it) }
        }.getOrNull()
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
