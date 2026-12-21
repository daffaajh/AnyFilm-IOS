package com.anyfilm.app.data.provider

import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.Provider
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

@Serializable
data class MovieBoxPage(
    val code: Int = -1,
    val message: String? = null,
    val data: MovieBoxData? = null,
)

@Serializable
data class MovieBoxData(
    // Items come in two shapes: trending wraps the subject ({"subject": {...}}),
    // search returns the subject fields flat. Keep raw elements and normalize.
    val items: List<JsonElement> = emptyList(),
)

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

fun parseMovieBoxPage(raw: String): List<Movie> = try {
    val page = json.decodeFromString<MovieBoxPage>(raw)
    page.data?.items?.mapNotNull { parseMovieBoxSubject(it)?.toMovie() } ?: emptyList()
} catch (_: Exception) {
    emptyList()
}

/** One row of the MovieBox home feed (`home/v2/get-list`). */
data class MovieBoxSection(
    val title: String,
    val movies: List<Movie>,
)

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
    val displayResolutions: String = "",
)

@Serializable
data class PlayStream(
    val format: String = "",
    val url: String = "",
    val resolutions: String = "",
    val size: String = "",
    val duration: Int = 0,
    val codecName: String = "",
    @SerialName("id") val id: String = "",
    @SerialName("streamId") val streamId: String = "",
) {
    val streamKey: String get() = id.ifEmpty { streamId }
    val label: String
        get() = resolutions
            .split(',')
            .mapNotNull { it.trim().trimEnd('p', 'P').toIntOrNull() }
            .maxOrNull()
            ?.let { "${it}p" }
            ?: format.ifBlank { "Auto" }
}

fun parsePlayInfo(raw: String): PlayInfoData? = try {
    json.decodeFromString<PlayInfoResponse>(raw).data
} catch (_: Exception) {
    null
}

fun parsePlayStreams(raw: String): List<PlayStream> = parsePlayInfo(raw)?.let { data ->
    data.streams.ifEmpty { data.streamList }
} ?: emptyList()

fun parsePlaySubtitles(raw: String): List<MovieBoxSubtitle> = parsePlayInfo(raw)?.subTitleList ?: emptyList()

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
    val dubs: List<MovieBoxDub> = emptyList(),
    val resources: List<MovieBoxResource> = emptyList(),
    val subtitles: List<MovieBoxSubtitle> = emptyList(),
)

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

    val resources = data.items("resourceDetectors").mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj.text("resourceId") ?: return@mapNotNull null
        MovieBoxResource(
            resourceId = id,
            name = obj.text("name") ?: obj.text("uploadBy") ?: "Resource",
            totalEpisode = obj.number("totalEpisode") ?: 0,
        )
    }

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
        dubs = dubs,
        resources = resources,
        subtitles = dedupeSubtitles(subtitles),
    )
}

/** Parses caption payloads from get-ext-captions / get-stream-captions / web caption. */
fun parseCaptions(raw: String): List<MovieBoxSubtitle> = try {
    val root = json.parseToJsonElement(raw) as? JsonObject ?: return emptyList()
    val data = root.obj("data") ?: root
    val array = data.firstItems("extCaptions", "captions", "subTitleList", "list")
    val captions = array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val url = (obj.text("url") ?: obj.text("src"))?.trim() ?: return@mapNotNull null
        if (!url.startsWith("http")) return@mapNotNull null
        MovieBoxSubtitle(
            lan = obj.text("lan") ?: obj.text("lang") ?: obj.text("language") ?: "",
            lanName = obj.text("lanName") ?: obj.text("label") ?: obj.text("name") ?: "",
            url = url,
        )
    }
    dedupeSubtitles(captions)
} catch (_: Exception) {
    emptyList()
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
