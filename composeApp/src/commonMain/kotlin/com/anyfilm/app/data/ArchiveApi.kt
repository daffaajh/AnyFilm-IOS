package com.anyfilm.app.data

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

data class Movie(
    val id: String,
    val title: String,
    val year: String?,
    val posterUrl: String,
    val provider: Provider = Provider.Archive,
)

enum class Provider { Archive, MovieBox }

data class MovieDetail(
    val movie: Movie,
    val description: String,
    val streamUrl: String?,
    val sizeHint: String?,
)

@Serializable
private data class SearchResponse(val response: SearchResult = SearchResult())

@Serializable
private data class SearchResult(val docs: List<SearchDoc> = emptyList())

@Serializable
private data class SearchDoc(
    val identifier: String = "",
    val title: String? = null,
    val year: String? = null,
    val description: JsonElement? = null,
)

@Serializable
private data class MetadataResponse(
    val metadata: ArchiveMetadata? = null,
    val files: List<ArchiveFile> = emptyList(),
)

@Serializable
private data class ArchiveMetadata(
    val identifier: String? = null,
    val title: String? = null,
    val year: String? = null,
    val description: JsonElement? = null,
)

@Serializable
private data class ArchiveFile(
    val name: String = "",
    val format: String? = null,
    val size: String? = null,
)

private fun JsonElement?.asText(): String? = when (this) {
    is JsonPrimitive -> content
    is JsonArray -> joinToString(" ") { (it as? JsonPrimitive)?.content ?: "" }.trim().ifBlank { null }
    else -> null
}

object ArchiveApi {    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client = HttpClient {
        install(HttpTimeout) {
            requestTimeoutMillis = 20_000
            connectTimeoutMillis = 15_000
        }
    }

    private suspend fun searchRaw(query: String, rows: Int): List<SearchDoc> {
        val text = client.get("https://archive.org/advancedsearch.php") {
            parameter("q", "$query AND mediatype:movies")
            parameter("fl[]", "identifier")
            parameter("fl[]", "title")
            parameter("fl[]", "year")
            parameter("fl[]", "description")
            parameter("rows", rows)
            parameter("page", 1)
            parameter("output", "json")
        }.bodyAsText()
        return json.decodeFromString<SearchResponse>(text).response.docs
    }

    private fun SearchDoc.toMovie() = Movie(
        id = identifier,
        title = title ?: identifier,
        year = year,
        posterUrl = "https://archive.org/services/img/$identifier",
    )

    suspend fun home(): List<Movie> =
        searchRaw("collection:feature_films", 30).map { it.toMovie() }

    suspend fun search(query: String): List<Movie> =
        searchRaw(query, 30).map { it.toMovie() }

    suspend fun detail(identifier: String): MovieDetail {
        val text = client.get("https://archive.org/metadata/$identifier").bodyAsText()
        val response = json.decodeFromString<MetadataResponse>(text)
        val meta = response.metadata
        val movie = Movie(
            id = identifier,
            title = meta?.title ?: identifier,
            year = meta?.year,
            posterUrl = "https://archive.org/services/img/$identifier",
        )
        val mp4 = response.files
            .filter { it.name.endsWith(".mp4", ignoreCase = true) }
            .sortedBy { if (it.format?.contains("h.264", ignoreCase = true) == true) 0 else 1 }
            .firstOrNull()
        val streamUrl = mp4?.let {
            "https://archive.org/download/$identifier/${it.name.encodeURLPathPart()}"
        }
        return MovieDetail(
            movie = movie,
            description = meta?.description.asText() ?: "",
            streamUrl = streamUrl,
            sizeHint = mp4?.size,
        )
    }

    suspend fun imageBytes(url: String): ByteArray = client.get(url).bodyAsBytes()
}

val TrendingTopics: List<String> = listOf("Dune", "Jujutsu Kaisen", "Castle", "AniFam", "Football")
