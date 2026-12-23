package com.anyfilm.app.data.provider

import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.network.createHttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val ANIFAM_BASE_URL = "https://anifam.net"

/** Anime metadata from `/api/v1/app/anime/{id}`. */
data class AniFamInfo(
    val id: Int,
    val title: String,
    val posterUrl: String,
    val bannerUrl: String,
    val synopsis: String,
    val type: String,
    val status: String,
    val score: Double,
    val duration: String,
    val genres: List<String>,
    val subCount: Int,
    val dubCount: Int,
    /** Related titles; entries carry a [AniFamRelated.relation] label. */
    val related: List<AniFamRelated> = emptyList(),
    /** Algorithmic recommendations; same item shape as related, no relation. */
    val recommended: List<AniFamRelated> = emptyList(),
)

/** One episode row from `/api/v1/app/anime/{id}/episodes`. */
data class AniFamEpisode(
    val id: Int,
    val number: Int,
    val title: String,
    val hasSub: Boolean,
    val hasDub: Boolean,
)

/**
 * One related/recommended anime card from the detail payload. Both lists use
 * the same shape; only related entries carry a `relation` (e.g. "sequel").
 */
data class AniFamRelated(
    val id: Int,
    val title: String,
    val posterUrl: String,
    val type: String = "",
    val relation: String = "",
    val episodeCount: Int = 0,
    val subCount: Int = 0,
    val dubCount: Int = 0,
    val score: Double = 0.0,
) {
    /** Reuses the shared card/navigation model. */
    fun asMovie(): Movie = Movie(
        id = id.toString(),
        title = title,
        year = type.takeIf { it.isNotBlank() },
        posterUrl = posterUrl,
        provider = Provider.AniFam,
    )
}

data class AniFamSubtitle(val label: String, val url: String)

/** One playable server returned by play/resolve. */
data class AniFamSource(
    val serverId: Int?,
    val url: String,
    val headers: Map<String, String>,
    val qualities: List<Int>,
    val subtitles: List<AniFamSubtitle>,
    val skipIntro: Pair<Int, Int>?,
)

/** Result of `/api/v1/app/episodes/{id}/play`. */
data class AniFamPlay(
    val track: String,
    val tracks: List<String>,
    val sources: List<AniFamSource>,
)

/**
 * AniFam (anifam.net) provider, ported from the Android client.
 *
 * The public endpoints answer with slightly different shapes across app
 * versions (flat objects, `data` wrappers, numbers as strings), so every
 * payload is parsed tolerantly straight from [JsonElement] instead of
 * strict `@Serializable` models.
 */
class AniFamClient {
    private val http = createHttpClient()

    // ── Public API ──────────────────────────────────────────────────────

    /** Home feed rows, reusing MovieBox's section type for the shared UI. */
    suspend fun homeSections(): List<MovieBoxSection> {
        val root = getJson("/api/v1/app/home") ?: return emptyList()
        val obj = root.dataObject() ?: return emptyList()
        return HOME_SECTIONS.mapNotNull { (key, title) ->
            val movies = obj.array(key)
                .mapNotNull { (it as? JsonObject)?.toAniFamMovie(requirePoster = true) }
                .distinctBy { it.id }
            if (movies.isEmpty()) null else MovieBoxSection(title, movies)
        }
    }

    suspend fun search(query: String): List<Movie> {
        val root = getJson(
            "/api/v1/app/search",
            mapOf("q" to query, "page" to "1"),
        ) ?: return emptyList()
        return root.itemList()
            .mapNotNull { (it as? JsonObject)?.toAniFamMovie(requirePoster = false) }
            .distinctBy { it.id }
    }

    /**
     * Lightweight title suggestions for the search box. The endpoint answers
     * with a bare array (sometimes wrapped like search), so both shapes are
     * accepted; entries without an id or poster are dropped.
     */
    suspend fun searchSuggest(query: String): List<Movie> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val root = getJson(
            "/api/v1/app/search/suggest",
            mapOf("q" to trimmed),
        ) ?: return emptyList()
        val items = (root as? JsonArray)?.toList() ?: root.itemList()
        return items
            .mapNotNull { (it as? JsonObject)?.toAniFamMovie(requirePoster = true) }
            .distinctBy { it.id }
    }

    suspend fun detail(id: Int): AniFamInfo? {
        val root = getJson("/api/v1/app/anime/$id") ?: return null
        val obj = root.dataObject() ?: return null
        val animeId = obj.intValue("id") ?: id
        val poster = obj.text("poster").absoluteAniFamUrl().orEmpty()
        val genres = obj.array("genres").mapNotNull { element ->
            when (element) {
                is JsonPrimitive -> element.content.takeIf { it.isNotBlank() && it != "null" }
                is JsonObject -> element.text("name") ?: element.text("slug")
                else -> null
            }
        }
        return AniFamInfo(
            id = animeId,
            title = obj.text("title") ?: obj.text("title_jp") ?: "Anime #$animeId",
            posterUrl = poster,
            bannerUrl = obj.text("banner").absoluteAniFamUrl() ?: poster,
            synopsis = obj.text("synopsis") ?: "",
            type = obj.text("type") ?: "",
            status = obj.text("status") ?: "",
            score = obj.doubleValue("score") ?: 0.0,
            duration = obj.text("duration") ?: "",
            genres = genres,
            subCount = obj.intValue("sub") ?: 0,
            dubCount = obj.intValue("dub") ?: 0,
            related = obj.array("related").mapNotNull { (it as? JsonObject)?.toAniFamRelated() },
            recommended = obj.array("recommended").mapNotNull { (it as? JsonObject)?.toAniFamRelated() },
        )
    }

    suspend fun episodes(id: Int): List<AniFamEpisode> {
        val root = getJson("/api/v1/app/anime/$id/episodes") ?: return emptyList()
        return root.itemList().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val episodeId = obj.intValue("id") ?: return@mapNotNull null
            val number = obj.intValue("number") ?: 1
            AniFamEpisode(
                id = episodeId,
                number = number,
                title = obj.text("title") ?: "Episode $number",
                hasSub = obj.flag("has_sub", default = true),
                hasDub = obj.flag("has_dub", default = false),
            )
        }
    }

    /**
     * Play payload for one episode/track. Sources with an empty URL are
     * dropped and the remaining ones keep the server order, so the first
     * entry is the preferred playable source.
     */
    suspend fun play(episodeId: Int, track: String = "sub"): AniFamPlay? {
        val body = buildJsonObject { put("track", track) }
        val root = postJson("/api/v1/app/episodes/$episodeId/play", body) ?: return null
        val obj = root.dataObject() ?: return null
        return AniFamPlay(
            track = obj.text("track") ?: track,
            tracks = obj.array("tracks").mapNotNull { (it as? JsonPrimitive)?.content?.takeIf { value -> value.isNotBlank() } },
            sources = obj.array("sources").mapNotNull { parseSource(it) }.filter { it.url.isNotBlank() },
        )
    }

    /** Resolves one server id into a direct playable source. */
    suspend fun resolve(episodeId: Int, serverId: Int, track: String): AniFamSource? {
        val body = buildJsonObject {
            put("server_id", serverId)
            put("track", track)
        }
        val root = postJson("/api/v1/app/episodes/$episodeId/resolve", body) ?: return null
        return parseSource(root.sourceObject() ?: return null)
    }

    // ── HTTP ───────────────────────────────────────────────────────────

    private suspend fun getJson(path: String, query: Map<String, String> = emptyMap()): JsonElement? {
        val text = try {
            http.get("$ANIFAM_BASE_URL$path") {
                anifamHeaders()
                query.forEach { (key, value) -> parameter(key, value) }
            }.bodyAsText()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            return null
        }
        return parseAniFamJson(text)
    }

    private suspend fun postJson(path: String, body: JsonElement): JsonElement? {
        val text = try {
            http.post("$ANIFAM_BASE_URL$path") {
                anifamHeaders()
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }.bodyAsText()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            return null
        }
        return parseAniFamJson(text)
    }

    private fun HttpRequestBuilder.anifamHeaders() {
        header("accept", "application/json")
        header("x-app-version", "20")
        header("x-app-platform", "android")
        header("user-agent", "okhttp/4.12.0")
    }
}

/** Shared instance so the underlying HTTP client is reused across screens. */
val SharedAniFamClient: AniFamClient by lazy { AniFamClient() }

// ── Home feed sections ─────────────────────────────────────────────────

private val HOME_SECTIONS = listOf(
    "spotlight" to "Spotlight",
    "trending" to "Trending Now",
    "latest" to "Latest Episodes",
    "new_releases" to "New Releases",
    "top_airing" to "Top Airing",
    "most_popular" to "Most Popular",
    "completed" to "Completed",
    "top_movies" to "Top Movies",
)

// ── Tolerant JSON helpers ──────────────────────────────────────────────

private val ANIFAM_JSON = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

private fun parseAniFamJson(raw: String): JsonElement? =
    runCatching { ANIFAM_JSON.parseToJsonElement(raw) }.getOrNull()

/** `{data: {...}}` wrapper or the object itself. */
private fun JsonElement.dataObject(): JsonObject? {
    val obj = this as? JsonObject ?: return null
    return (obj["data"] as? JsonObject) ?: obj
}

/** Finds an item list in the usual `data`/`items`/`results` wrappers. */
private fun JsonElement.itemList(): List<JsonElement> {
    val obj = this as? JsonObject ?: return emptyList()
    (obj["data"] as? JsonArray)?.let { return it }
    (obj["data"] as? JsonObject)?.let { data ->
        for (key in listOf("data", "items", "list", "results", "episodes")) {
            (data[key] as? JsonArray)?.let { return it }
        }
    }
    for (key in listOf("items", "results", "list", "episodes")) {
        (obj[key] as? JsonArray)?.let { return it }
    }
    return emptyList()
}

private fun JsonObject.array(key: String): List<JsonElement> =
    (this[key] as? JsonArray)?.toList() ?: emptyList()

private fun JsonObject.text(key: String): String? {
    val content = (this[key] as? JsonPrimitive)?.content ?: return null
    return content.takeIf { it.isNotBlank() && it != "null" }
}

private fun JsonObject.intValue(key: String): Int? = text(key)?.let { raw ->
    raw.trim().toIntOrNull() ?: raw.trim().toDoubleOrNull()?.toInt()
}

private fun JsonObject.doubleValue(key: String): Double? = text(key)?.trim()?.toDoubleOrNull()

private fun JsonObject.flag(key: String, default: Boolean): Boolean {
    val content = (this[key] as? JsonPrimitive)?.content ?: return default
    return when (content.trim().lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> default
    }
}

private fun JsonObject.stringValues(): Map<String, String> = buildMap {
    for ((key, value) in this@stringValues) {
        val content = (value as? JsonPrimitive)?.content
        if (!content.isNullOrBlank() && content != "null") put(key, content)
    }
}

/** Relative media paths are served from the AniFam host. */
private fun String?.absoluteAniFamUrl(): String? {
    val value = this?.trim().orEmpty()
    if (value.isEmpty() || value == "null") return null
    return when {
        value.startsWith("http://") || value.startsWith("https://") -> value
        value.startsWith("//") -> "https:$value"
        value.startsWith("/") -> ANIFAM_BASE_URL + value
        else -> "$ANIFAM_BASE_URL/$value"
    }
}

// ── Item mappers ──────────────────────────────────────────────────────

private fun JsonObject.toAniFamMovie(requirePoster: Boolean): Movie? {
    val id = intValue("id") ?: return null
    val poster = text("poster").absoluteAniFamUrl().orEmpty()
    if (requirePoster && poster.isEmpty()) return null
    return Movie(
        id = id.toString(),
        title = text("title") ?: text("name") ?: text("title_jp") ?: "Anime #$id",
        year = text("year") ?: text("type"),
        posterUrl = poster,
        provider = Provider.AniFam,
    )
}

/** Related/recommended card; `eps` is sometimes an object, so it degrades to 0. */
private fun JsonObject.toAniFamRelated(): AniFamRelated? {
    val id = intValue("id") ?: return null
    return AniFamRelated(
        id = id,
        title = text("title") ?: text("title_jp") ?: "Anime #$id",
        posterUrl = text("poster").absoluteAniFamUrl().orEmpty(),
        type = text("type") ?: "",
        relation = text("relation") ?: "",
        episodeCount = intValue("eps") ?: 0,
        subCount = intValue("sub") ?: 0,
        dubCount = intValue("dub") ?: 0,
        score = doubleValue("score") ?: 0.0,
    )
}

/** `/resolve` answers with a flat source, sometimes wrapped in `data`. */
private fun JsonElement.sourceObject(): JsonObject? {
    val obj = this as? JsonObject ?: return null
    val data = obj["data"]
    if (data is JsonObject) return data
    if (data is JsonArray) return data.firstOrNull() as? JsonObject
    return (obj["source"] as? JsonObject) ?: obj
}

private fun parseSource(element: JsonElement): AniFamSource? {
    val obj = element as? JsonObject ?: return null
    val qualities = obj.array("qualities").mapNotNull { quality ->
        when (quality) {
            is JsonObject -> quality.intValue("height")
                ?: quality.text("label").resolutionValue()
                ?: quality.text("quality").resolutionValue()
            is JsonPrimitive -> quality.content.resolutionValue()
            else -> null
        }
    }.distinct().sortedDescending()
    val subtitles = obj.array("subtitles").mapNotNull { element ->
        val sub = element as? JsonObject ?: return@mapNotNull null
        val url = sub.text("url") ?: return@mapNotNull null
        AniFamSubtitle(label = sub.text("label") ?: sub.text("lang") ?: "Subtitle", url = url)
    }
    val intro = (obj["skip"] as? JsonObject)?.array("intro")
        ?.mapNotNull { (it as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() }
    return AniFamSource(
        serverId = obj.intValue("server_id"),
        url = obj.text("url") ?: "",
        headers = (obj["media_headers"] as? JsonObject)?.stringValues().orEmpty(),
        qualities = qualities,
        subtitles = subtitles,
        skipIntro = intro
            ?.takeIf { it.size >= 2 }
            ?.let { it[0] to it[1] }
            ?.takeIf { it.second > it.first },
    )
}

private fun String?.resolutionValue(): Int? {
    val text = this?.trim()?.lowercase()?.removeSuffix("p")?.trim().orEmpty()
    if (text.isEmpty()) return null
    val value = text.toIntOrNull() ?: text.toDoubleOrNull()?.toInt()
    return value?.takeIf { it in 1..4320 }
}
