package com.anyfilm.app.data.download

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.anyfilm.app.data.Notifications
import com.anyfilm.app.data.network.createHttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.TimeSource

@Serializable
data class DownloadEntry(
    val title: String,
    val fileName: String,
    val sizeBytes: Long = 0,
)

enum class DownloadStatus { Running, Completed, Failed }

/** Observable in-flight download with percent, bytes, speed and ETA. */
class DownloadJob internal constructor(
    val id: String,
    val title: String,
    val fileName: String,
    val url: String,
    val headers: Map<String, String>,
) {
    var progress by mutableStateOf(0f)
        internal set
    var bytesReceived by mutableStateOf(0L)
        internal set
    var totalBytes by mutableStateOf(-1L)
        internal set
    var speedBytesPerSec by mutableStateOf(0L)
        internal set
    var status by mutableStateOf(DownloadStatus.Running)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set

    internal var coroutineJob: Job? = null

    /** Seconds left, or -1 when the size or speed is unknown. */
    val etaSeconds: Long
        get() = if (totalBytes > 0 && speedBytesPerSec > 0) {
            ((totalBytes - bytesReceived).coerceAtLeast(0) / speedBytesPerSec)
        } else {
            -1
        }

    fun cancel() {
        coroutineJob?.cancel()
    }
}

/** Offline library: streams a film to disk and indexes it for the Downloads tab. */
object DownloadStore {
    private const val INDEX = "downloads.json"
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }
    private val http by lazy { createHttpClient() }

    // Lives outside the composition so a download survives navigation.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val entries = mutableStateListOf<DownloadEntry>()
    val active = mutableStateListOf<DownloadJob>()

    private var loaded = false
    private var counter = 0

    fun load() {
        if (loaded) return
        loaded = true
        val raw = PlatformFiles.readText(INDEX) ?: return
        runCatching { json.decodeFromString<List<DownloadEntry>>(raw) }
            .getOrNull()
            ?.let { entries.addAll(it) }
    }

    fun pathOf(entry: DownloadEntry): String = PlatformFiles.documentsDir() + "/" + entry.fileName

    fun pathOf(job: DownloadJob): String = PlatformFiles.documentsDir() + "/" + job.fileName

    private fun persist() {
        PlatformFiles.writeText(INDEX, json.encodeToString(entries.toList()))
    }

    private fun fileNameFor(title: String): String = title
        .replace(Regex("[^A-Za-z0-9._ -]"), "_")
        .trim()
        .take(80)
        .ifBlank { "film" } + ".mp4"

    /** Starts (or reuses) a background download; safe to call from any screen. */
    fun start(title: String, url: String, headers: Map<String, String> = emptyMap()): DownloadJob {
        active.firstOrNull { it.url == url && it.status == DownloadStatus.Running }?.let { return it }
        counter += 1
        val job = DownloadJob("dl-$counter", title, fileNameFor(title), url, headers)
        active.add(job)
        job.coroutineJob = scope.launch { execute(job) }
        return job
    }

    fun dismiss(job: DownloadJob) {
        if (job.status != DownloadStatus.Running) active.remove(job)
    }

    private suspend fun execute(job: DownloadJob) {
        Notifications.requestPermission()
        // Keep running when the app is minimized (bounded by the OS on iOS).
        val backgroundTask = PlatformBackground.beginTask("AnyFilm download")
        try {
            withContext(Dispatchers.IO) { transfer(job) }
            job.status = DownloadStatus.Completed
            job.progress = 1f
            entries.removeAll { it.fileName == job.fileName }
            entries.add(DownloadEntry(job.title, job.fileName, job.bytesReceived))
            persist()
            Notifications.notify("Download selesai", "${job.title} siap ditonton offline")
            active.remove(job)
        } catch (c: CancellationException) {
            PlatformFiles.delete(job.fileName + ".part")
            active.remove(job)
            throw c
        } catch (e: Exception) {
            PlatformFiles.delete(job.fileName + ".part")
            job.status = DownloadStatus.Failed
            job.error = e.message ?: "Download gagal"
        } finally {
            PlatformBackground.endTask(backgroundTask)
        }
    }

    private suspend fun transfer(job: DownloadJob) {
        val partName = job.fileName + ".part"
        val sink = FileSink(PlatformFiles.documentsDir() + "/" + partName)
        try {
            val response = http.get(job.url) {
                job.headers.forEach { (key, value) -> header(key, value) }
            }
            val status = response.status.value
            if (status !in 200..299) error("HTTP $status dari server")
            val total = response.contentLength() ?: -1L
            job.totalBytes = total
            val channel = response.bodyAsChannel()
            val buffer = ByteArray(64 * 1024)
            var received = 0L
            val mark = TimeSource.Monotonic.markNow()
            while (true) {
                val n = channel.readAvailable(buffer, 0, buffer.size)
                if (n <= 0) break
                sink.write(buffer, 0, n)
                received += n
                job.bytesReceived = received
                if (total > 0) job.progress = received.toFloat() / total
                val elapsedSeconds = mark.elapsedNow().inWholeMilliseconds / 1000.0
                if (elapsedSeconds >= 0.5) {
                    job.speedBytesPerSec = (received / elapsedSeconds).toLong()
                }
            }
            sink.close()
            // Only publish the file once the transfer completed.
            if (!PlatformFiles.move(partName, job.fileName)) error("Gagal menyimpan file")
        } catch (e: Exception) {
            runCatching { sink.close() }
            throw e
        }
    }

    /** Blocking convenience API used by tests. */
    suspend fun download(
        title: String,
        url: String,
        onProgress: (Float) -> Unit = {},
    ): DownloadEntry? {
        val job = DownloadJob("test", title, fileNameFor(title), url, emptyMap())
        return try {
            withContext(Dispatchers.IO) { transfer(job) }
            onProgress(1f)
            entries.removeAll { it.fileName == job.fileName }
            val entry = DownloadEntry(job.title, job.fileName, job.bytesReceived)
            entries.add(entry)
            persist()
            entry
        } catch (_: Exception) {
            null
        }
    }

    fun delete(entry: DownloadEntry) {
        PlatformFiles.delete(entry.fileName)
        entries.remove(entry)
        persist()
    }
}
