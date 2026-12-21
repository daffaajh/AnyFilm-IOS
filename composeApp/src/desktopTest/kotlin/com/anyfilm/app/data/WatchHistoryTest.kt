package com.anyfilm.app.data

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WatchHistoryTest {
    @AfterTest
    fun cleanUp() {
        WatchHistory.clear()
    }

    @Test
    fun savesResumesAndDropsFinished() {
        WatchHistory.load()
        WatchHistory.clear()
        val entry = WatchEntry(
            key = "42:1:1",
            title = "Test Show",
            subjectId = "42",
            se = 1,
            ep = 1,
            isSeries = true,
            positionMs = 60_000,
            durationMs = 600_000,
            posterUrl = "https://x/p.jpg",
        )

        WatchHistory.save(entry)
        assertEquals(1, WatchHistory.entries.size)
        assertEquals(60_000, WatchHistory.resumeFor("42", 1, 1)?.positionMs)

        // Near the end counts as finished: no resume entry.
        WatchHistory.save(entry.copy(positionMs = 590_000))
        assertNull(WatchHistory.resumeFor("42", 1, 1))

        // Too early to be worth resuming.
        WatchHistory.save(entry.copy(positionMs = 1_000))
        assertNull(WatchHistory.resumeFor("42", 1, 1))
    }
}
