package com.anyfilm.app.data.provider

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/** Live checks for the detail extras / dub / caption plumbing. */
class MovieBoxCaptionsTest {
    @Test
    fun detailExtrasExposeDubsResourcesAndStreams() = runBlocking {
        val client = MovieBoxClient(region = "ID")
        val results = client.searchMovies("jujutsu")
        println("CAPTIONS search -> ${results.map { it.title }.take(5)}")
        assertTrue(results.isNotEmpty(), "expected search results")

        var withResource = 0
        var withDubs = 0
        var withStream = 0
        for (movie in results.take(6)) {
            val extras = client.detailExtras(movie.id)
            println("CAPTIONS ${movie.title}: rid=${extras.resourceId} dubs=${extras.dubs.map { it.lanName }}")
            val rid = extras.resourceId ?: continue
            withResource++
            if (extras.dubs.isNotEmpty()) withDubs++
            val raw = client.playInfo(movie.id, rid)
            val streams = parsePlayStreams(raw)
            println("CAPTIONS   streams=${streams.map { it.label to it.streamKey }}")
            if (streams.isNotEmpty()) withStream++
            val subs = client.subtitleTracks(movie.id, rid, streams.firstOrNull()?.streamKey, raw)
            println("CAPTIONS   subtitles=${subs.map { it.label }}")
            assertTrue(subs.all { it.url.startsWith("http") }, "subtitle urls must be absolute")
        }
        assertTrue(withResource > 0, "expected at least one detail with a resource id")
        assertTrue(withDubs > 0, "expected at least one detail with dubs")
        assertTrue(withStream > 0, "expected at least one playable stream")
    }
}
