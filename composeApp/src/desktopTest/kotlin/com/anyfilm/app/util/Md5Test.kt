package com.anyfilm.app.util

import kotlin.test.Test
import kotlin.test.assertEquals

class Md5Test {
    @Test
    fun md5Rfc1321Vectors() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", md5Hex(""))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", md5Hex("abc"))
        assertEquals("9e107d9d372bb6826bd81d3542a419d6", md5Hex("The quick brown fox jumps over the lazy dog"))
    }

    @Test
    fun hmacMd5Rfc2202Vectors() {
        assertEquals("9294727a3638bb1c13f48ef8158bfc9d", hmacMd5Hex("\u000b\u000b\u000b\u000b\u000b\u000b\u000b\u000b\u000b\u000b\u000b\u000b\u000b\u000b\u000b\u000b", "Hi There"))
        assertEquals("750c783e6ab0b503eaa86e310a5db738", hmacMd5Hex("Jefe", "what do ya want for nothing?"))
    }
}
