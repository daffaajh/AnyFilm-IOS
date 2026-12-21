package com.anyfilm.app.data.download

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** End-to-end HLS download against a local fake CDN (offline, deterministic). */
class HlsDownloadTest {
    private fun HttpExchange.respond(body: String) {
        println("HLS server <- ${requestURI}")
        val bytes = body.encodeToByteArray()
        sendResponseHeaders(200, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
        close()
    }

    private suspend fun awaitJob(title: String, url: String): DownloadJob {
        val job = DownloadStore.start(title, url)
        var waited = 0
        while ((job.status == DownloadStatus.Queued || job.status == DownloadStatus.Running) && waited < 10_000) {
            delay(50)
            waited += 50
        }
        println("HLS job $title status=${job.status} error=${job.error} file=${job.fileName} bytes=${job.bytesReceived}")
        return job
    }

    @Test
    fun downloadsMasterAndConcatenatesSegments() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/master.m3u8") { exchange ->
            exchange.respond(
                "#EXTM3U\n" +
                    "#EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=640x360\n/v/media.m3u8\n",
            )
        }
        server.createContext("/v/media.m3u8") { exchange ->
            exchange.respond(
                "#EXTM3U\n" +
                    "#EXT-X-MAP:URI=\"init.mp4\"\n" +
                    "#EXTINF:2.0,\nseg0.m4s\n" +
                    "#EXTINF:2.0,\nseg1.m4s\n" +
                    "#EXT-X-ENDLIST\n",
            )
        }
        server.createContext("/v/init.mp4") { it.respond("INIT") }
        server.createContext("/v/seg0.m4s") { it.respond("AAA") }
        server.createContext("/v/seg1.m4s") { it.respond("BBB") }
        server.start()

        try {
            val port = server.address.port
            val direct = DownloadStore.client.get("http://127.0.0.1:$port/master.m3u8").bodyAsText()
            println("HLS direct master=[${direct.take(80)}] port=$port")
            val job = awaitJob("hls-test", "http://127.0.0.1:$port/master.m3u8")
            assertEquals(DownloadStatus.Completed, job.status, "HLS download should complete: ${job.error}")
            assertTrue(job.fileName.endsWith(".mp4"), "fMP4 HLS keeps the .mp4 extension")
            assertEquals("INITAAABBB", PlatformFiles.readText(job.fileName))
            DownloadStore.delete(DownloadStore.entries.first { it.fileName == job.fileName })
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun tsPlaylistUsesTsExtension() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/media.m3u8") { exchange ->
            exchange.respond(
                "#EXTM3U\n#EXTINF:1.5,\nseg0.ts\n#EXTINF:1.5,\nseg1.ts\n#EXT-X-ENDLIST\n",
            )
        }
        server.createContext("/seg0.ts") { it.respond("111") }
        server.createContext("/seg1.ts") { it.respond("222") }
        server.start()

        try {
            val port = server.address.port
            val job = awaitJob("hls-ts", "http://127.0.0.1:$port/media.m3u8")
            assertEquals(DownloadStatus.Completed, job.status, "TS HLS should complete: ${job.error}")
            assertTrue(job.fileName.endsWith(".ts"), "MPEG-TS HLS uses the .ts extension")
            assertEquals("111222", PlatformFiles.readText(job.fileName))
            DownloadStore.delete(DownloadStore.entries.first { it.fileName == job.fileName })
        } finally {
            server.stop(0)
        }
    }
}
