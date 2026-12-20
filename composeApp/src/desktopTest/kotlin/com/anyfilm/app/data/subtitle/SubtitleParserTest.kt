package com.anyfilm.app.data.subtitle

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubtitleParserTest {
    @Test
    fun parsesSrt() {
        val srt = """
            1
            00:00:01,500 --> 00:00:04,000
            Hello world

            2
            00:00:05,250 --> 00:00:07,000
            <i>Second</i> line
            with a break
        """.trimIndent()

        val cues = parseSubtitleCues(srt)
        assertEquals(2, cues.size)
        assertEquals(1500, cues[0].startMs)
        assertEquals(4000, cues[0].endMs)
        assertEquals("Hello world", cues[0].text)
        assertEquals(5250, cues[1].startMs)
        assertEquals("Second line\nwith a break", cues[1].text)
    }

    @Test
    fun parsesVttWithHeaderAndSettings() {
        val vtt = """
            WEBVTT

            NOTE this is a comment

            00:01.000 --> 00:03.000 align:start position:0%
            First cue

            00:00:04.000 --> 00:00:06.500
            Second cue
        """.trimIndent()

        val cues = parseSubtitleCues(vtt)
        assertEquals(2, cues.size)
        assertEquals(1000, cues[0].startMs)
        assertEquals(3000, cues[0].endMs)
        assertEquals(4000, cues[1].startMs)
        assertEquals(6500, cues[1].endMs)
    }

    @Test
    fun cueAtFindsTheActiveCue() {
        val cues = listOf(
            SubtitleCue(1000, 2000, "one"),
            SubtitleCue(2000, 3000, "two"),
        )
        assertEquals("one", cues.cueAt(1500)?.text)
        assertEquals("two", cues.cueAt(2500)?.text)
        assertNull(cues.cueAt(900))
        assertNull(cues.cueAt(3000))
    }
}
