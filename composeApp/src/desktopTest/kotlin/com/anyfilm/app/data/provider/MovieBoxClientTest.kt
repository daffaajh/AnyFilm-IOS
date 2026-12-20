package com.anyfilm.app.data.provider

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

class MovieBoxClientTest {
    @Test
    fun trendingRespondsWithOk() = runBlocking {
        val client = MovieBoxClient(region = "ID")
        val body = client.trending()
        println("MovieBox trending response: ${body.take(600)}")
        assertTrue("\"code\":0" in body.replace(" ", ""), "expected code 0, got: ${body.take(300)}")
    }

    @Test
    fun trendingParsesIntoMovies() = runBlocking {
        val client = MovieBoxClient(region = "ID")
        val movies = client.trendingMovies()
        println("MovieBox parsed ${movies.size} titles: ${movies.take(3)}")
        assertTrue(movies.isNotEmpty(), "expected parsed titles")
    }

    @Test
    fun searchReturnsResults() = runBlocking {
        val client = MovieBoxClient(region = "ID")
        val raw = client.search("jujutsu")
        println("MovieBox search raw: ${raw.take(800)}")
        val movies = parseMovieBoxPage(raw)
        println("MovieBox search parsed ${movies.size} titles: ${movies.take(3)}")
        assertTrue(movies.isNotEmpty(), "expected search results")
    }

    @Test
    fun detailAndPlayInfoRespond() = runBlocking {
        val client = MovieBoxClient(region = "ID")
        val movie = client.searchMovies("jujutsu").first()
        val detail = client.detail(movie.id)
        println("MovieBox DETAIL for ${movie.title}: ${detail.take(800)}")
        assertTrue(movie.id in detail, "detail should mention the subject id")
        val resourceId = Regex("\"resourceId\"\\s*:\\s*\"?(-?\\d+)").find(detail)?.groupValues?.get(1)
        println("MovieBox resourceId=$resourceId")
        if (resourceId != null) {
            val streams = client.playStreams(movie.id, resourceId)
            println("MovieBox streams=${streams.map { it.format + " " + it.resolutions + " " + it.url }}")
            assertTrue(streams.isNotEmpty(), "expected at least one stream")
        }
    }

    @Test
    fun movieSubtitlesAndDubs() = runBlocking {
        val client = MovieBoxClient(region = "ID")
        val results = client.searchMovies("matrix")
        println("MOVIE search 'matrix' -> ${results.map { it.title }.take(5)}")
        assertTrue(results.isNotEmpty(), "expected search results for matrix")

        var tested = 0
        var mirrorFound = 0
        for (movie in results.take(8)) {
            val detail = client.detail(movie.id)
            val resourceId = Regex("\"resourceId\"\\s*:\\s*\"?(-?\\d+)").find(detail)?.groupValues?.get(1) ?: continue
            tested++
            val dubs = Regex("\"dubs\"\\s*:\\s*\\[[^\\]]*]").find(detail)?.value
            val subtitles = Regex("\"subtitles\"\\s*:\\s*\"[^\"]*\"").find(detail)?.value
            val extCaptions = Regex("\"extCaptions\"\\s*:\\s*\\[[^\\]]*]").find(detail)?.value
            println("MOVIE ${movie.title} (id=${movie.id})")
            println("DUBBING  $dubs")
            println("SUBTITLE $subtitles")
            println("EXT-CAPTIONS ${extCaptions?.take(300)}")
            val rawPlay = client.playInfo(movie.id, resourceId, quality = "1080p")
            println("PLAY RAW: ${rawPlay.take(900)}")
            val streams = parsePlayStreams(rawPlay)
            streams.forEach {
                println("STREAM ${it.format} ${it.resolutions} codec=${it.codecName} dur=${it.duration} url=${it.url}")
            }
            if (streams.isEmpty()) {
                val mirrors = client.resourceMirrors(movie.id)
                if (mirrors.isEmpty()) println("RESOURCE RAW: ${client.lastResourceRaw.take(700)}")
                mirrors.take(3).forEach {
                    println("MIRROR url=${it.playUrl}")
                }
                if (mirrors.isNotEmpty()) mirrorFound++
            }
            if (tested >= 2) break
        }
        assertTrue(tested > 0, "expected at least one item with resources")
        assertTrue(mirrorFound > 0, "expected the resource/v2 fallback to yield at least one mirror")
    }
}
