package com.anyfilm.app.data.provider

import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.Provider
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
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

private val json = Json { ignoreUnknownKeys = true }

private fun JsonElement?.imageUrl(): String? {
    val raw = when (this) {
        is JsonPrimitive -> content
        is JsonObject -> (this["url"] ?: this["webpUrl"] ?: this["thumbUrl"])
            ?.let { (it as? JsonPrimitive)?.content }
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
        is JsonObject -> listOf("items", "list", "subjects")
            .mapNotNull { key -> data[key] as? JsonArray }
            .flatten()
        else -> emptyList()
    }
    return elements.mapNotNull { parseMovieBoxSubject(it)?.toMovie() }
}

/** One row of the MovieBox home feed (`tab-operating`). */
data class MovieBoxSection(
    val title: String,
    val movies: List<Movie>,
)

/** One season of a series with its episode count (`season-info/v2`). */
data class MovieBoxSeason(
    val se: Int,
    val maxEp: Int,
)

fun parseSeasons(raw: String): List<MovieBoxSeason> {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
    val data = root["data"] as? JsonObject ?: root
    val seasons = data["seasons"] as? JsonArray ?: return emptyList()
    return seasons.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val se = obj.number("se") ?: return@mapNotNull null
        val maxEp = obj.number("maxEp") ?: 0
        if (se <= 0 || maxEp <= 0) null else MovieBoxSeason(se, maxEp)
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
    val data = root["data"] as? JsonObject ?: root
    val rows = data["items"] as? JsonArray ?: data["sections"] as? JsonArray ?: return emptyList()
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
    val subTitleList: List<MovieBoxSubtitle> = emptyList(),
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

@Serializable
data class PlayStream(
    val format: String = "",
    val url: String = "",
    val resolutions: String = "",
    val size: String = "",
    val duration: Int = 0,
    val codecName: String = "",
    val signCookie: String = "",
    @SerialName("id") val id: String = "",
    @SerialName("streamId") val streamId: String = "",
    @Serializable(with = FlexibleStringSerializer::class) val quality: String = "",
    @SerialName("resolution") @Serializable(with = FlexibleStringSerializer::class) val resolutionField: String = "",
    @Serializable(with = FlexibleStringSerializer::class) val height: String = "",
) {
    val streamKey: String get() = id.ifEmpty { streamId }

    /**
     * Best known height: the `resolutions` list first, then the single
     * `resolution`/`quality`/`height` fields, then a `/NNNp/` URL segment.
     */
    val resolution: Int
        get() = resolutions.resolutionListOrNull()
            ?: resolutionField.resolutionListOrNull()
            ?: quality.resolutionOrNull()
            ?: height.resolutionOrNull()
            ?: URL_RESOLUTION.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..4320 }
            ?: 0

    val label: String
        get() = when {
            format.equals("Auto", ignoreCase = true) -> "Auto"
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

private val URL_RESOLUTION = Regex("""/(\d{3,4})p/""", RegexOption.IGNORE_CASE)

private fun String.resolutionOrNull(): Int? {
    val text = trim().trimEnd('p', 'P')
    val value = text.toIntOrNull() ?: text.toDoubleOrNull()?.toInt()
    return value?.takeIf { it in 1..4320 }
}

private fun String.resolutionListOrNull(): Int? =
    split(',').mapNotNull { it.resolutionOrNull() }.maxOrNull()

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

/**
 * AVPlayer cannot play DASH manifests and the provider sometimes returns them,
 * which shows as a black player with a ticking clock. Placeholder/anti-piracy
 * URLs are equally useless.
 */
fun PlayStream.isPlayable(): Boolean {
    val u = url.trim().lowercase()
    if (!u.startsWith("http")) return false
    if (!isSupportedCodec) return false
    if (format.equals("DASH", ignoreCase = true) || u.contains(".mpd")) return false
    return !isPlaceholderMediaUrl(u)
}

/**
 * Keeps only streams AVPlayer can play, best quality first. Adaptive HLS is
 * collapsed into a single "Auto" entry that points at the master playlist.
 */
fun List<PlayStream>.playableStreams(): List<PlayStream> {
    val playable = filter { it.isPlayable() }
    val adaptiveMaster = playable
        .filter { it.isAdaptive }
        .sortedWith(
            compareByDescending<PlayStream> { it.url.contains("master", ignoreCase = true) }
                .thenByDescending { it.format.equals("HLS", ignoreCase = true) }
                .thenBy { URL_RESOLUTION.containsMatchIn(it.url) },
        )
        .firstOrNull()
    if (adaptiveMaster != null) return listOf(adaptiveMaster.copy(format = "Auto"))

    return playable
        .sortedWith(
            // H.264 first: HEVC failures show up as audio-only playback.
            compareByDescending<PlayStream> { if (it.isH264) 1 else 0 }
                .thenByDescending { it.resolution },
        )
        // Unknown-resolution streams are distinct URLs, not one shared "0p" bucket.
        .distinctBy { if (it.resolution > 0) "r${it.resolution}" else it.url }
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

fun parsePlayInfo(raw: String): PlayInfoData? = try {
    json.decodeFromString<PlayInfoResponse>(raw).data
} catch (_: Exception) {
    null
}

fun parsePlayStreams(raw: String): List<PlayStream> = parsePlayInfo(raw)?.let { data ->
    data.streams.ifEmpty { data.streamList }
} ?: emptyList()

fun parsePlaySubtitles(raw: String): List<MovieBoxSubtitle> {
    val info = parsePlayInfo(raw) ?: return emptyList()
    return info.subTitleList + info.subtitles.subtitleEntries()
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
) {
    /** subjectType 2 is a series; everything else is treated as a film. */
    val isTvShow: Boolean get() = subjectType == 2
}

private fun JsonObject.text(key: String): String? {
    val value = this[key] as? JsonPrimitive ?: return null
    if (value.isString) return value.content.takeIf { it.isNotBlank() && it != "null" }
    return value.content.takeIf { it.isNotBlank() && it != "null" }
}

private fun JsonObject.number(key: String): Int? =
    text(key)?.toDoubleOrNull()?.toInt()

private fun JsonObject.flag(key: String): Boolean =
    text(key)?.equals("true", ignoreCase = true) == true || text(key) == "1"

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.items(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())

private fun JsonObject.firstItems(vararg keys: String): JsonArray {
    for (key in keys) {
        val value = this[key] as? JsonArray
        if (value != null && value.isNotEmpty()) return value
    }
    return JsonArray(emptyList())
}

fun parseDetailExtras(raw: String, fallbackSubjectId: String = ""): MovieBoxDetailExtras {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return MovieBoxDetailExtras(fallbackSubjectId)
    val data = root.obj("data") ?: root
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
    )
}

/** Parses caption payloads from get-ext-captions / get-stream-captions / web caption. */
fun parseCaptions(raw: String): List<MovieBoxSubtitle> = try {
    val root = json.parseToJsonElement(raw) as? JsonObject ?: return emptyList()
    val data = root.obj("data") ?: root
    dedupeSubtitles(data.firstItems("extCaptions", "captions", "subTitleList", "list").subtitleEntries())
} catch (_: Exception) {
    emptyList()
}

/** Normalizes caption arrays; non-object entries and relative URLs are dropped. */
private fun JsonElement?.subtitleEntries(): List<MovieBoxSubtitle> {
    val array = when (this) {
        is JsonArray -> this
        is JsonObject -> (this["list"] ?: this["items"] ?: this["subTitleList"]) as? JsonArray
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
) {
    val playUrl: String get() = resourceLink.ifEmpty { downloadUrl }.ifEmpty { url }
}

fun parseResourceMirrors(raw: String): List<ResourceItem> = try {
    json.decodeFromString<ResourceResponse>(raw).data?.list?.filter { it.playUrl.isNotEmpty() } ?: emptyList()
} catch (_: Exception) {
    emptyList()
}
