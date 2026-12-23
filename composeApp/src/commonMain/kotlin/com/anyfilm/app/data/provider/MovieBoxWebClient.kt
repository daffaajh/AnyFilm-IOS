package com.anyfilm.app.data.provider

import com.anyfilm.app.data.network.createHttpClient
import com.anyfilm.app.util.md5Hex
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

data class WebStream(
    val id: String,
    val url: String,
    val quality: String,
    val resolution: Int,
    val size: String,
    val codecName: String = "",
) {
    val isH264: Boolean get() = codecName.contains("h264", true) || codecName.contains("avc", true)
}

data class WebPlay(
    val streams: List<WebStream>,
    val captions: List<MovieBoxSubtitle> = emptyList(),
    val restricted: Boolean = false,
)

/**
 * Public MovieBox web contract (h5-api.aoneroom.com). The mobile BFF sometimes
 * returns DASH-only or placeholder streams; the web API exposes full MP4
 * streams and captions. Ported from the Android MovieBoxWebResolver flow.
 */
@OptIn(ExperimentalTime::class)
class MovieBoxWebClient {

    companion object {
        const val WEB_API = "https://h5-api.aoneroom.com"
        const val ORIGIN = "https://movieboxhd.net"
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        /** Media CDN requires these as request headers (parsed by mediaHeaders()). */
        const val WEB_MEDIA_COOKIE = "Referer=https://movieboxhd.net/;Origin=https://movieboxhd.net"

        private const val WEB_REQUEST_TIMEOUT_MS = 12_000L
        private const val WEB_CONNECT_TIMEOUT_MS = 8_000L
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val http = createHttpClient()

    private val bearerMutex = Mutex()
    private var bearer: String? = null
    private var bearerExpiry: Long = 0L

    private fun now(): Long = Clock.System.now().toEpochMilliseconds()

    private fun clientToken(): String {
        val seconds = (now() / 1000L).toString()
        return "$seconds,${md5Hex(seconds.reversed())}"
    }

    private fun baseHeaders(detailPath: String?): Map<String, String> = buildMap {
        put("Accept", "application/json")
        put("Content-Type", "application/json")
        put("X-Client-Info", "{\"timezone\":\"Asia/Kolkata\"}")
        put("X-Request-Lang", "en")
        put("x-site-domain", "")
        put(
            "Referer",
            if (detailPath.isNullOrEmpty()) "$ORIGIN/" else "$ORIGIN/detail/$detailPath",
        )
        put("Origin", ORIGIN)
        put("User-Agent", USER_AGENT)
    }

    /** Guest bearer token from the `x-user` response header (cached 30 min). */
    private suspend fun bearer(force: Boolean = false): String? = bearerMutex.withLock {
        val cached = bearer
        if (!force && !cached.isNullOrEmpty() && now() < bearerExpiry) return@withLock cached
        val response = runCatching {
            http.get("$WEB_API/wefeed-h5api-bff/home") {
                timeout {
                    requestTimeoutMillis = WEB_REQUEST_TIMEOUT_MS
                    connectTimeoutMillis = WEB_CONNECT_TIMEOUT_MS
                }
                baseHeaders(null).forEach { (key, value) -> header(key, value) }
                header("X-Client-Token", clientToken())
            }
        }.getOrNull() ?: return@withLock cached?.takeIf { it.isNotEmpty() }
        val xUser = response.headers["x-user"] ?: return@withLock cached?.takeIf { it.isNotEmpty() }
        val token = runCatching {
            ((json.parseToJsonElement(xUser) as? JsonObject)?.get("token") as? JsonPrimitive)?.content
        }.getOrNull()
        // A failed refresh must not drop the still-usable cached token.
        if (token.isNullOrEmpty()) return@withLock cached?.takeIf { it.isNotEmpty() }
        bearer = token
        bearerExpiry = now() + 30 * 60 * 1000L
        token
    }

    private suspend fun webJson(
        path: String,
        detailPath: String? = null,
        postBody: String? = null,
    ): JsonObject? {
        var token = bearer() ?: return null
        repeat(2) { attempt ->
            val response = runCatching {
                if (postBody != null) {
                    http.post("$WEB_API$path") {
                        timeout {
                            requestTimeoutMillis = WEB_REQUEST_TIMEOUT_MS
                            connectTimeoutMillis = WEB_CONNECT_TIMEOUT_MS
                        }
                        baseHeaders(detailPath).forEach { (key, value) -> header(key, value) }
                        header("Authorization", "Bearer $token")
                        setBody(postBody)
                    }
                } else {
                    http.get("$WEB_API$path") {
                        timeout {
                            requestTimeoutMillis = WEB_REQUEST_TIMEOUT_MS
                            connectTimeoutMillis = WEB_CONNECT_TIMEOUT_MS
                        }
                        baseHeaders(detailPath).forEach { (key, value) -> header(key, value) }
                        header("Authorization", "Bearer $token")
                    }
                }
            }.getOrNull() ?: return null
            if (response.status.value == 401 && attempt == 0) {
                token = bearer(force = true) ?: return null
                return@repeat
            }
            val text = runCatching { response.bodyAsText() }.getOrNull() ?: return null
            return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        }
        return null
    }

    /** Accepts a detail path segment (`call-me-bae-hindi-Ig3hyhM07l4`) or a full detail URL. */
    fun detailPathFrom(detailUrl: String?): String? {
        val raw = detailUrl?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val after = if (raw.contains("/detail/")) raw.substringAfter("/detail/") else raw.substringAfterLast('/')
        val path = after.substringBefore('?').substringBefore('#').trim('/')
        if (path.isEmpty() || path.length > 240) return null
        val allowed = path.all { it.isLetterOrDigit() || it == '-' || it == '_' }
        return path.takeIf { allowed }
    }

    private suspend fun searchDetailPath(subjectId: String, title: String): String? {
        val keywords = listOf(
            title.trim(),
            title.replace(Regex("\\s*[\\[\\(][^\\]\\)]*[\\]\\)]"), " ").trim(),
        ).filter { it.isNotEmpty() }.distinct().take(2)

        for (keyword in keywords) {
            val body = buildJsonObject {
                put("keyword", keyword)
                put("page", 1)
                put("perPage", 24)
                put("subjectType", 0)
            }.toString()
            val root = webJson("/wefeed-h5api-bff/subject/search", postBody = body) ?: continue
            val data = root["data"] as? JsonObject ?: continue
            val items = (data["items"] as? JsonArray) ?: (data["list"] as? JsonArray) ?: continue
            for (element in items) {
                val obj = element as? JsonObject ?: continue
                val id = (obj["subjectId"] ?: obj["id"])?.asText()
                if (id != subjectId) continue
                val detail = (obj["detailPath"] ?: obj["detailUrl"])?.asText()
                detailPathFrom(detail)?.let { return it }
            }
        }
        return null
    }

    /**
     * Resolves a full web stream list for a subject. `se`/`ep` must be 0 for films.
     * Returns null when the web contract has nothing usable either.
     */
    suspend fun resolvePlay(
        subjectId: String,
        title: String,
        detailUrl: String? = null,
        se: Int = 0,
        ep: Int = 0,
    ): WebPlay? {
        if (subjectId.isBlank()) return null
        val detailPath = detailPathFrom(detailUrl) ?: searchDetailPath(subjectId, title) ?: return null
        val path = "/wefeed-h5api-bff/subject/play?subjectId=${subjectId.encodeURLParameter()}" +
            "&se=$se&ep=$ep&detailPath=${detailPath.encodeURLParameter()}&streamSignType=1"
        val root = webJson(path, detailPath) ?: return null
        val play = parseWebPlay(root)
        val streamId = play.streams.firstOrNull()?.id.orEmpty()
        val captions = if (streamId.isNotEmpty()) captions(subjectId, streamId, detailPath) else emptyList()
        return play.copy(captions = captions)
    }

    suspend fun captions(
        subjectId: String,
        streamId: String,
        detailPath: String? = null,
    ): List<MovieBoxSubtitle> {
        val path = "/wefeed-h5api-bff/subject/caption?subjectId=${subjectId.encodeURLParameter()}" +
            "&id=${streamId.encodeURLParameter()}"
        val root = webJson(path, detailPath) ?: return emptyList()
        return parseCaptions(root.toString())
    }

    fun parseWebPlay(root: JsonObject): WebPlay {
        val data = root["data"] as? JsonObject ?: root
        val restricted = flagTrue(data, "limited") || flagTrue(data, "vipLocked")
        val array = data["streams"] as? JsonArray ?: JsonArray(emptyList())
        val streams = array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            if (flagTrue(obj, "vipLocked")) return@mapNotNull null
            if (hasDrm(obj["drm"])) return@mapNotNull null
            val codec = obj["codecName"]?.asText()?.trim()?.lowercase().orEmpty()
            if (codec.isNotEmpty() && codec !in setOf("h264", "avc", "h265", "hevc")) return@mapNotNull null
            val url = (obj["url"] ?: obj["playUrl"] ?: obj["src"])?.asText()?.trim().orEmpty()
            if (!url.startsWith("https://") || isPlaceholderMediaUrl(url)) return@mapNotNull null
            WebStream(
                id = (obj["id"] ?: obj["streamId"])?.asText().orEmpty(),
                url = url,
                quality = obj["quality"]?.asText().orEmpty(),
                resolution = resolutionOf(obj),
                size = obj["size"]?.asText().orEmpty(),
                codecName = codec,
            )
        }.distinctBy { it.url }
            .sortedWith(
                compareByDescending<WebStream> { it.isH264 }.thenByDescending { it.resolution },
            )
        return WebPlay(streams, emptyList(), restricted)
    }

    private fun resolutionOf(obj: JsonObject): Int {
        (obj["resolution"]?.asText()?.trimEnd('p', 'P')?.toIntOrNull())
            ?.takeIf { it in 1..4320 }
            ?.let { return it }
        (obj["resolutions"]?.asText())
            ?.split(',')
            ?.mapNotNull { it.trim().trimEnd('p', 'P').toIntOrNull() }
            ?.filter { it in 1..4320 }
            ?.maxOrNull()
            ?.let { return it }
        (obj["quality"]?.asText()?.trimEnd('p', 'P')?.toIntOrNull())
            ?.takeIf { it in 1..4320 }
            ?.let { return it }
        (obj["height"]?.asText()?.toIntOrNull())?.takeIf { it in 1..4320 }?.let { return it }
        return 0
    }

    private fun flagTrue(obj: JsonObject, key: String): Boolean {
        val value = obj[key] as? JsonPrimitive ?: return false
        return value.content.equals("true", ignoreCase = true) || value.content == "1"
    }

    private fun hasDrm(value: JsonElement?): Boolean = when (value) {
        null -> false
        is JsonPrimitive -> value.content.isNotEmpty() && value.content != "null" && value.content != "0"
        else -> true
    }
}

private fun JsonElement?.asText(): String? = when (this) {
    is JsonPrimitive -> content.takeIf { it.isNotBlank() && it != "null" }
    is JsonObject -> sequenceOf("url", "text", "name")
        .mapNotNull { key -> (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } }
        .firstOrNull()
    else -> null
}

/** Shared instance so the guest bearer is reused across screens. */
val SharedMovieBoxWebClient: MovieBoxWebClient by lazy { MovieBoxWebClient() }
