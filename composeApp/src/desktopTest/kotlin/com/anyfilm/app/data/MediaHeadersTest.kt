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
}
