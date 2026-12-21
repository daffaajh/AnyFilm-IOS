package com.anyfilm.app.data.provider

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Live network test against anifam.net (no mocks).
 * Flow: home -> search "one piece" -> detail/episodes -> play first episode (sub).
 */
class AniFamClientTest {
    @Test
    fun homeSearchDetailEpisodesAndPlay() = runBlocking {
        val client = AniFamClient()

        val sections = client.homeSections()
        println("AniFam HOME sections=${sections.map { it.title to it.movies.size }}")
        assertTrue(sections.isNotEmpty(), "expected home sections")

        val results = client.search("one piece")
        println("AniFam SEARCH 'one piece' -> ${results.take(5).map { it.title }}")
        assertTrue(results.isNotEmpty(), "expected search results")

        val suggestions = client.searchSuggest("one")
        println("AniFam SUGGEST 'one' -> ${suggestions.take(5).map { it.title }}")
        assertTrue(suggestions.isNotEmpty(), "expected search suggestions")
        assertTrue(suggestions.all { it.posterUrl.isNotBlank() }, "suggestions must carry a poster")

        val first = results.first()
        val animeId = first.id.toInt()

        val detail = client.detail(animeId)
        println(
            "AniFam DETAIL id=$animeId title=${detail?.title} type=${detail?.type} " +
                "status=${detail?.status} score=${detail?.score} genres=${detail?.genres} " +
                "poster=${detail?.posterUrl}",
        )
        assertNotNull(detail, "expected detail for anime $animeId")

        val episodes = client.episodes(animeId)
        println("AniFam EPISODES count=${episodes.size} first=${episodes.firstOrNull()}")
        assertTrue(episodes.isNotEmpty(), "expected episodes for anime $animeId")

        val episode = episodes.first()
        val play = client.play(episode.id, track = "sub")
        println(
            "AniFam PLAY episode=${episode.id} track=${play?.track} tracks=${play?.tracks} " +
                "sources=${play?.sources?.map { it.serverId to it.url }}",
        )
        assertNotNull(play, "expected play response for episode ${episode.id}")

        val source = play.sources.firstOrNull()
        assertNotNull(source, "expected at least one source with a URL")
        assertTrue(source.url.startsWith("https"), "expected https source URL, got: ${source.url}")
        println("AniFam SOURCE url=${source.url}")
        println(
            "AniFam SOURCE headers=${source.headers} qualities=${source.qualities} " +
                "subtitles=${source.subtitles.take(2)} skipIntro=${source.skipIntro}",
        )

        // Resolve is informative here: the first source may have no server id.
        val serverId = source.serverId ?: play.sources.firstNotNullOfOrNull { it.serverId }
        if (serverId != null) {
            val resolved = runCatching { client.resolve(episode.id, serverId, track = "sub") }.getOrNull()
            println(
                "AniFam RESOLVE server=$serverId url=${resolved?.url} " +
                    "headers=${resolved?.headers} qualities=${resolved?.qualities}",
            )
        }
    }
}
