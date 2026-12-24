package com.anyfilm.app.data.provider

import com.anyfilm.app.data.AppStorage
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.network.createHttpClient
import com.anyfilm.app.util.hmacMd5
import com.anyfilm.app.util.md5Hex
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.encodeURLParameter
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * MovieBox provider, ported from the Android client without the local proxy.
 * Talks to the official BFF hosts directly with the same request signing.
 */
@OptIn(ExperimentalEncodingApi::class, ExperimentalTime::class)
class MovieBoxClient(private val region: String = DEFAULT_REGION) {

    private companion object {
        const val VERSION_NAME = "4.0.03.0930.03"
        const val VERSION_CODE = 50020132
        const val APP_ID = "4U01pxRu278GqCZKY9"
        const val STOCK_CERT_SHA256 = "03d4b741632d136bc23e2de4c6adcdb7712f1980b619c183221801730bbd0410"
        const val BUILD_TAG_SALT = "oneroom"
        const val SIGN_KEY = "76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O"
        const val LOGIN_ENDPOINT = "/wefeed-mobile-bff/user-api/visitor-login"
        const val SEARCH_ENDPOINT = "/wefeed-mobile-bff/subject-api/search"
        const val TRENDING_ENDPOINT = "/wefeed-mobile-bff/subject-api/trending/v2"
        const val DETAIL_ENDPOINT = "/wefeed-mobile-bff/subject-api/get"
        const val PLAY_INFO_ENDPOINT = "/wefeed-mobile-bff/subject-api/play-info/v2"
        const val RESOURCE_ENDPOINT = "/wefeed-mobile-bff/subject-api/resource/v2"
        const val RESOURCE_POSITION_ENDPOINT = "/wefeed-mobile-bff/subject-api/resource-position/v2"
        const val EXT_CAPTIONS_ENDPOINT = "/wefeed-mobile-bff/subject-api/get-ext-captions"
        const val STREAM_CAPTIONS_ENDPOINT = "/wefeed-mobile-bff/subject-api/get-stream-captions"
        const val TV_PLAY_INFO_ENDPOINT = "/wefeed-tv-bff/subject/play-info/v2"
        const val TAB_OPERATING_ENDPOINT = "/wefeed-mobile-bff/tab-operating"
        const val SEASON_INFO_ENDPOINT = "/wefeed-mobile-bff/subject-api/season-info/v2"

        val HOSTS = listOf(
            "https://apig.inmoviebox.com",
            "https://api6.aoneroom.com",
            "https://api5.aoneroom.com",
            "https://api4.aoneroom.com",
            "https://api4sg.aoneroom.com",
            "https://api3.aoneroom.com",
            "https://api6sg.aoneroom.com",
            "https://api.inmoviebox.com",
        )

        // Only the TV host serves /wefeed-tv-bff (the other TV-pool entries answer 404)
        // and its play-info works unauthenticated with X-Client-Status=1.
        val TV_HOSTS = listOf("https://tv.aoneroom.com")
        // 404 is not retried on the mobile BFF (the Android client only retries it for TV).
        val RETRY_CODES = setOf(403, 406, 407, 429, 500, 502, 503, 504)
        val TV_RETRY_CODES = RETRY_CODES + 404
        const val MAX_CAPTION_STREAM_IDS = 4

        // The BFF has many mirrors, but walking all of them waits minutes when
        // they are down. A request tries at most this many hosts within the
        // wall-clock budget below.
        const val MAX_HOSTS_PER_REQUEST = 3
        const val HOST_LOOP_DEADLINE_MS = 30_000L
        const val API_REQUEST_TIMEOUT_MS = 12_000L
        const val API_CONNECT_TIMEOUT_MS = 8_000L

        // Subtitle scans are expensive (detail + play-info + captions per dub):
        // cap the dubs and the cache so switching audio stays fast and bounded.
        const val MAX_DUB_SUBTITLE_SCANS = 4
        const val SUBTITLE_CACHE_ENTRIES = 24
    }

    private val http = createHttpClient()

    private val tokenKey = "moviebox_token_$region"
    private val tokenMutex = Mutex()
    private var token: String? = AppStorage.getString(tokenKey)
    private var tokenExpiry: Long = jwtExpiry(token) ?: 0L
    private var hostIndex = 0
    private var tvHostIndex = 0
    private val subtitleCache = MovieBoxBoundedCache<String, List<MovieBoxSubtitle>>(SUBTITLE_CACHE_ENTRIES)
    private val subtitleCacheMutex = Mutex()

    /** Last request diagnostic (canonical string + what was actually sent). */
    var lastDebug: String = ""
        private set
    private val deviceId: String = AppStorage.getString("mb_device_id")
        ?: randomHex(32).also { AppStorage.putString("mb_device_id", it) }
    private val gaid: String = AppStorage.getString("mb_gaid")
        ?: randomHex(32).also { AppStorage.putString("mb_gaid", it) }

    private fun randomHex(length: Int): String {
        val chars = "0123456789abcdef"
        return buildString { repeat(length) { append(chars[Random.nextInt(chars.length)]) } }
    }

    private fun now(): Long = Clock.System.now().toEpochMilliseconds()

    private fun language(): String = when (region) {
        "ID" -> "id"
        "BR" -> "pt"
        "RU" -> "ru"
        "FR" -> "fr"
        "IT" -> "it"
        "MX" -> "es"
        "DE" -> "de"
        "NL" -> "nl"
        "MY" -> "ms"
        "DZ" -> "ar"
        "PK" -> "ur"
        "BD" -> "bn"
        else -> "en"
    }

    private fun timezone(): String = when (region) {
        "ID" -> "Asia/Jakarta"
        "AU", "US" -> "Australia/Sydney"
        "DE" -> "Europe/Berlin"
        "NL" -> "Europe/Amsterdam"
        "FR" -> "Europe/Paris"
        "IT" -> "Europe/Rome"
        "MX" -> "America/Mexico_City"
        "BR" -> "America/Sao_Paulo"
        "RU" -> "Europe/Moscow"
        else -> "Asia/Kolkata"
    }

    private fun acceptLanguage(): String = when (region) {
        "ID" -> "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7"
        "IN" -> "en-IN,hi-IN;q=0.9,en;q=0.8"
        else -> "en-US,en;q=0.9"
    }

    private fun clientInfoJson(clientBuild: String): String = buildString {
        append("{")
        append("\"package_name\":\"com.community.oneroom\",")
        append("\"version_name\":\"$VERSION_NAME\",")
        append("\"version_code\":$VERSION_CODE,")
        append("\"os\":\"android\",")
        append("\"os_version\":\"14\",")
        append("\"install_ch\":\"ps\",")
        append("\"device_id\":\"$deviceId\",")
        append("\"install_store\":\"ps\",")
        append("\"gaid\":\"$gaid\",")
        append("\"brand\":\"samsung\",")
        append("\"model\":\"SM-S911B\",")
        append("\"system_language\":\"${language()}\",")
        append("\"net\":\"NETWORK_WIFI\",")
        append("\"region\":\"$region\",")
        append("\"timezone\":\"${timezone()}\",")
        append("\"sp_code\":\"51010\",")
        append("\"X-Play-Mode\":\"2\",")
        append("\"X-Client-Build\":\"$clientBuild\"")
        append("}")
    }

    private fun generateXClientBuild(timestampMs: Long): String {
        val randPart = Random.nextInt(1000)
        val sec = timestampMs / 1000L
        val ms = (timestampMs % 1000L).toString().padStart(3, '0')
        val stamp = "$sec${ms}000$randPart"
        val tagHash = md5Hex("$STOCK_CERT_SHA256$BUILD_TAG_SALT$stamp")
        return "$stamp.$tagHash"
    }

    /** Per-request budget: BFF calls are small JSON, so fail fast and rotate host. */
    private fun HttpRequestBuilder.apiTimeouts() {
        timeout {
            requestTimeoutMillis = API_REQUEST_TIMEOUT_MS
            connectTimeoutMillis = API_CONNECT_TIMEOUT_MS
        }
    }

    private suspend fun rawRequest(
        method: String,
        endpoint: String,
        query: Map<String, String>,
        body: String,
        withToken: Boolean,
        tv: Boolean = false,
    ): Pair<Int, String> {
        val nowMs = now()
        val timestamp = nowMs.toString()
        val clientToken = "$timestamp,${md5Hex(timestamp.reversed())}"
        val clientBuild = generateXClientBuild(nowMs)
        val bodyBytes = body.encodeToByteArray()
        val bodyLength = if (bodyBytes.isEmpty()) "" else bodyBytes.size.toString()
        val bodyHash = if (bodyBytes.isEmpty()) "" else md5Hex(bodyBytes.take(102400).toByteArray())
        val accept = "application/json"
        val contentTypeObj = ContentType.parse("application/json;charset=UTF-8")
        // Sign the exact wire value so the server's canonical string matches ours.
        val contentTypeValue = contentTypeObj.toString()
        val userAgent = "com.community.oneroom/$VERSION_CODE (Linux; U; Android 14; en_US; SM-S911B; Build/TP1A.220624.014; Cronet/135.0.7012.3)"

        val hosts = if (tv) TV_HOSTS else HOSTS
        val retryCodes = if (tv) TV_RETRY_CODES else RETRY_CODES
        var lastCode = 0
        var lastBody = ""
        val deadline = now() + HOST_LOOP_DEADLINE_MS

        for ((attempt, idx) in hostOrder(if (tv) tvHostIndex else hostIndex, hosts.size, MAX_HOSTS_PER_REQUEST).withIndex()) {
            // Don't start another host once the budget is gone: the UI should get
            // an answer (or an error) instead of waiting for minutes.
            if (attempt > 0 && now() >= deadline) break
            val baseUrl = hosts[idx]
            val hostNetloc = baseUrl.removePrefix("https://")

            val allQuery = LinkedHashMap<String, String>()
            allQuery["host"] = hostNetloc
            allQuery.putAll(query)

            val url = buildString {
                append(baseUrl).append(endpoint)
                if (allQuery.isNotEmpty()) {
                    append("?")
                    append(allQuery.entries.joinToString("&") { "${it.key}=${it.value.encodeURLParameter()}" })
                }
            }

            val canonicalQuery = allQuery.entries
                .sortedBy { it.key }
                .joinToString("&") { "${it.key}=${it.value}" }
            val canonicalString =
                "$method\n$accept\n$contentTypeValue\n$bodyLength\n$timestamp\n$bodyHash\n$endpoint?$canonicalQuery"

            val keyBytes = Base64.decode(SIGN_KEY)
            val signature = Base64.encode(hmacMd5(keyBytes, canonicalString.encodeToByteArray()))

            val headers = linkedMapOf(
                "User-Agent" to userAgent,
                "Accept" to accept,
                "Accept-Language" to acceptLanguage(),
                "Content-Type" to contentTypeValue,
                "X-M-Version" to VERSION_NAME,
                "X-Sign-Version" to "2.0",
                "appid" to APP_ID,
                "region" to region,
                "lang" to language(),
                "os" to "android",
                "X-Timestamp" to timestamp,
                "Referer" to "$baseUrl/",
                "X-Client-Token" to clientToken,
                "X-Client-Build" to clientBuild,
                "x-tr-signature" to "$timestamp|2|$signature",
                "X-Play-Mode" to "2",
                "X-Family-Mode" to "0",
                "X-Idle-Data" to "1",
                "X-Client-Info" to clientInfoJson(clientBuild),
            )
            if (withToken && !tv && !token.isNullOrEmpty()) {
                headers["Authorization"] = "Bearer $token"
                headers["X-Client-Status"] = "0"
            } else {
                headers["X-Client-Status"] = "1"
            }
            if (region == "ID") {
                // The BFF geolocates by IP; mirror the Android client's regional spoof (103.10.x.x = ID).
                headers["X-Forwarded-For"] = "103.10.65.1"
                headers["X-Real-IP"] = "103.10.65.1"
                headers["CF-Connecting-IP"] = "103.10.65.1"
            }

            val response: HttpResponse = try {
                if (method == "POST") {
                    http.post(url) {
                        apiTimeouts()
                        headers.forEach { (k, v) -> if (k != "Content-Type") header(k, v) }
                        setBody(ByteArrayContent(body.encodeToByteArray(), contentTypeObj))
                    }
                } else {
                    http.get(url) {
                        apiTimeouts()
                        headers.forEach { (k, v) -> header(k, v) }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                lastCode = 0
                lastBody = e.message ?: "network error"
                continue
            }

            lastCode = response.status.value
            lastBody = response.bodyAsText()
            lastDebug = buildString {
                val sent = response.call.request
                appendLine("canonical=<$canonicalString>")
                appendLine("sentUrl=<$url>")
                appendLine("sentContentType=<${sent.headers["Content-Type"]}>")
                appendLine("sentTimestamp=<${sent.headers["X-Timestamp"]}>")
                appendLine("sentSignature=<${sent.headers["x-tr-signature"]}>")
            }
            if (lastCode !in retryCodes) {
                if (tv) tvHostIndex = idx else hostIndex = idx
                break
            }
        }
        return lastCode to lastBody
    }

    /**
     * Visitor token with expiry check and persistence. A mutex prevents parallel
     * screens from bootstrapping (and overwriting) the token at the same time.
     */
    private suspend fun ensureToken(force: Boolean = false): String? = tokenMutex.withLock {
        val current = token
        val stillValid = !current.isNullOrEmpty() &&
            (tokenExpiry == 0L || now() < tokenExpiry - 60_000L)
        if (!force && stillValid) return@withLock current

        // Keep the previous token until a fresh one is actually obtained: a
        // failed refresh must not throw away a still-valid token (or its cache).
        val previous = current
        val previousExpiry = tokenExpiry
        val payload = "{\"device_id\":\"$deviceId\",\"deviceId\":\"$deviceId\"}"
        val (code, body) = rawRequest("POST", LOGIN_ENDPOINT, emptyMap(), payload, withToken = false)
        val fresh = if (code in 200..299) {
            Regex("\"token\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        } else {
            null
        }
        if (!fresh.isNullOrEmpty()) {
            token = fresh
            tokenExpiry = jwtExpiry(fresh) ?: 0L
            AppStorage.putString(tokenKey, fresh)
            fresh
        } else {
            token = previous
            tokenExpiry = previousExpiry
            previous
        }
    }

    /** Runs a signed request and recovers once from an expired/invalid token. */
    private suspend fun authorized(
        method: String,
        endpoint: String,
        query: Map<String, String> = emptyMap(),
        body: String = "",
    ): Pair<Int, String> {
        val initialToken = ensureToken()
        var result = rawRequest(method, endpoint, query, body, withToken = !initialToken.isNullOrEmpty())
        if (result.first == 401 || result.first == 441) {
            val refreshed = ensureToken(force = true)
            // Retry only when the refresh produced a different token; otherwise
            // the same token would just get the same 401.
            if (!refreshed.isNullOrEmpty() && refreshed != initialToken) {
                result = rawRequest(method, endpoint, query, body, withToken = true)
            }
        }
        return result
    }

    private fun errorJson(code: Int, body: String): String = buildJsonObject {
        put("error", code.toString())
        put("body", body.take(800))
    }.toString()

    suspend fun getJson(endpoint: String, query: Map<String, String> = emptyMap()): String {
        val (code, body) = authorized("GET", endpoint, query)
        return if (code in 200..299) body else errorJson(code, body)
    }

    private suspend fun postJson(endpoint: String, payload: String): String {
        val (code, body) = authorized("POST", endpoint, body = payload)
        return if (code in 200..299) body else errorJson(code, body)
    }

    suspend fun trending(): String =
        postJson(TRENDING_ENDPOINT, "{}")

    suspend fun search(keyword: String, page: Int = 1): String =
        postJson(
            SEARCH_ENDPOINT,
            buildJsonObject {
                put("keyword", keyword)
                put("page", page)
                put("pageSize", 20)
            }.toString(),
        )

    suspend fun trendingMovies(): List<Movie> = parseMovieBoxPage(trending())

    suspend fun searchMovies(keyword: String): List<Movie> = parseMovieBoxPage(search(keyword))

    /** Category rows: 2 = movies, 5 = series, 8 = anime, 29 = Indonesia (same ids as Android). */
    suspend fun tabOperating(tabId: Int = 2, page: Int = 1, pageSize: Int = 50): String =
        getJson(
            TAB_OPERATING_ENDPOINT,
            mapOf("tabId" to tabId.toString(), "page" to page.toString(), "pageSize" to pageSize.toString()),
        )

    suspend fun homeSections(tabId: Int = 2): List<MovieBoxSection> =
        parseMovieBoxSections(tabOperating(tabId))

    suspend fun detail(subjectId: String): String =
        getJson(DETAIL_ENDPOINT, mapOf("subjectId" to subjectId))

    suspend fun playInfo(
        subjectId: String,
        resourceId: String,
        se: Int = 1,
        ep: Int = 1,
        quality: String = "720p",
    ): String = getJson(
        PLAY_INFO_ENDPOINT,
        buildMap {
            put("subjectId", subjectId)
            put("quality", quality)
            put("resourceId", resourceId)
            put("tabId", "2")
            put("categoryType", "all")
            // Movies have no seasons: callers pass 0 and the params are omitted.
            if (se > 0) put("se", se.toString())
            if (ep > 0) put("ep", ep.toString())
        },
    )

    /**
     * Streams for a play session with two recoveries: trap/expired URLs are
     * rebuilt from `signCookie` (urlprefix / CloudFront), and when nothing
     * playable is left, `/resource-position/v2` is asked for a fresh link
     * (the same failover the Android client uses on 404/403).
     */
    suspend fun playStreams(
        subjectId: String,
        resourceId: String,
        se: Int = 1,
        ep: Int = 1,
        quality: String = "1080p",
    ): List<PlayStream> {
        val raw = playInfo(subjectId, resourceId, se = se, ep = ep, quality = quality)
        val recovered = parsePlayStreams(raw).map { it.recoveredMediaUrl() }
        if (recovered.any { it.isPlayable() }) return recovered

        val failCode = bffErrorCode(raw)?.takeIf { it == 403 || it == 404 } ?: 404
        val failUrl = recovered.firstOrNull { it.url.isNotBlank() }?.url.orEmpty()
        val fallback = runCatching {
            resourcePositionStreams(
                subjectId = subjectId,
                resourceId = resourceId,
                failUrl = failUrl,
                failCode = failCode,
                se = se,
                ep = ep,
            )
        }.getOrDefault(emptyList())
        return (recovered + fallback).distinctBy { it.url }
    }

    suspend fun playBundle(
        subjectId: String,
        resourceId: String,
        se: Int = 1,
        ep: Int = 1,
        quality: String = "1080p",
    ): PlayInfoData? = parsePlayInfo(
        playInfo(subjectId, resourceId, se = se, ep = ep, quality = quality),
    )

    /**
     * TV BFF play-info: unauthenticated, signed for tv.aoneroom.com. It returns full
     * progressive H.264 MP4s (`data.resources`) where the mobile BFF only sends DASH.
     * A 407 signature hiccup gets one fresh-timestamp retry.
     */
    suspend fun tvPlayInfo(subjectId: String, se: Int = 0, ep: Int = 0): String {
        val query = mapOf(
            "subjectId" to subjectId,
            "se" to se.toString(),
            "ep" to ep.toString(),
            "vipLevel" to "1",
            "isVip" to "true",
        )
        var result = rawRequest("GET", TV_PLAY_INFO_ENDPOINT, query, "", withToken = false, tv = true)
        if (result.first !in 200..299) {
            result = rawRequest("GET", TV_PLAY_INFO_ENDPOINT, query, "", withToken = false, tv = true)
        }
        val (code, body) = result
        return if (code in 200..299) body else errorJson(code, body)
    }

    suspend fun tvPlayStreams(subjectId: String, se: Int = 0, ep: Int = 0): List<PlayStream> =
        parseTvPlayStreams(tvPlayInfo(subjectId, se = se, ep = ep)).playableStreams()

    suspend fun detailExtras(subjectId: String): MovieBoxDetailExtras =
        parseDetailExtras(detail(subjectId), fallbackSubjectId = subjectId)

    suspend fun seasonInfo(subjectId: String): String =
        getJson(SEASON_INFO_ENDPOINT, mapOf("subjectId" to subjectId))

    /** Fetches an arbitrary text resource (subtitle .srt/.vtt files), with optional UA/Referer/Cookie. */
    suspend fun fetchText(url: String, headers: Map<String, String> = emptyMap()): String =
        http.get(url) {
            headers.forEach { (key, value) ->
                this.headers.remove(key)
                header(key, value)
            }
        }.bodyAsText()

    suspend fun extCaptions(
        subjectId: String,
        resourceId: String,
        se: Int = 0,
        ep: Int = 0,
        lan: String? = null,
    ): String = getJson(
        EXT_CAPTIONS_ENDPOINT,
        buildMap {
            put("subjectId", subjectId)
            put("resourceId", resourceId)
            if (se > 0) put("se", se.toString())
            if (ep > 0) put("ep", ep.toString())
            if (!lan.isNullOrBlank()) put("lan", lan)
        },
    )

    suspend fun streamCaptions(subjectId: String, streamId: String): String =
        getJson(STREAM_CAPTIONS_ENDPOINT, mapOf("subjectId" to subjectId, "streamId" to streamId))

    /**
     * Collects every subtitle track available for a play session: the ones inline in
     * play-info plus the external caption endpoints (per resource and per stream).
     */
    suspend fun subtitleTracks(
        subjectId: String,
        resourceId: String?,
        streamId: String? = null,
        playInfoRaw: String? = null,
        se: Int = 0,
        ep: Int = 0,
        extraStreamIds: List<String> = emptyList(),
    ): List<MovieBoxSubtitle> {
        val all = mutableListOf<MovieBoxSubtitle>()
        if (playInfoRaw != null) all += parsePlaySubtitles(playInfoRaw)
        // get-ext-captions only accepts positive numeric resource ids; user-uploaded
        // resources are negative and answer PARAMS_ERROR (same guard as the Android client).
        if (resourceId != null && resourceId.isNotEmpty() && resourceId != "0" && resourceId.all { it.isDigit() }) {
            all += captionTracks { extCaptions(subjectId, resourceId, se = se, ep = ep) }
        }
        // The selected stream can be a TV/mirror resource whose key has no captions,
        // while the mobile play-info streamId (or a TV resourceId) still does.
        val captionStreamIds = (listOfNotNull(streamId) + extraStreamIds)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_CAPTION_STREAM_IDS)
        for (id in captionStreamIds) {
            all += captionTracks { streamCaptions(subjectId, id) }
        }
        return dedupeSubtitles(all)
    }

    private suspend fun captionTracks(block: suspend () -> String): List<MovieBoxSubtitle> =
        try {
            parseCaptions(block())
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            emptyList()
        }

    /**
     * Full subtitle set for a play session: the active subject plus at most
     * [maxDubScans] dub subjects (captions often live on the dub's stream).
     * Each dub scan is cached in a bounded LRU so switching audio is cheap.
     */
    suspend fun aggregateSubtitleTracks(
        subjectId: String,
        resourceId: String?,
        streamId: String? = null,
        playInfoRaw: String? = null,
        se: Int = 0,
        ep: Int = 0,
        dubs: List<MovieBoxDub> = emptyList(),
        extras: MovieBoxDetailExtras? = null,
        maxDubScans: Int = MAX_DUB_SUBTITLE_SCANS,
    ): List<MovieBoxSubtitle> {
        val all = mutableListOf<MovieBoxSubtitle>()
        all += subtitleTracks(subjectId, resourceId, streamId, playInfoRaw, se, ep)
        all += extras?.subtitles.orEmpty()
        for (dub in selectDubTargets(dubs, subjectId, maxDubScans)) {
            all += cachedDubSubtitles(dub.subjectId, se, ep)
        }
        return dedupeSubtitles(all)
    }

    private suspend fun cachedDubSubtitles(subjectId: String, se: Int, ep: Int): List<MovieBoxSubtitle> {
        val key = "$subjectId:$se:$ep"
        val cached = subtitleCacheMutex.withLock { subtitleCache[key] }
        if (cached != null) return cached
        val found = runCatching { dubSubtitles(subjectId, se, ep) }.getOrDefault(emptyList())
        subtitleCacheMutex.withLock { subtitleCache.put(key, found) }
        return found
    }

    private suspend fun dubSubtitles(subjectId: String, se: Int, ep: Int): List<MovieBoxSubtitle> {
        val extras = detailExtras(subjectId)
        val resourceId = extras.resourceId ?: return extras.subtitles
        val raw = playInfo(subjectId, resourceId, se = se, ep = ep)
        val streamId = parsePlayInfo(raw)?.streams?.firstOrNull()?.streamKey
        val captions = if (streamId != null) {
            parseCaptions(streamCaptions(subjectId, streamId))
        } else {
            emptyList()
        }
        return extras.subtitles + parsePlaySubtitles(raw) + captions
    }

    /** Mirror fallback when play-info has no stream (same flow as the Android client). */
    var lastResourceRaw: String = ""
        private set

    suspend fun resourceMirrors(subjectId: String, se: Int = 0, ep: Int = 0): List<ResourceItem> {
        val params = mutableMapOf(
            "subjectId" to subjectId,
            "page" to "1",
            "perPage" to "20",
            "all" to "0",
            "startPosition" to "1",
            "endPosition" to "1",
            "pagerMode" to "2",
            "resolution" to "0",
            "isVip" to "true",
        )
        if (se > 0 || ep > 0) {
            params["se"] = se.toString()
            params["epFrom"] = ep.toString()
            params["epTo"] = ep.toString()
        }
        lastResourceRaw = getJson(RESOURCE_ENDPOINT, params)
        return parseResourceMirrors(lastResourceRaw).map { item ->
            if (isPlaceholderMediaUrl(item.playUrl)) {
                recoverMediaUrlFromSignCookie(item.signCookie)?.let { item.copy(resourceLink = it) } ?: item
            } else {
                item
            }
        }
    }

    /** Fresh link from `/resource-position/v2` after a stream 404/403. */
    var lastResourcePositionRaw: String = ""
        private set

    suspend fun resourcePositionStreams(
        subjectId: String,
        resourceId: String,
        failUrl: String = "",
        failCode: Int = 404,
        se: Int = 0,
        ep: Int = 0,
    ): List<PlayStream> {
        val params = mutableMapOf(
            "subjectId" to subjectId,
            "resourceId" to resourceId,
            "failUrl" to failUrl,
            "failCode" to failCode.toString(),
            "resourceNum" to "0",
            "isVip" to "true",
        )
        if (se > 0) params["se"] = se.toString()
        if (ep > 0) params["ep"] = ep.toString()
        lastResourcePositionRaw = getJson(RESOURCE_POSITION_ENDPOINT, params)
        return parseResourcePosition(lastResourcePositionRaw, se = se, ep = ep)
    }
}

/** Host order for one request: rotate from [startIndex] and try at most [maxHosts]. */
internal fun hostOrder(startIndex: Int, hostCount: Int, maxHosts: Int): List<Int> {
    if (hostCount <= 0 || maxHosts <= 0) return emptyList()
    val start = ((startIndex % hostCount) + hostCount) % hostCount
    return (0 until minOf(hostCount, maxHosts)).map { (start + it) % hostCount }
}

/** AppStorage key shared with the region picker in Profile. */
const val REGION_STORAGE_KEY = "pref_region"

/** Region used when Profile has not saved a choice. */
const val DEFAULT_REGION = "ID"

/**
 * Region the running app uses. Read once per process so a new choice in
 * Profile is stored immediately but only takes effect after the app is
 * reopened (the client captures its region at construction).
 */
val appliedMovieBoxRegion: String by lazy {
    AppStorage.getString(REGION_STORAGE_KEY)
        ?.trim()
        ?.uppercase()
        ?.takeIf { it.isNotEmpty() }
        ?: DEFAULT_REGION
}

/** Shared instance so the visitor token is reused across screens. */
val SharedMovieBoxClient: MovieBoxClient by lazy { MovieBoxClient(region = appliedMovieBoxRegion) }

/** `exp` (ms) from a JWT payload, or null when the token is opaque/malformed. */
@OptIn(ExperimentalEncodingApi::class)
private fun jwtExpiry(token: String?): Long? {
    if (token.isNullOrBlank()) return null
    val payload = token.split('.').getOrNull(1) ?: return null
    val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
    val decoded = runCatching { Base64.UrlSafe.decode(padded) }.getOrNull() ?: return null
    val exp = Regex("\"exp\"\\s*:\\s*(\\d+)")
        .find(decoded.decodeToString())
        ?.groupValues
        ?.get(1)
        ?.toLongOrNull()
    return exp?.times(1000)
}
