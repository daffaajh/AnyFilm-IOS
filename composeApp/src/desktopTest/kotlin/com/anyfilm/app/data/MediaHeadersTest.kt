package com.anyfilm.app.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MediaHeadersTest {
    @Test
    fun splitsRefererOriginAndCookie() {
        val headers = mediaHeaders(
            "Referer=https://movieboxhd.net/;Origin=https://movieboxhd.net;Edge-Cache-Cookie=abc=1",
        )
        assertEquals("https://movieboxhd.net/", headers["Referer"])
        assertEquals("https://movieboxhd.net", headers["Origin"])
        assertEquals("Edge-Cache-Cookie=abc=1", headers["Cookie"])
        assertTrue(headers["User-Agent"]!!.isNotBlank())
    }

    @Test
    fun blankCookieOnlySetsUserAgent() {
        val headers = mediaHeaders("")
        assertEquals(setOf("User-Agent"), headers.keys)
    }

    @Test
    fun hakunaymatataEdgeDoesNotReceiveBrowserRefererOrOrigin() {
        val cookie = "Referer=https://movieboxhd.net/;Origin=https://movieboxhd.net;X-Edge=1"
        for (url in listOf(
            "https://bcdnt.hakunaymatata.com/bt/clip.mp4?sign=a&t=b",
            "https://bcdn6.hakunaymatata.com/resource/h265/clip.mp4",
        )) {
            val headers = mediaHeaders(cookie, url)
            assertEquals(null, headers["Referer"], "Referer must be dropped for $url")
            assertEquals(null, headers["Origin"], "Origin must be dropped for $url")
            assertEquals("X-Edge=1", headers["Cookie"])
            assertTrue(headers["User-Agent"]!!.isNotBlank())
        }
        // The web CDN still gets the browser headers it requires.
        val web = mediaHeaders(cookie, "https://macdn.aoneroom.com/hls/master.m3u8")
        assertEquals("https://movieboxhd.net/", web["Referer"])
        assertEquals("https://movieboxhd.net", web["Origin"])
    }
}
