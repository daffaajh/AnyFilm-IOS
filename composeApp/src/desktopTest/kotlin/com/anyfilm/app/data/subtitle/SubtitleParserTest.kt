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
    fun parsesAssDialogueLines() {
        val ass = """
            [Script Info]
            ScriptType: v4.00+

            [V4+ Styles]
            Format: Name, Fontname, Fontsize
            Style: Default,Arial,20

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.50,0:00:04.00,Default,,0,0,0,,Hello {\i1}world{\i0}
            Dialogue: 0,0:00:05.25,0:00:07.00,Default,,0,0,0,,Second\Nline, with comma
            Comment: 0,0:00:08.00,0:00:09.00,Default,,0,0,0,,Ignored
        """.trimIndent()

        val cues = parseSubtitleCues(ass)
        assertEquals(2, cues.size)
        assertEquals(SubtitleCue(1500, 4000, "Hello world"), cues[0])
        assertEquals(SubtitleCue(5250, 7000, "Second\nline, with comma"), cues[1])
    }

    @Test
    fun decodesUtf16WithBom() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\nHalo dunia é\n"
        for (littleEndian in listOf(true, false)) {
            val cues = parseSubtitleCues(srt.toUtf16(littleEndian))
            assertEquals(listOf(SubtitleCue(1000, 2000, "Halo dunia é")), cues, "littleEndian=$littleEndian")
        }
    }

    @Test
    fun decodesUtf8WithBom() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\nHalo dunia\n"
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + srt.encodeToByteArray()
        assertEquals(listOf(SubtitleCue(1000, 2000, "Halo dunia")), parseSubtitleCues(bytes))
    }

    @Test
    fun fallsBackToLatin1WhenUtf8IsInvalid() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\nCafé déjà vu\n"
        val latin1 = ByteArray(srt.length) { srt[it].code.toByte() }
        assertEquals(listOf(SubtitleCue(1000, 2000, "Café déjà vu")), parseSubtitleCues(latin1))
    }

    @Test
    fun mergesOverlappingCuesWithSameTextAndSkipsZeroDuration() {
        val srt = """
            1
            00:00:01,000 --> 00:00:03,000
            Same

            2
            00:00:02,500 --> 00:00:05,000
            Same

            3
            00:00:06,000 --> 00:00:06,000
            Zero length

            4
            00:00:07,000 --> 00:00:08,000
            Other
        """.trimIndent()

        assertEquals(
            listOf(
                SubtitleCue(1000, 5000, "Same"),
                SubtitleCue(7000, 8000, "Other"),
            ),
            parseSubtitleCues(srt),
        )
    }

    @Test
    fun keepsOverlappingCuesWithDifferentText() {
        val ass = """
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,0:00:04.00,Default,,0,0,0,,First
            Dialogue: 0,0:00:02.00,0:00:05.00,Default,,0,0,0,,Second
        """.trimIndent()

        val cues = parseSubtitleCues(ass)
        assertEquals(2, cues.size)
        assertEquals("First", cues.cueAt(3000)?.text)
        assertEquals("Second", cues.cueAt(4500)?.text)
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

    /** Encodes as UTF-16 with a BOM, independent of the platform charset. */
    private fun String.toUtf16(littleEndian: Boolean): ByteArray {
        val bytes = mutableListOf<Byte>()
        if (littleEndian) {
            bytes += 0xFF.toByte()
            bytes += 0xFE.toByte()
        } else {
            bytes += 0xFE.toByte()
            bytes += 0xFF.toByte()
        }
        for (char in this) {
            val high = (char.code shr 8).toByte()
            val low = char.code.toByte()
            if (littleEndian) {
                bytes += low
                bytes += high
            } else {
                bytes += high
                bytes += low
            }
        }
        return bytes.toByteArray()
    }
}
