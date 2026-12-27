package com.anyfilm.app.data.provider

import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.Provider
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
data class MovieBoxSubject(
    val subjectId: String = "",
    @SerialName("id") val id: String = "",
    val title: String = "",
    val name: String = "",
    val description: String = "",
    val releaseDate: String = "",
    val year: String = "",
    val genre: String = "",
    val countryName: String? = null,
    @SerialName("imdbRatingValue") val imdbRating: String = "",
    val cover: JsonElement? = null,
    val poster: JsonElement? = null,
    val horizontalPoster: JsonElement? = null,
    val horizontalCover: JsonElement? = null,
    val banner: JsonElement? = null,
    val image: JsonElement? = null,
) {
    val mediaId: String get() = subjectId.ifBlank { id }

    val displayTitle: String get() = title.ifBlank { name }

    /** Poster preference mirrors the Android client: poster → cover → wide art. */
    val posterUrl: String get() = poster.imageUrl()
        ?: cover.imageUrl()
        ?: horizontalPoster.imageUrl()
        ?: horizontalCover.imageUrl()
        ?: banner.imageUrl()
        ?: image.imageUrl()
        ?: ""
}

private val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

private fun JsonElement?.imageUrl(): String? {
    val raw = when (this) {
        is JsonPrimitive -> content
        is JsonObject -> (this["url"] ?: this["webpUrl"] ?: this["thumbUrl"])
            ?.let { (it as? JsonPrimitive)?.content }
        is JsonArray -> firstOrNull()?.imageUrl()
        else -> null
    }?.trim().orEmpty()
    if (raw.isEmpty() || raw == "null") return null
    return if (raw.startsWith("//")) "https:$raw" else raw
}

/** Normalizes one list entry (flat or wrapped in `{"subject": {...}}`), or null when unusable. */
fun parseMovieBoxSubject(element: JsonElement): MovieBoxSubject? {
    val obj = element as? JsonObject ?: return null
    val subjectElement = obj["subject"] ?: obj
    return runCatching { json.decodeFromJsonElement<MovieBoxSubject>(subjectElement) }.getOrNull()
}

/** Drops entries without an id or poster and normalizes title/year fields. */
fun MovieBoxSubject.toMovie(): Movie? {
    val id = mediaId
    if (id.isBlank()) return null
    val poster = posterUrl
    if (poster.isBlank()) return null
    val yearValue = releaseDate.ifBlank { year }.trim()
    return Movie(
        id = id,
        title = displayTitle.ifBlank { "Untitled" },
        year = yearValue.take(4).takeIf { it.isNotBlank() && it != "null" },
        posterUrl = poster,
        provider = Provider.MovieBox,
    )
}

/**
 * Parses search/trending payloads. The BFF has used `data.items`, `data.list`,
 * `data.subjects` and a bare `data` array across versions, so all shapes are accepted.
 */
fun parseMovieBoxPage(raw: String): List<Movie> {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
    val data = root["data"]
    val elements: List<JsonElement> = when (data) {
        is JsonArray -> data
        is JsonObject -> {
            val list = listOf("items", "list", "subjects", "movieList")
                .firstNotNullOfOrNull { key -> (data[key] as? JsonArray)?.takeIf { it.isNotEmpty() } }
            // A bare subject object (detail-style payload) still yields one card.
            list ?: listOf(data)
        }
        else -> emptyList()
    }
    return elements.mapNotNull { parseMovieBoxSubject(it)?.toMovie() }
}

/** One row of the MovieBox home feed (`tab-operating`). */
data class MovieBoxSection(
    val title: String,
    val movies: List<Movie>,
)

/** One season of a series with its episode count and available resolutions (`season-info/v2`). */
data class MovieBoxSeason(
    val se: Int,
    val maxEp: Int,
    val resolutions: List<Int> = emptyList(),
)

fun parseSeasons(raw: String): List<MovieBoxSeason> {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
    val data = root.dataObject()
    val seasons = data.firstItems("seasons", "seasonList", "list")
    return seasons.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val se = obj.number("se") ?: obj.number("season") ?: return@mapNotNull null
        val maxEp = obj.number("maxEp") ?: obj.number("episodeCount") ?: obj.number("totalEpisode") ?: 0
        val resolutions = (obj["resolutions"] as? JsonArray)?.mapNotNull { item ->
            when (item) {
                is JsonPrimitive -> item.content.resolutionOrNull()
                is JsonObject -> item.text("resolution")?.resolutionOrNull()
                    ?: item.text("height")?.resolutionOrNull()
                    ?: item.text("quality")?.resolutionOrNull()
                    ?: item.number("resolution")
                    ?: item.number("height")
                else -> null
            }
        }.orEmpty().filter { it > 0 }.distinct().sortedDescending()
        if (se <= 0 || maxEp <= 0) null else MovieBoxSeason(se, maxEp, resolutions)
    }
}

private fun JsonElement.textValue(): String? = when (this) {
    is JsonPrimitive -> content.takeIf { it.isNotBlank() && it != "null" }
    is JsonObject -> sequenceOf("text", "title", "name")
        .mapNotNull { key -> (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } }
        .firstOrNull()
    else -> null
}

/**
 * Parses a home feed (`tab-operating`): `data.items[]` rows, each with a title and a
 * `subjects[]` list. Banners, filters and other non-subject rows are skipped.
 */
fun parseMovieBoxSections(raw: String): List<MovieBoxSection> {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
    val data = root.dataObject()
    val rows = data.firstItems("items", "sections")
    if (rows.isEmpty()) return emptyList()
    return rows.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val type = (obj["type"] as? JsonPrimitive)?.content.orEmpty()
        if (type == "BANNER" || type == "FILTER") return@mapNotNull null
        val title = sequenceOf("title", "name", "sectionName", "rowType")
            .mapNotNull { key -> obj[key]?.textValue()?.trim()?.takeIf { it.isNotEmpty() } }
            .firstOrNull()
            ?: return@mapNotNull null
        val items = sequenceOf("subjects", "items", "list", "movieList")
            .mapNotNull { key -> (obj[key] as? JsonArray)?.takeIf { it.isNotEmpty() } }
            .firstOrNull()
            ?: JsonArray(emptyList())
        val movies = items.mapNotNull { parseMovieBoxSubject(it)?.toMovie() }.distinctBy { it.id }
        if (movies.isEmpty()) null else MovieBoxSection(title, movies)
    }
}

@Serializable
data class PlayInfoResponse(
    val code: Int = -1,
    val data: PlayInfoData? = null,
)

@Serializable
data class PlayInfoData(
    val streams: List<PlayStream> = emptyList(),
    val streamList: List<PlayStream> = emptyList(),
    @Serializable(with = SubtitleListSerializer::class) val subTitleList: List<MovieBoxSubtitle> = emptyList(),
    // Caption aliases differ per endpoint, so keep the raw element and normalize it lazily.
    val subtitles: JsonElement? = null,
    val displayResolutions: String = "",
)

/**
 * Reads any JSON scalar as text: the BFF sends `height`/`resolution` as either
 * numbers (`720`) or strings (`"720p"`), and both must survive deserialization.
 */
private object FlexibleStringSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("MovieBoxFlexibleString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        if (decoder is JsonDecoder) {
            return (decoder.decodeJsonElement() as? JsonPrimitive)?.content.orEmpty()
        }
        return decoder.decodeString()
    }

    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
}

/** Reads `duration` whether the BFF sends `95`, `"95"` or `95.0`. */
private object FlexibleIntSerializer : KSerializer<Int> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("MovieBoxFlexibleInt", PrimitiveKind.INT)

    override fun deserialize(decoder: Decoder): Int {
        if (decoder is JsonDecoder) {
            val content = (decoder.decodeJsonElement() as? JsonPrimitive)?.content.orEmpty()
            return content.toDoubleOrNull()?.toInt() ?: 0
        }
        return decoder.decodeInt()
    }

    override fun serialize(encoder: Encoder, value: Int) = encoder.encodeInt(value)
}

/** Caption lists arrive as arrays, single objects or language-keyed maps. */
private object SubtitleListSerializer : KSerializer<List<MovieBoxSubtitle>> {
    private val delegate = ListSerializer(MovieBoxSubtitle.serializer())

    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun deserialize(decoder: Decoder): List<MovieBoxSubtitle> =
        if (decoder is JsonDecoder) decoder.decodeJsonElement().subtitleEntries() else emptyList()

    override fun serialize(encoder: Encoder, value: List<MovieBoxSubtitle>) =
        encoder.encodeSerializableValue(delegate, value)
}

@Serializable
data class PlayStream(
    val format: String = "",
    val url: String = "",
    val resolutions: String = "",
    @Serializable(with = FlexibleStringSerializer::class) val size: String = "",
    @Serializable(with = FlexibleIntSerializer::class) val duration: Int = 0,
    val codecName: String = "",
    val signCookie: String = "",
    @SerialName("id") @Serializable(with = FlexibleStringSerializer::class) val id: String = "",
    @SerialName("streamId") @Serializable(with = FlexibleStringSerializer::class) val streamId: String = "",
    @Serializable(with = FlexibleStringSerializer::class) val quality: String = "",
    @SerialName("resolution") @Serializable(with = FlexibleStringSerializer::class) val resolutionField: String = "",
    @Serializable(with = FlexibleStringSerializer::class) val height: String = "",
) {
    val streamKey: String get() = id.ifEmpty { streamId }

    /**
     * Best known height: the `resolutions` list first, then the single
     * `resolution`/`quality`/`height` fields, then URL patterns (e.g. `/2160p/`, `_4k.`).
     */
    val resolution: Int
        get() = resolutions.resolutionListOrNull()
            ?: resolutionField.resolutionListOrNull()
            ?: quality.resolutionListOrNull()
            ?: height.resolutionOrNull()
            ?: url.urlResolutionOrNull()
            ?: 0

    val label: String
        get() = when {
            format.equals("Auto", ignoreCase = true) -> "Auto"
            resolution >= 2160 -> "4K / ${resolution}p"
            resolution > 0 -> "${resolution}p"
            else -> format.ifBlank { "Auto" }
        }

    /** HLS master playlists: AVPlayer switches bitrate itself, so one entry is enough. */
    val isAdaptive: Boolean
        get() = url.contains(".m3u8", ignoreCase = true) || format.equals("HLS", ignoreCase = true)

    val isH264: Boolean get() = codecName.equals("h264", true) || codecName.equals("avc", true)

    /** AVPlayer only decodes these codecs; AV1/VP9/VVC would render audio-only or nothing. */
    val isSupportedCodec: Boolean
        get() {
            val codec = codecName.trim().lowercase()
            if (codec.isEmpty()) return true
            return codec.contains("h264") || codec.contains("avc") ||
                codec.contains("hevc") || codec.contains("h265") ||
                codec.contains("hvc1") || codec.contains("hev1")
        }
}

private val URL_RESOLUTION = Regex("""(?:^|[/_\-.?&=])(\d{3,4})p(?:[/_\-.?&#]|$)""", RegexOption.IGNORE_CASE)
private val URL_4K_RESOLUTION = Regex("""(?:^|[/_\-.?&=])4k(?:[/_\-.?&#]|$)""", RegexOption.IGNORE_CASE)
private val URL_QUERY_RESOLUTION = Regex("""(?:resolution|height|quality|res)=(\d{3,4})p?(?:[&#]|$)""", RegexOption.IGNORE_CASE)
private val DIMENSIONS_RESOLUTION = Regex("""\b\d{3,4}\s*[x×]\s*(\d{3,4})\b""", RegexOption.IGNORE_CASE)
private val INLINE_P_RESOLUTION = Regex("""\b(\d{3,4})\s*p\b""", RegexOption.IGNORE_CASE)

private fun String.urlResolutionOrNull(): Int? {
    URL_RESOLUTION.find(this)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 144..4320 }?.let { return it }
    URL_QUERY_RESOLUTION.find(this)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 144..4320 }?.let { return it }
    if (URL_4K_RESOLUTION.containsMatchIn(this)) return 2160
    return null
}

private fun String.resolutionOrNull(): Int? {
    val raw = trim()
    if (raw.isEmpty()) return null
    val lower = raw.lowercase()
    if (lower == "4k" || lower == "uhd" || lower.contains("4k") || lower.contains("uhd")) return 2160
    if (lower == "2k" || lower == "qhd" || lower.contains("qhd")) return 1440
    DIMENSIONS_RESOLUTION.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 144..4320 }?.let { return it }
    INLINE_P_RESOLUTION.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 144..4320 }?.let { return it }
    val text = raw.trimEnd('p', 'P')
    val value = text.toIntOrNull() ?: text.toDoubleOrNull()?.toInt()
    if (value != null && value in 144..4320) return value
    return when {
        lower == "fhd" || lower == "full hd" || lower == "fullhd" -> 1080
        lower == "hd" -> 720
        lower == "sd" -> 480
        else -> null
    }
}

private fun String.resolutionListOrNull(): Int? =
    split(',', '|', ';').mapNotNull { it.resolutionOrNull() }.maxOrNull()

private val PLACEHOLDER_MARKERS = listOf(
    "macdn.aoneroom.com",
    "b164fbfb4347792950bdfbfb563d39d9",
    "please_update",
    "update_app",
    "/preview/",
)

/** True for anti-piracy placeholders / preview traps. */
fun isPlaceholderMediaUrl(url: String): Boolean {
    val lower = url.trim().lowercase()
    return lower.isEmpty() || PLACEHOLDER_MARKERS.any { lower.contains(it) }
}

// ── Expired / trap URL recovery ─────────────────────────────────────────

/**
 * Reads a cookie value (`urlprefix=...`, `CloudFront-Policy=...`) out of a raw
 * Cookie header. Cookies are `; `-separated, so the value ends at the next `;`.
 */
private fun cookieValue(cookie: String, name: String): String? {
    val start = cookie.indexOf(name, ignoreCase = true)
    if (start < 0) return null
    val valueStart = start + name.length
    val end = cookie.indexOf(';', valueStart).let { if (it < 0) cookie.length else it }
    return cookie.substring(valueStart, end).trim().takeIf { it.isNotEmpty() }
}

/** Decodes base64 whether it is padded, unpadded, URL-safe or standard. */
@OptIn(ExperimentalEncodingApi::class)
private fun decodeBase64Loose(value: String): String? {
    val compact = value.trim()
        .replace("%3D", "=", ignoreCase = true)
        .filterNot { it == '\n' || it == '\r' || it == ' ' }
    if (compact.isEmpty()) return null
    val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
    runCatching { Base64.UrlSafe.decode(padded).decodeToString() }.getOrNull()?.let { return it }
    val standard = padded.replace('-', '+').replace('_', '/').replace('~', '/')
    return runCatching { Base64.Default.decode(standard).decodeToString() }.getOrNull()
}

/** Turns a signed media prefix into an HLS URL (AVPlayer cannot play DASH). */
private fun mediaIndexUrl(prefix: String): String? {
    var url = prefix.trim()
    if (!url.startsWith("https://", ignoreCase = true)) return null
    if (url.endsWith("*")) url = url.dropLast(1)
    url = url.trimEnd('/')
    if (url.isEmpty() || isPlaceholderMediaUrl(url)) return null
    // Already a file (index.m3u8, movie.mp4): keep it untouched.
    if (url.substringAfterLast('/').contains('.')) return url
    return "$url/index.m3u8"
}

private fun cloudFrontUrl(cookie: String): String? {
    val policy = cookieValue(cookie, "CloudFront-Policy=")
        ?: cookieValue(cookie, "Policy=")
        ?: return null
    val decoded = decodeBase64Loose(policy) ?: return null
    val root = runCatching { json.parseToJsonElement(decoded) as? JsonObject }.getOrNull() ?: return null
    val statement = when (val value = root["Statement"]) {
        is JsonArray -> value.firstOrNull { it is JsonObject }
        is JsonObject -> value
        else -> null
    } as? JsonObject ?: return null
    val resource = when (val value = statement["Resource"]) {
        is JsonPrimitive -> value.content
        is JsonArray -> value.firstOrNull()?.let { (it as? JsonPrimitive)?.content }
        else -> null
    } ?: return null
    return mediaIndexUrl(resource)
}

private fun urlPrefixUrl(cookie: String): String? {
    val raw = cookieValue(cookie, "urlprefix=") ?: return null
    // The value is base64 followed by an optional `:...` suffix.
    val encoded = raw.substringBefore(':').substringBefore(';')
    val decoded = decodeBase64Loose(encoded) ?: return null
    return mediaIndexUrl(decoded)
}

/**
 * Best-effort recovery of an expired/trap media URL from its `signCookie`:
 * CloudFront policies and `urlprefix=` both encode the (still valid) media prefix.
 */
fun recoverMediaUrlFromSignCookie(signCookie: String): String? {
    if (signCookie.isBlank()) return null
    return cloudFrontUrl(signCookie) ?: urlPrefixUrl(signCookie)
}

/**
 * Trims whitespace and upgrades protocol-relative (`//...`) and cleartext
 * (`http://...`) media URLs to `https://`.
 */
fun normalizeStreamUrl(raw: String): String {
    val trimmed = raw.trim()
    return when {
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
        else -> trimmed
    }
}

/** Swaps a placeholder/expired URL for the one hidden in [signCookie], when decodable. */
fun PlayStream.recoveredMediaUrl(): PlayStream {
    val current = normalizeStreamUrl(url)
    if (current.isNotEmpty() && !isPlaceholderMediaUrl(current)) {
        return if (current == url) this else copy(url = current)
    }
    val decoded = recoverMediaUrlFromSignCookie(signCookie)?.let(::normalizeStreamUrl) ?: return this
    if (isPlaceholderMediaUrl(decoded)) return this
    return copy(url = decoded)
}

/** HTTP-ish error code from `{"error":"404"}` or a BFF `code` field. */
fun bffErrorCode(raw: String): Int? {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
    val value = (root["error"] ?: root["code"]) as? JsonPrimitive ?: return null
    return value.content.toIntOrNull()
}

/**
 * AVPlayer cannot play DASH manifests and the provider sometimes returns them,
 * which shows as a black player with a ticking clock. Placeholder/anti-piracy
 * URLs are equally useless.
 */
fun PlayStream.isPlayable(): Boolean {
    val u = normalizeStreamUrl(url).lowercase()
    if (!u.startsWith("https://")) return false
    if (!isSupportedCodec) return false
    if (format.equals("DASH", ignoreCase = true) || u.contains(".mpd")) return false
    return !isPlaceholderMediaUrl(u)
}

/**
 * Keeps only streams AVPlayer can play, preserving EVERY distinct resolution
 * (2160p/4K, 1440p, 1080p, 720p, 540p, 480p, 360p, 240p, etc.) sorted highest -> lowest
 * alongside an adaptive `Auto` HLS master playlist when present.
 */
fun List<PlayStream>.playableStreams(): List<PlayStream> {
    val playable = map { it.recoveredMediaUrl() }.filter { it.isPlayable() }
    val adaptive = playable.filter { it.isAdaptive }
    val adaptiveMaster = adaptive
        .sortedWith(
            compareByDescending<PlayStream> { it.url.contains("master", ignoreCase = true) }
                .thenByDescending { it.resolution == 0 }
                .thenByDescending { it.format.equals("HLS", ignoreCase = true) }
                .thenBy { URL_RESOLUTION.containsMatchIn(it.url) },
        )
        .firstOrNull()

    // Keep all progressive streams plus any non-master adaptive variants that carry
    // an explicit resolution, preferring H.264 per resolution and sorting highest -> lowest.
    val explicitStreams = playable
        .filter { !it.isAdaptive || (it.url != adaptiveMaster?.url && it.resolution > 0) }
        .sortedWith(
            // H.264 first within the same resolution so distinctBy prefers H.264 over HEVC.
            compareByDescending<PlayStream> { if (it.isH264) 1 else 0 }
                .thenByDescending { it.resolution },
        )
        // Unknown-resolution streams are distinct URLs, not one shared "0p" bucket.
        .distinctBy { if (it.resolution > 0) "r${it.resolution}" else it.url }
        .sortedWith(
            compareByDescending<PlayStream> { it.resolution }
                .thenByDescending { if (it.isH264) 1 else 0 },
        )

    if (explicitStreams.isEmpty()) {
        return listOfNotNull(adaptiveMaster?.copy(format = "Auto"))
    }
    return if (adaptiveMaster != null && explicitStreams.none { it.url == adaptiveMaster.url }) {
        explicitStreams + adaptiveMaster.copy(format = "Auto")
    } else {
        explicitStreams
    }
}

/**
 * "Auto" quality: conservative cap per network (480p on cellular, 720p on Wi-Fi),
 * H.264 preferred because HEVC is the usual cause of audio-only playback.
 */
fun List<PlayStream>.autoStream(cellular: Boolean): PlayStream? {
    val cap = if (cellular) 480 else 720
    val candidates = filter { it.resolution in 1..cap }
    return candidates.firstOrNull { it.isH264 }
        ?: candidates.firstOrNull()
        ?: firstOrNull { it.isH264 }
        ?: firstOrNull()
}

fun parsePlayInfo(raw: String): PlayInfoData? {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
    val decoded = root?.let { obj ->
        val candidate: JsonElement = when (val data = obj["data"]) {
            is JsonObject -> data
            is JsonArray -> data.firstOrNull { it is JsonObject } ?: obj
            else -> obj
        }
        runCatching { json.decodeFromJsonElement<PlayInfoData>(candidate) }.getOrNull()
            ?: runCatching { json.decodeFromJsonElement<PlayInfoData>(obj) }.getOrNull()
    } ?: runCatching { json.decodeFromString<PlayInfoResponse>(raw).data }.getOrNull()
    return decoded?.withRecoveredStreams()
}

private fun PlayInfoData.withRecoveredStreams(): PlayInfoData = copy(
    streams = streams.map { it.recoveredMediaUrl() },
    streamList = streamList.map { it.recoveredMediaUrl() },
)

fun parsePlayStreams(raw: String): List<PlayStream> = parsePlayInfo(raw)?.let { data ->
    data.streams.ifEmpty { data.streamList }
} ?: emptyList()

fun parsePlaySubtitles(raw: String): List<MovieBoxSubtitle> {
    val info = parsePlayInfo(raw) ?: return emptyList()
    return info.subTitleList + info.subtitles.subtitleEntries()
}

/**
 * TV BFF `/wefeed-tv-bff/subject/play-info/v2` keeps its streams under `data.resources`
 * (with `url`, `resolution`, `codec`/`codecName`) and returns no `data.streams`. The TV
 * host delivers full progressive H.264 MP4s while the mobile BFF only had DASH HEVC.
 */
fun parseTvPlayStreams(raw: String): List<PlayStream> = try {
    val root = json.parseToJsonElement(raw) as? JsonObject ?: return emptyList()
    val data = root.dataObject()
    val entries = data.firstItems("streams", "streamList").toList() +
        data.firstItems("resources").toList()
    entries.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val signCookie = obj.text("signCookie").orEmpty()
        val rawUrl = (obj.text("url") ?: obj.text("resourceLink") ?: obj.text("playUrl"))
            ?.let(::normalizeStreamUrl)
            .orEmpty()
        val resolution = obj.text("resolution")
            ?: obj.text("resolutions")
            ?: obj.text("quality")
            ?: obj.text("height")
            ?: ""
        val codec = obj.text("codecName") ?: obj.text("codec") ?: ""
        val candidate = PlayStream(
            format = obj.text("format") ?: "MP4",
            url = rawUrl,
            resolutions = resolution,
            size = obj.text("size").orEmpty(),
            duration = obj.text("duration")?.toDoubleOrNull()?.toInt() ?: 0,
            codecName = codec,
            signCookie = signCookie,
            // TV `resources[].resourceId` is accepted by get-stream-captions as id.
            id = obj.text("id") ?: obj.text("streamId") ?: obj.text("resourceId") ?: "",
        ).recoveredMediaUrl()
        candidate.takeIf { it.isPlayable() }
    }.distinctBy { it.url }
} catch (_: Exception) {
    emptyList()
}

// ── Dubs, resources and captions ────────────────────────────────────────

@Serializable
data class MovieBoxDub(
    val subjectId: String = "",
    val lanName: String = "",
    val original: Boolean = false,
)

@Serializable
data class MovieBoxResource(
    val resourceId: String = "",
    val name: String = "",
    val totalEpisode: Int = 0,
)

@Serializable
data class MovieBoxSubtitle(
    val lan: String = "",
    val lanName: String = "",
    val url: String = "",
) {
    val label: String get() = lanName.ifBlank { lan.ifBlank { "Track" } }
}

/** Everything the detail screen needs from `/subject-api/get`, parsed once. */
data class MovieBoxDetailExtras(
    val subjectId: String,
    val title: String = "",
    val description: String = "",
    val coverUrl: String = "",
    val resourceId: String? = null,
    val seNum: Int = 0,
    val subjectType: Int = 0,
    val detailUrl: String = "",
    val dubs: List<MovieBoxDub> = emptyList(),
    val resources: List<MovieBoxResource> = emptyList(),
    val subtitles: List<MovieBoxSubtitle> = emptyList(),
    val rating: String = "",
    val countryName: String = "",
    val durationMinutes: Int = 0,
) {
    /** subjectType 2 is a series; everything else is treated as a film. */
    val isTvShow: Boolean get() = subjectType == 2
}

private fun JsonObject.text(key: String): String? {
    val value = this[key] as? JsonPrimitive ?: return null
    return value.content.takeIf { it.isNotBlank() && it != "null" }
}

private fun JsonObject.number(key: String): Int? =
    text(key)?.toDoubleOrNull()?.toInt()

private fun JsonObject.flag(key: String): Boolean =
    text(key)?.equals("true", ignoreCase = true) == true || text(key) == "1"

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

/** `data` may be an object, an array of objects, or missing entirely. */
private fun JsonObject.dataObject(): JsonObject {
    val raw = this["data"]
    val obj = when (raw) {
        is JsonObject -> raw
        is JsonArray -> (raw.firstOrNull { it is JsonObject && it.containsKey("subjectId") }
            ?: raw.firstOrNull { it is JsonObject }) as? JsonObject
        else -> null
    }
    return obj ?: this
}

private val ENTRY_KEYS = setOf(
    "subjectId", "resourceId", "url", "src", "lan", "lanName", "id", "streamId", "name",
)

/**
 * Reads a list field that may be an array, a single entry object or a map of
 * entries keyed by language/id (`{"eng": {...}, "ind": {...}}`).
 */
private fun JsonObject.entryList(key: String): JsonArray = when (val value = this[key]) {
    is JsonArray -> value
    is JsonObject -> {
        if (ENTRY_KEYS.any { value.containsKey(it) }) {
            JsonArray(listOf(value))
        } else {
            val nested = value.values.filterIsInstance<JsonObject>()
            if (nested.isNotEmpty() && nested.size == value.size) JsonArray(nested) else JsonArray(listOf(value))
        }
    }
    else -> JsonArray(emptyList())
}

private fun JsonObject.items(key: String): JsonArray = entryList(key)

private fun JsonObject.firstItems(vararg keys: String): JsonArray {
    for (key in keys) {
        val value = entryList(key)
        if (value.isNotEmpty()) return value
    }
    return JsonArray(emptyList())
}

// ── Loose scalars (ratings, countries, durations) ──────────────────────

private fun JsonElement.ratingValues(limit: Int = 8): List<String> = when (this) {
    is JsonPrimitive -> content
        .takeIf { it.isNotBlank() && it != "null" && it.toDoubleOrNull() != null }
        ?.let { listOf(it) }
        .orEmpty()
    is JsonObject -> {
        val preferred = sequenceOf("imdb", "value", "score", "rating", "tomato", "douban")
            .mapNotNull { key -> this[key]?.ratingValues(limit) }
            .firstOrNull()
        preferred ?: values.flatMap { it.ratingValues(limit) }
    }
    is JsonArray -> take(limit).flatMap { it.ratingValues(limit) }
    else -> emptyList()
}

private fun JsonObject.ratingText(): String =
    sequenceOf("imdbRatingValue", "imdbRating", "rating", "score", "ratingValue")
        .mapNotNull { text(it) }
        .firstOrNull()
        ?: (this["ratings"] ?: this["rating"])?.ratingValues()?.firstOrNull().orEmpty()

private fun JsonElement.countryNames(limit: Int = 6): List<String> = when (this) {
    is JsonPrimitive -> content.split(',', '/')
        .map { it.trim() }
        .filter { it.isNotEmpty() && it != "null" }
        .take(limit)
    is JsonObject -> {
        val named = sequenceOf("name", "countryName", "title", "text")
            .mapNotNull { key -> (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" } }
            .firstOrNull()
        if (named != null) listOf(named) else values.flatMap { it.countryNames(limit) }.take(limit)
    }
    is JsonArray -> flatMap { it.countryNames(limit) }.take(limit)
    else -> emptyList()
}

private fun JsonObject.countryText(): String =
    (this["countryName"] ?: this["country"] ?: this["countries"] ?: this["region"])
        ?.countryNames()
        ?.distinct()
        ?.joinToString(", ")
        .orEmpty()

private fun JsonElement.durationText(): String? = when (this) {
    is JsonPrimitive -> content.takeIf { it.isNotBlank() && it != "null" }
    is JsonObject -> sequenceOf("value", "text", "duration", "minutes", "seconds")
        .mapNotNull { key -> this[key]?.durationText() }
        .firstOrNull()
    is JsonArray -> firstOrNull()?.durationText()
    else -> null
}

/** Understands `7200` (seconds), `120` (minutes), `02:05:00`, `2h 5m` and `125 min`. */
private fun String.toDurationMinutes(): Int? {
    val value = trim().lowercase()
    if (value.isEmpty()) return null
    Regex("""^(\d{1,3}):(\d{2})(?::(\d{2}))?$""").find(value)?.let { match ->
        val first = match.groupValues[1].toInt()
        val second = match.groupValues[2].toInt()
        val third = match.groupValues[3].toIntOrNull()
        return if (third != null) first * 60 + second + if (third >= 30) 1 else 0
        else first + if (second >= 30) 1 else 0
    }
    val hours = Regex("""(\d+)\s*(?:h|hr|hour)""").find(value)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val minutes = Regex("""(\d+)\s*(?:m|min|minute)""").find(value)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    if (hours > 0 || minutes > 0) return hours * 60 + minutes
    val seconds = Regex("""(\d+)\s*(?:s|sec|second)""").find(value)?.groupValues?.get(1)?.toIntOrNull()
    if (seconds != null) return (seconds + 30) / 60
    val numeric = value.toDoubleOrNull() ?: return null
    if (numeric <= 0) return null
    // The BFF mixes seconds (7200) and minutes (120): big values are seconds.
    return if (numeric >= 1000) (numeric / 60.0).toInt() else numeric.toInt()
}

private fun JsonObject.durationMinutes(): Int =
    (this["duration"] ?: this["runtime"] ?: this["durationMinutes"] ?: this["totalDuration"])
        ?.durationText()
        ?.toDurationMinutes()
        ?: 0

fun parseDetailExtras(raw: String, fallbackSubjectId: String = ""): MovieBoxDetailExtras {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: return MovieBoxDetailExtras(fallbackSubjectId)
    // `data` can be an array on some BFF versions, and the real fields may sit
    // under data.subject on others.
    val rawData = root.dataObject()
    val data = rawData.obj("subject")?.let { JsonObject(rawData + it) } ?: rawData
    val subjectId = data.text("subjectId") ?: fallbackSubjectId

    val dubs = data.items("dubs").mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj.text("subjectId") ?: return@mapNotNull null
        MovieBoxDub(
            subjectId = id,
            lanName = obj.text("lanName") ?: obj.text("name") ?: obj.text("language") ?: "Dub",
            original = obj.flag("original"),
        )
    }

    val detectorResources = data.items("resourceDetectors").mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj.text("resourceId") ?: return@mapNotNull null
        MovieBoxResource(
            resourceId = id,
            name = obj.text("name") ?: obj.text("uploadBy") ?: "Resource",
            totalEpisode = obj.number("totalEpisode") ?: 0,
        )
    }
    // The BFF sometimes only advertises resources through data.languages.
    val languageResources = data.items("languages").mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        if (!(obj.text("type") ?: "").equals("resource", ignoreCase = true)) return@mapNotNull null
        val id = obj.text("subjectId") ?: obj.text("id") ?: return@mapNotNull null
        MovieBoxResource(
            resourceId = id,
            name = obj.text("name") ?: "Resource",
            totalEpisode = obj.number("totalEpisode") ?: 0,
        )
    }
    val resources = (detectorResources + languageResources).distinctBy { it.resourceId }

    val resourceId = data.text("resourceId")
        ?: resources.firstOrNull { it.resourceId.trimStart('-').all { ch -> ch.isDigit() } && it.resourceId != "0" }?.resourceId

    val subtitles = data.firstItems("subTitleList", "subtitles").mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val url = obj.text("url") ?: obj.text("src") ?: return@mapNotNull null
        if (!url.startsWith("http")) return@mapNotNull null
        MovieBoxSubtitle(
            lan = obj.text("lan") ?: obj.text("lang") ?: obj.text("language") ?: "",
            lanName = obj.text("lanName") ?: obj.text("label") ?: obj.text("name") ?: "",
            url = url,
        )
    }

    return MovieBoxDetailExtras(
        subjectId = subjectId,
        title = data.text("title") ?: data.text("name") ?: "",
        description = data.text("description") ?: "",
        coverUrl = data["cover"].imageUrl() ?: data.text("coverUrl") ?: "",
        resourceId = resourceId,
        seNum = data.number("seNum") ?: data.number("totalEpisode") ?: 0,
        subjectType = data.number("subjectType") ?: 0,
        detailUrl = data.text("detailUrl") ?: "",
        dubs = dubs,
        resources = resources,
        subtitles = dedupeSubtitles(subtitles),
        rating = data.ratingText(),
        countryName = data.countryText(),
        durationMinutes = data.durationMinutes(),
    )
}

/** Parses caption payloads from get-ext-captions / get-stream-captions / web caption. */
fun parseCaptions(raw: String): List<MovieBoxSubtitle> = try {
    val root = json.parseToJsonElement(raw) as? JsonObject ?: return emptyList()
    val data: JsonElement = root["data"] ?: root
    val captions = when (data) {
        is JsonArray -> data.subtitleEntries()
        is JsonObject -> data.firstItems("extCaptions", "captions", "subTitleList", "list").subtitleEntries()
        else -> emptyList()
    }
    dedupeSubtitles(captions)
} catch (_: Exception) {
    emptyList()
}

/** Normalizes caption arrays; non-object entries and relative URLs are dropped. */
private fun JsonElement?.subtitleEntries(): List<MovieBoxSubtitle> {
    val array = when (this) {
        is JsonArray -> this
        is JsonObject -> {
            val known = this["list"] ?: this["items"] ?: this["subTitleList"]
            when (known) {
                is JsonArray -> known
                is JsonObject -> JsonArray(listOf(known))
                else -> {
                    val nested = values.filterIsInstance<JsonObject>()
                    if (nested.isNotEmpty() && nested.size == size) JsonArray(nested) else JsonArray(listOf(this))
                }
            }
        }
        else -> null
    } ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val url = (obj.text("url") ?: obj.text("src"))?.trim() ?: return@mapNotNull null
        if (!url.startsWith("http")) return@mapNotNull null
        MovieBoxSubtitle(
            lan = obj.text("lan") ?: obj.text("lang") ?: obj.text("language") ?: "",
            lanName = obj.text("lanName") ?: obj.text("label") ?: obj.text("name") ?: "",
            url = url,
        )
    }
}

/** Dedupes by URL; repeated languages get a (2), (3)… suffix so the picker stays readable. */
fun dedupeSubtitles(input: List<MovieBoxSubtitle>): List<MovieBoxSubtitle> {
    val seen = mutableSetOf<String>()
    val counts = mutableMapOf<String, Int>()
    val result = mutableListOf<MovieBoxSubtitle>()
    for (sub in input) {
        val url = sub.url.trim()
        if (url.isEmpty() || !seen.add(url.lowercase())) continue
        val base = sub.label
        val key = base.lowercase()
        val count = (counts[key] ?: 0) + 1
        counts[key] = count
        result.add(
            if (count > 1) sub.copy(lanName = "$base ($count)") else sub,
        )
    }
    return result
}

@Serializable
data class ResourceResponse(
    val code: Int = -1,
    val data: ResourceData? = null,
)

@Serializable
data class ResourceData(
    val list: List<ResourceItem> = emptyList(),
)

@Serializable
data class ResourceItem(
    val resourceLink: String = "",
    val downloadUrl: String = "",
    val url: String = "",
    val signCookie: String = "",
    @Serializable(with = FlexibleStringSerializer::class) val size: String = "",
    @Serializable(with = FlexibleStringSerializer::class) val resolution: String = "",
    val codecName: String = "",
    @Serializable(with = FlexibleIntSerializer::class) val duration: Int = 0,
    val resourceId: String = "",
    @Serializable(with = FlexibleIntSerializer::class) val se: Int = 0,
    @Serializable(with = FlexibleIntSerializer::class) val ep: Int = 0,
) {
    val playUrl: String get() = resourceLink.ifEmpty { downloadUrl }.ifEmpty { url }
}

/** Converts a `/resource/v2` mirror (including codec/quality metadata) into a player candidate. */
fun ResourceItem.toPlayStream(): PlayStream = PlayStream(
    format = "MP4",
    url = playUrl,
    resolutions = resolution,
    size = size,
    duration = duration,
    codecName = codecName,
    signCookie = signCookie,
    id = resourceId,
)

fun parseResourceMirrors(raw: String): List<ResourceItem> = try {
    json.decodeFromString<ResourceResponse>(raw).data?.list?.filter { it.playUrl.isNotEmpty() } ?: emptyList()
} catch (_: Exception) {
    emptyList()
}

/**
 * Parses `/subject-api/resource-position/v2` (fresh link for a dead stream).
 * Entries for another season/episode and trap URLs are dropped.
 */
fun parseResourcePosition(raw: String, se: Int = 0, ep: Int = 0): List<PlayStream> {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
    val data: JsonElement = root["data"] ?: return emptyList()
    val entries: List<JsonElement> = when (data) {
        is JsonArray -> data
        is JsonObject -> entryListOf(data, "list", "items", "resourceList").ifEmpty { listOf(data) }
        else -> emptyList()
    }
    return entries.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val itemSe = obj.number("se") ?: obj.number("season") ?: 0
        val itemEp = obj.number("ep") ?: obj.number("episode") ?: 0
        if (se > 0 && itemSe > 0 && itemSe != se) return@mapNotNull null
        if (ep > 0 && itemEp > 0 && itemEp != ep) return@mapNotNull null
        val url = (obj.text("resourceLink") ?: obj.text("downloadUrl") ?: obj.text("url"))
            ?.let(::normalizeStreamUrl)
            ?: return@mapNotNull null
        if (!url.startsWith("https://", ignoreCase = true) || isPlaceholderMediaUrl(url)) return@mapNotNull null
        PlayStream(
            format = obj.text("format") ?: "MP4",
            url = url,
            resolutions = obj.text("resolution") ?: obj.text("resolutions") ?: obj.text("height") ?: "",
            size = obj.text("size").orEmpty(),
            duration = obj.text("duration")?.toDoubleOrNull()?.toInt() ?: 0,
            codecName = obj.text("codecName").orEmpty(),
            signCookie = obj.text("signCookie").orEmpty(),
            id = obj.text("resourceId") ?: obj.text("id").orEmpty(),
        )
    }.distinctBy { it.url }
}

/** Entry list from a response object, tolerating arrays, single objects and maps. */
private fun entryListOf(obj: JsonObject, vararg keys: String): List<JsonElement> {
    for (key in keys) {
        val value = obj[key] ?: continue
        return when (value) {
            is JsonArray -> value
            is JsonObject -> value.values.filterIsInstance<JsonObject>().ifEmpty { listOf(value) }
            else -> emptyList()
        }
    }
    return emptyList()
}

/**
 * Tiny LRU used for subtitle scans. [maxEntries] bounds memory; callers still
 * need their own lock when shared between coroutines.
 */
class MovieBoxBoundedCache<K, V>(maxEntries: Int) {
    private val max = maxEntries.coerceAtLeast(1)
    private val entries = LinkedHashMap<K, V>()

    val size: Int get() = entries.size

    operator fun get(key: K): V? {
        val value = entries.remove(key) ?: return null
        entries[key] = value // re-insert: most recently used
        return value
    }

    fun put(key: K, value: V) {
        entries.remove(key)
        entries[key] = value
        while (entries.size > max) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
    }

    fun clear() = entries.clear()
}

/**
 * Dub subjects worth scanning for subtitles, best first: subtitles/English/
 * Indonesian dubs are the ones that usually carry caption tracks.
 */
fun selectDubTargets(
    dubs: List<MovieBoxDub>,
    activeSubjectId: String,
    max: Int = 4,
): List<MovieBoxDub> = dubs.asSequence()
    .filter { it.subjectId.isNotBlank() && it.subjectId != activeSubjectId }
    .distinctBy { it.subjectId }
    .sortedByDescending { dub -> listOf("sub", "eng", "indo").count { dub.lanName.contains(it, true) } }
    .take(max.coerceAtLeast(0))
    .toList()
