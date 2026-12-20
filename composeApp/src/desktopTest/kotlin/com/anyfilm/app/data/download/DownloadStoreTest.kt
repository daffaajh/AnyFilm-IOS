package com.anyfilm.app.data.download

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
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
        assertTrue(PlatformFiles.readText(entry.fileName) != null, "file should exist on disk")
        assertTrue(PlatformFiles.readText(entry.fileName + ".part") == null, "no partial file should remain")

        DownloadStore.delete(entry)
        assertTrue(DownloadStore.entries.none { it.fileName == entry.fileName })
        assertTrue(PlatformFiles.readText(entry.fileName) == null, "file should be deleted")
    }
}
