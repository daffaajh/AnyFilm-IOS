package com.anyfilm.app.data.provider

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/** Live check of the public web playback contract (guest bearer → play → caption). */
class MovieBoxWebTest {
    @Test
    fun webContractResolvesPlayback() = runBlocking {
        val mobile = MovieBoxClient(region = "ID")
        val web = MovieBoxWebClient()
        var withStreams = 0

        for ((keyword, se, ep) in listOf(Triple("weak hero", 1, 1), Triple("matrix", 0, 0))) {
            val item = mobile.searchMovies(keyword).firstOrNull() ?: continue
            val extras = mobile.detailExtras(item.id)
            val play = web.resolvePlay(item.id, item.title, extras.detailUrl, se = se, ep = ep)
            println(
                "WEB ${item.title}: detailUrl=${extras.detailUrl} streams=${play?.streams?.map { it.resolution }} " +
                    "captions=${play?.captions?.map { it.label }}",
            )
            if (!play?.streams.isNullOrEmpty()) withStreams++
            play?.streams?.forEach { stream ->
                assertTrue(stream.url.startsWith("https://"), "web stream must be https")
            }
        }
        assertTrue(withStreams > 0, "expected at least one title with web streams")
    }
}
