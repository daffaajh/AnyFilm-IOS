package com.anyfilm.app.data.download

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadStoreTest {
    @Test
    fun downloadsAndDeletes() = runBlocking {
        val url =
            "https://archive.org/advancedsearch.php?q=matrix&fl%5B%5D=identifier&rows=1&output=json"
        var lastProgress = 0f
        val entry = DownloadStore.download("test-download", url) { lastProgress = it }
        println("downloaded=$entry progress=$lastProgress")
        assertTrue(entry != null && entry.sizeBytes > 0, "expected a downloaded file")
        assertEquals(1f, lastProgress)
        assertTrue(PlatformFiles.readText(entry.fileName) != null, "file should exist on disk")
        assertTrue(PlatformFiles.readText(entry.fileName + ".part") == null, "no partial file should remain")

        DownloadStore.delete(entry)
        assertTrue(DownloadStore.entries.none { it.fileName == entry.fileName })
        assertTrue(PlatformFiles.readText(entry.fileName) == null, "file should be deleted")
    }

    @Test
    fun hlsPlaylistsAreRejectedWithoutSavingAFile() = runBlocking {
        val entry = DownloadStore.download("hls-test", "https://example.com/master.m3u8")
        assertNull(entry, "HLS must not be stored as a single file")
        assertTrue(
            PlatformFiles.list().none { it.startsWith("hls-test") },
            "no playlist or partial file should be written",
        )
    }

    @Test
    fun fileNamesAreUniquePerSource() {
        val first = downloadFileName("Same Title", "https://example.com/a.mp4", "key-a")
        val second = downloadFileName("Same Title", "https://example.com/b.mp4", "key-b")
        assertNotEquals(first, second)
        assertEquals(first, downloadFileName("Same Title", "https://example.com/a.mp4", "key-a"))
        assertTrue(first.endsWith(".mp4"))
        assertTrue(downloadFileName("../bad:name", "https://example.com/x.mkv").endsWith(".mkv"))
    }

    @Test
    fun pausesAndResumesFromRange() = runBlocking {
        val payload = ByteArray(1024 * 1024) { (it % 251).toByte() }
        val rangeRequests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/media.mp4") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            val start = range?.removePrefix("bytes=")?.substringBefore('-')?.toLongOrNull() ?: 0
            if (range != null) rangeRequests.incrementAndGet()
            val body = payload.copyOfRange(start.toInt(), payload.size)
            exchange.responseHeaders.add("ETag", "\"resume-etag\"")
            exchange.responseHeaders.add("Accept-Ranges", "bytes")
            if (range != null) {
                exchange.responseHeaders.add("Content-Range", "bytes $start-${payload.size - 1}/${payload.size}")
                exchange.sendResponseHeaders(206, body.size.toLong())
            } else {
                exchange.sendResponseHeaders(200, body.size.toLong())
            }
            exchange.responseBody.use { out ->
                var offset = 0
                while (offset < body.size) {
                    val chunk = minOf(16 * 1024, body.size - offset)
                    out.write(body, offset, chunk)
                    out.flush()
                    offset += chunk
                    Thread.sleep(20)
                }
            }
        }
        server.executor = Executors.newCachedThreadPool()
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/media.mp4"
            val job = DownloadStore.start("resume-test", url, key = "resume-test-key")
            withTimeout(20_000) {
                while (job.status != DownloadStatus.Running || job.bytesReceived < 64 * 1024) delay(25)
            }
            DownloadStore.pause(job)
            withTimeout(20_000) {
                while (job.status != DownloadStatus.Paused || job.bytesReceived <= 0) delay(25)
            }
            val pausedAt = job.bytesReceived
            assertTrue(pausedAt < payload.size, "must pause mid-transfer, pausedAt=$pausedAt")

            DownloadStore.resume(job)
            withTimeout(30_000) {
                while (DownloadStore.entries.none { it.fileName == job.fileName }) delay(50)
            }
            assertTrue(rangeRequests.get() >= 1, "resume must use a Range request")
            val file = File(PlatformFiles.documentsDir(), job.fileName)
            assertTrue(file.readBytes().contentEquals(payload), "resumed file must match the source")

            val entry = DownloadStore.entries.first { it.fileName == job.fileName }
            DownloadStore.delete(entry)
        } finally {
            server.stop(0)
        }
    }
}
