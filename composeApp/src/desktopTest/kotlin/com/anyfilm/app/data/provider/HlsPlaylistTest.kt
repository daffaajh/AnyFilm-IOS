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
}
