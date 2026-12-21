package com.anyfilm.app.ui.screens

import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.Provider
import kotlin.test.Test
import kotlin.test.assertEquals

class SearchRankingTest {
    @Test
    fun ranksExactMatchesFirstAndDedupes() {
        val items = listOf(
            Movie("1", "The Matrix Reloaded", "2003", "", Provider.MovieBox),
            Movie("2", "Matrix", "1999", "", Provider.MovieBox),
            Movie("3", "The Matrix", "1999", "", Provider.MovieBox),
            Movie("2", "Matrix", "1999", "", Provider.MovieBox),
        )

        val ranked = rankSearchResults("matrix", items)

        assertEquals(3, ranked.size, "duplicate provider+id should collapse")
        assertEquals("Matrix", ranked.first().title, "exact title match goes first")
        assertEquals("The Matrix", ranked[1].title, "prefix/contains before the rest")
    }

    @Test
    fun keepsProviderEntriesDistinct() {
        val items = listOf(
            Movie("same", "Same Title", null, "", Provider.Archive),
            Movie("same", "Same Title", null, "", Provider.MovieBox),
        )
        assertEquals(2, rankSearchResults("same", items).size)
    }
}
