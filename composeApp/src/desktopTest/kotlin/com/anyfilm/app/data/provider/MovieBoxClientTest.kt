package com.anyfilm.app.data.provider

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

class MovieBoxClientTest {
    @Test
    fun trendingResponds() = runBlocking {
        val client = MovieBoxClient(region = "ID")
        val body = client.trending()
        println("MovieBox trending response: ${body.take(600)}")
        println("MovieBox debug:\n${client.lastDebug}")
        assertTrue(body.isNotBlank())
    }
}
