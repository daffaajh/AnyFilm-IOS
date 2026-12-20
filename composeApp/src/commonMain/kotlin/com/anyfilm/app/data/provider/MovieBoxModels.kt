package com.anyfilm.app.data.provider

import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.Provider
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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
    val title: String = "",
    val description: String = "",
    val releaseDate: String = "",
    val genre: String = "",
    val countryName: String? = null,
    @SerialName("imdbRatingValue") val imdbRating: String = "",
    val cover: JsonElement? = null,
)

private val json = Json { ignoreUnknownKeys = true }

private fun JsonElement?.imageUrl(): String? = when (this) {
    is JsonPrimitive -> content.takeIf { it.isNotBlank() }
    is JsonObject -> (this["url"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
    else -> null
}

fun MovieBoxSubject.toMovie(): Movie = Movie(
    id = subjectId,
    title = title.ifBlank { "Untitled" },
    year = releaseDate.take(4).takeIf { it.isNotBlank() },
    posterUrl = cover.imageUrl() ?: "",
    provider = Provider.MovieBox,
)

fun parseMovieBoxPage(raw: String): List<Movie> = try {
    val page = json.decodeFromString<MovieBoxPage>(raw)
    page.data?.items?.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val subjectElement = obj["subject"] ?: obj
        runCatching { json.decodeFromJsonElement<MovieBoxSubject>(subjectElement).toMovie() }
            .getOrNull()
    } ?: emptyList()
} catch (_: Exception) {
    emptyList()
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
)

@Serializable
data class PlayStream(
    val format: String = "",
    val url: String = "",
    val resolutions: String = "",
    val size: String = "",
    val duration: Int = 0,
    val codecName: String = "",
)

fun parsePlayStreams(raw: String): List<PlayStream> = try {
    val data = json.decodeFromString<PlayInfoResponse>(raw).data
    data?.streams?.ifEmpty { data.streamList } ?: emptyList()
} catch (_: Exception) {
    emptyList()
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
