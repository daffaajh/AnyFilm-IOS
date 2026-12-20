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
}
