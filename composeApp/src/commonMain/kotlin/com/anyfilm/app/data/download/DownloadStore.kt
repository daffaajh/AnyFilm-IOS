package com.anyfilm.app.data.download

import androidx.compose.runtime.mutableStateListOf
import com.anyfilm.app.data.Notifications
import com.anyfilm.app.data.network.createHttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class DownloadEntry(
    val title: String,
    val fileName: String,
    val sizeBytes: Long = 0,
)

/** Offline library: streams a film to disk and indexes it for the Downloads tab. */
object DownloadStore {
    private const val INDEX = "downloads.json"
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }
    private val http by lazy { createHttpClient() }

    val entries = mutableStateListOf<DownloadEntry>()

    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        val raw = PlatformFiles.readText(INDEX) ?: return
        runCatching { json.decodeFromString<List<DownloadEntry>>(raw) }
            .getOrNull()
            ?.let { entries.addAll(it) }
    }

    fun pathOf(entry: DownloadEntry): String = PlatformFiles.documentsDir() + "/" + entry.fileName

    private fun persist() {
        PlatformFiles.writeText(INDEX, json.encodeToString(entries.toList()))
    }

    suspend fun download(
        title: String,
        url: String,
        onProgress: (Float) -> Unit = {},
    ): DownloadEntry? {
        Notifications.requestPermission()
        // Keep running when the app is minimized (bounded by the OS on iOS).
        val backgroundTask = PlatformBackground.beginTask("AnyFilm download")
        try {
            return withContext(Dispatchers.IO) {
                val safeName = title
                    .replace(Regex("[^A-Za-z0-9._ -]"), "_")
                    .trim()
                    .take(80)
                    .ifBlank { "film" } + ".mp4"
                val partName = "$safeName.part"

                val sink = FileSink(PlatformFiles.documentsDir() + "/" + partName)
                try {
                    val response = http.get(url)
                    val total = response.contentLength() ?: -1L
                    val channel = response.bodyAsChannel()
                    val buffer = ByteArray(64 * 1024)
                    var received = 0L
                    while (true) {
                        val n = channel.readAvailable(buffer, 0, buffer.size)
                        if (n <= 0) break
                        sink.write(buffer, 0, n)
                        received += n
                        if (total > 0) onProgress(received.toFloat() / total)
                    }
                    sink.close()
                    // Only publish the file once the transfer completed.
                    if (!PlatformFiles.move(partName, safeName)) return@withContext null
                    val entry = DownloadEntry(title, safeName, received)
                    entries.add(entry)
                    persist()
                    Notifications.notify("Download selesai", "$title siap ditonton offline")
                    entry
                } catch (_: Exception) {
                    runCatching { sink.close() }
                    PlatformFiles.delete(partName)
                    null
                }
            }
        } finally {
            PlatformBackground.endTask(backgroundTask)
        }
    }

    fun delete(entry: DownloadEntry) {
        PlatformFiles.delete(entry.fileName)
        entries.remove(entry)
        persist()
    }
}
