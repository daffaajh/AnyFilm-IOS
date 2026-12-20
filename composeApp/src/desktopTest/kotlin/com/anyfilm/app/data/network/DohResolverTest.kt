package com.anyfilm.app.data.network

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

class DohResolverTest {
    @Test
    fun resolvesHostThroughDoh() = runBlocking {
        val ip = DohResolver.resolve("archive.org", DohProvider.Cloudflare)
        println("archive.org via DoH -> $ip")
        assertTrue(ip != null, "expected an IPv4 answer over DoH")
    }

    @Test
    fun resolvesThroughGoogle() = runBlocking {
        val ip = DohResolver.resolve("github.com", DohProvider.Google)
        println("github.com via Google DoH -> $ip")
        assertTrue(ip != null, "expected an IPv4 answer over Google DoH")
    }

    @Test
    fun offProviderReturnsNull() = runBlocking {
        assertTrue(DohResolver.resolve("archive.org", DohProvider.Off) == null)
    }
}
