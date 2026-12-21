package com.anyfilm.app.data.provider

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/** Live check that the tab-operating home feed parses into rows. */
class MovieBoxHomeTest {
    @Test
    fun homeFeedHasSections() = runBlocking {
        val client = MovieBoxClient(region = "ID")
        val sections = client.homeSections(2)
        println("HOME sections=${sections.map { it.title to it.movies.size }}")
        assertTrue(sections.isNotEmpty(), "expected home rows")
        assertTrue(sections.all { it.movies.isNotEmpty() }, "rows should have movies")

        val series = client.homeSections(5)
        println("HOME series=${series.map { it.title to it.movies.size }}")
        assertTrue(series.isNotEmpty(), "expected series rows")
    }
}
