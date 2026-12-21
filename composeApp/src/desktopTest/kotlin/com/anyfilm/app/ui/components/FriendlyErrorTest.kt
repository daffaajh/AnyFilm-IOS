package com.anyfilm.app.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals

class FriendlyErrorTest {
    @Test
    fun mapsProxyConnectionFailures() {
        val raw = "Exception in Http request: Error Domain=kCFErrorDomainCFNetwork Code=310 \"(null)\""
        assertEquals(
            "Koneksi ke server gagal. Periksa jaringan lalu coba lagi.",
            friendlyErrorMessage(raw),
        )
    }

    @Test
    fun keepsUnknownMessages() {
        assertEquals("boom", friendlyErrorMessage("boom"))
    }
}
