package com.anyfilm.app.data.provider

import kotlin.test.Test
import kotlin.test.assertEquals

class HlsPlaylistTest {
    private val master = """
        #EXTM3U
        #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
        360/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720
        https://cdn.example/720/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
        1080/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
        720b/index.m3u8
    """.trimIndent()

    @Test
    fun parsesVariantsHighestFirst() {
        val variants = parseHlsVariants(master, baseUrl = "https://cdn.example/master.m3u8")
        assertEquals(listOf(1080, 720, 360), variants.map { it.height })
        assertEquals("https://cdn.example/1080/index.m3u8", variants[0].url)
        assertEquals("https://cdn.example/720/index.m3u8", variants[1].url)
    }

    @Test
    fun emptyPlaylistHasNoVariants() {
        assertEquals(emptyList(), parseHlsVariants("#EXTM3U\n#EXT-X-TARGETDURATION:6\n"))
    }

    @Test
    fun parsesMediaPlaylist() {
        val media = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-TARGETDURATION:6
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6.0,
            seg0.m4s
            #EXTINF:5.5,
            https://cdn.example/seg1.m4s
            #EXT-X-ENDLIST
        """.trimIndent()

        val parsed = parseHlsMediaPlaylist(media, baseUrl = "https://cdn.example/v/index.m3u8")!!
        assertEquals(2, parsed.segments.size)
        assertEquals("https://cdn.example/v/init.mp4", parsed.initUrl)
        assertEquals("https://cdn.example/v/seg0.m4s", parsed.segments[0].url)
        assertEquals(11.5, parsed.totalDurationSec)
        assertEquals(false, parsed.encrypted)
        assertEquals(true, parsed.ended)
    }

    @Test
    fun flagsEncryptedPlaylist() {
        val media = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXTINF:6.0,
            seg0.ts
        """.trimIndent()
        assertEquals(true, parseHlsMediaPlaylist(media)?.encrypted)
    }
}
