package com.anyfilm.app.data.download

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.anyfilm.app.data.Notifications
import com.anyfilm.app.data.network.createHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class DownloadEntry(
    val title: String,
    val fileName: String,
    val sizeBytes: Long = 0,
    /** Sidecar subtitle saved next to the video, if one was selected. */
    val subtitleFileName: String = "",
)

enum class DownloadStatus { Queued, Running, Paused, Failed, Completed }

/** Observable in-flight download with percent, bytes, speed and ETA. */
class DownloadJob internal constructor(
    val id: String,
    val title: String,
    fileName: String,
    val url: String,
    val headers: Map<String, String>,
    val key: String = "",
    val subtitleUrl: String? = null,
    /** Preferred HLS variant height (0 = best available). */
    val preferredHeight: Int = 0,
) {
    /** HLS may switch the extension (.ts for TS segments, .mp4 for fMP4). */
    var fileName: String = fileName
        internal set

    var progress by mutableStateOf(0f)
        internal set
    var bytesReceived by mutableStateOf(0L)
        internal set
    var totalBytes by mutableStateOf(-1L)
        internal set
    var speedBytesPerSec by mutableStateOf(0L)
        internal set
    var status by mutableStateOf(DownloadStatus.Queued)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set

    internal var coroutineJob: Job? = null
    internal var etag: String? = null
    internal var lastModified: String? = null
    internal var pauseRequested = false
    internal var cancelRequested = false

    /** Seconds left, or -1 when the size or speed is unknown. */
    val etaSeconds: Long
        get() = if (totalBytes > 0 && speedBytesPerSec > 0) {
            ((totalBytes - bytesReceived).coerceAtLeast(0) / speedBytesPerSec)
        } else {
            -1
        }

    /** Cancels the download and discards its partial file. */
    fun cancel() {
        DownloadStore.cancelJob(this)
    }
}

/** Persisted job record so unfinished downloads survive an app restart. */
@Serializable
internal data class JobRecord(
    val id: String,
    val title: String,
    val fileName: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val key: String = "",
    val totalBytes: Long = -1,
    val receivedBytes: Long = 0,
    val error: String? = null,
)

/** Offline library: streams a film to disk and indexes it for the Downloads tab. */
object DownloadStore {
    private const val INDEX = "downloads.json"
    private const val JOBS = "downloads-jobs.json"
    private const val MAX_CONCURRENT = 2

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    // Shared with DownloadTransfer; media requests override the client's 20 s
    // request timeout per request.
    internal val client: HttpClient by lazy { createHttpClient() }

    // Lives outside the composition so a download survives navigation.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = Semaphore(MAX_CONCURRENT)

    val entries: SnapshotStateList<DownloadEntry> = mutableStateListOf()
    val active: SnapshotStateList<DownloadJob> = mutableStateListOf()

    private var loaded = false
    private var counter = 0

    fun load() {
        if (loaded) return
        loaded = true

        val indexed = PlatformFiles.readText(INDEX)?.let { raw ->
            runCatching { json.decodeFromString<List<DownloadEntry>>(raw) }.getOrNull()
        }.orEmpty()
        val existing = indexed.filter { PlatformFiles.exists(it.fileName) }
        entries.addAll(existing)
        if (existing.size != indexed.size) persistIndex()

        val records = PlatformFiles.readText(JOBS)?.let { raw ->
            runCatching { json.decodeFromString<List<JobRecord>>(raw) }.getOrNull()
        }.orEmpty()
        counter = records.mapNotNull { it.id.removePrefix("dl-").toIntOrNull() }.maxOrNull() ?: 0
        var indexChanged = false
        records.forEach { record ->
            if (entries.any { it.fileName == record.fileName }) return@forEach
            if (active.any { it.fileName == record.fileName }) return@forEach
            val finalSize = PlatformFiles.size(record.fileName)
            val partSize = PlatformFiles.size(record.fileName + ".part")
            if (finalSize > 0 && partSize <= 0) {
                // The transfer finished but the app died before the index write.
                entries.add(DownloadEntry(record.title, record.fileName, finalSize))
                indexChanged = true
                return@forEach
            }
            val job = DownloadJob(record.id, record.title, record.fileName, record.url, record.headers, record.key)
            job.status = DownloadStatus.Paused
            job.error = record.error
            job.totalBytes = record.totalBytes
            job.bytesReceived = record.receivedBytes
            if (partSize > 0) {
                readCheckpoint(record.fileName)?.let { checkpoint ->
                    job.etag = checkpoint.etag
                    job.lastModified = checkpoint.lastModified
                    if (checkpoint.totalBytes > 0) job.totalBytes = checkpoint.totalBytes
                }
                job.bytesReceived = partSize
            } else {
                // Nothing on disk to resume from.
                job.bytesReceived = 0
            }
            job.progress = progressFor(job.bytesReceived, job.totalBytes)
            active.add(job)
        }
        if (indexChanged) persistIndex()
        cleanOrphans(active.map { it.fileName }.toSet())
        // Drop stale records (already downloaded, duplicate…) from disk.
        if (records.isNotEmpty()) persistJobs()
    }

    fun pathOf(entry: DownloadEntry): String = PlatformFiles.documentsDir() + "/" + entry.fileName

    fun pathOf(job: DownloadJob): String = PlatformFiles.documentsDir() + "/" + job.fileName

    /** Starts (or reuses) a background download; safe to call from any screen. */
    fun start(
        title: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        key: String = "",
        subtitleUrl: String? = null,
        preferredHeight: Int = 0,
    ): DownloadJob {
        val fileName = downloadFileName(title, url, key)
        active.firstOrNull { it.fileName == fileName && it.status != DownloadStatus.Completed }?.let { return it }
        entries.firstOrNull { it.fileName == fileName }?.let { entry ->
            return DownloadJob("cached-" + entry.fileName, title, fileName, url, headers, key).apply {
                status = DownloadStatus.Completed
                progress = 1f
                bytesReceived = entry.sizeBytes
                totalBytes = entry.sizeBytes
            }
        }

        counter += 1
        val job = DownloadJob("dl-$counter", title, fileName, url, headers, key, subtitleUrl, preferredHeight)
        job.status = DownloadStatus.Queued
        active.add(job)
        persistJobs()
        launchJob(job)
        return job
    }

    fun pause(job: DownloadJob) {
        if (job.status != DownloadStatus.Running && job.status != DownloadStatus.Queued) return
        job.pauseRequested = true
        job.status = DownloadStatus.Paused
        job.speedBytesPerSec = 0
        job.coroutineJob?.cancel()
        scope.launch {
            job.coroutineJob?.join()
            withContext(NonCancellable) { settlePaused(job) }
        }
    }

    fun resume(job: DownloadJob) {
        if (job.status != DownloadStatus.Paused && job.status != DownloadStatus.Failed) return
        val previous = job.coroutineJob
        job.pauseRequested = false
        job.cancelRequested = false
        job.error = null
        job.status = DownloadStatus.Queued
        persistJobs()
        scope.launch {
            previous?.join()
            if (job.status == DownloadStatus.Queued && !job.pauseRequested && !job.cancelRequested) {
                launchJob(job)
            }
        }
    }

    fun dismiss(job: DownloadJob) {
        if (job.status == DownloadStatus.Running || job.status == DownloadStatus.Queued) return
        active.remove(job)
        persistJobs()
    }

    fun delete(entry: DownloadEntry) {
        val jobs = active.filter { it.fileName == entry.fileName }
        jobs.forEach { job ->
            job.cancelRequested = true
            job.coroutineJob?.cancel()
        }
        active.removeAll(jobs)
        entries.removeAll { it.fileName == entry.fileName }
        persistIndex()
        persistJobs()
        if (removeFilesNow(entry.fileName) || jobs.isEmpty()) return
        // A running transfer may still hold the file open (Windows); retry once
        // its coroutine has actually stopped.
        scope.launch {
            jobs.forEach { it.coroutineJob?.join() }
            withContext(NonCancellable) { removeFilesNow(entry.fileName) }
        }
    }

    /** Blocking convenience API used by tests. */
    suspend fun download(
        title: String,
        url: String,
        onProgress: (Float) -> Unit = {},
    ): DownloadEntry? {
        val fileName = downloadFileName(title, url, "")
        val job = DownloadJob("test-" + fileName, title, fileName, url, emptyMap())
        return try {
            queue.withPermit {
                withContext(Dispatchers.IO) { job.transferWithRetry(onProgress) }
            }
            entries.removeAll { it.fileName == job.fileName }
            val entry = DownloadEntry(title, job.fileName, job.bytesReceived)
            entries.add(entry)
            persistIndex()
            onProgress(1f)
            entry
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            // One-shot helper: no job record exists, so do not leave orphans.
            PlatformFiles.delete(job.fileName + ".part")
            PlatformFiles.delete(job.fileName + ".part.json")
            PlatformFiles.delete(job.fileName + ".hls.json")
            null
        }
    }

    internal fun cancelJob(job: DownloadJob) {
        job.cancelRequested = true
        job.coroutineJob?.cancel()
        scope.launch {
            job.coroutineJob?.join()
            withContext(NonCancellable) { settleCancelled(job) }
        }
    }

    private fun launchJob(job: DownloadJob) {
        job.coroutineJob = scope.launch {
            try {
                queue.withPermit {
                    if (job.pauseRequested || job.cancelRequested) return@withPermit
                    runJob(job)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                // runJob handles its own failures; this is a last-resort guard.
                job.status = DownloadStatus.Failed
                job.error = e.message ?: "Download gagal"
                persistJobs()
            }
        }
    }

    private suspend fun runJob(job: DownloadJob) {
        Notifications.requestPermission()
        job.status = DownloadStatus.Running
        job.error = null
        persistJobs()
        // Keep running when the app is minimized (bounded by the OS on iOS).
        val backgroundTask = PlatformBackground.beginTask("AnyFilm download")
        try {
            job.transferWithRetry()
            // Refuse audio-only / broken files instead of marking them as a film.
            if (downloadedFileHasVideo(pathOf(job)) == false) {
                PlatformFiles.delete(job.fileName)
                throw IllegalStateException("File hasil download tidak berisi video")
            }
            val subtitleFileName = job.subtitleUrl?.takeIf { it.isNotBlank() }?.let { saveSubtitle(job, it) }.orEmpty()
            withContext(NonCancellable) {
                job.status = DownloadStatus.Completed
                job.progress = 1f
                job.speedBytesPerSec = 0
                entries.removeAll { it.fileName == job.fileName }
                entries.add(DownloadEntry(job.title, job.fileName, job.bytesReceived, subtitleFileName))
                persistIndex()
                active.remove(job)
                persistJobs()
                Notifications.notify("Download selesai", "${job.title} siap ditonton offline")
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            withContext(NonCancellable) {
                job.status = DownloadStatus.Failed
                job.error = e.message ?: "Download gagal"
                job.speedBytesPerSec = 0
                persistJobs()
                Notifications.notify("Download gagal", "${job.title}: ${job.error}")
            }
        } finally {
            PlatformBackground.endTask(backgroundTask)
        }
    }

    /** Saves the chosen subtitle next to the video so offline playback can use it. */
    private suspend fun saveSubtitle(job: DownloadJob, subtitleUrl: String): String = runCatching {
        val text = client.get(subtitleUrl) {
            job.headers.forEach { (key, value) -> header(key, value) }
        }.bodyAsText()
        val extension = when {
            subtitleUrl.contains(".vtt", ignoreCase = true) -> ".vtt"
            subtitleUrl.contains(".ass", ignoreCase = true) -> ".ass"
            else -> ".srt"
        }
        val name = job.fileName.removeSuffix(".mp4") + extension
        PlatformFiles.writeTextAtomic(name, text)
        name
    }.getOrDefault("")

    private fun settlePaused(job: DownloadJob) {
        if (!job.pauseRequested || job.cancelRequested) return
        if (job.status == DownloadStatus.Completed) return
        job.status = DownloadStatus.Paused
        job.speedBytesPerSec = 0
        val partSize = PlatformFiles.size(job.fileName + ".part")
        if (partSize >= 0) {
            job.bytesReceived = partSize
            job.progress = progressFor(partSize, job.totalBytes)
            job.writeCheckpoint(partSize)
        }
        persistJobs()
    }

    private fun settleCancelled(job: DownloadJob) {
        if (!job.cancelRequested) return
        if (job.status != DownloadStatus.Completed) {
            PlatformFiles.delete(job.fileName + ".part")
            PlatformFiles.delete(job.fileName + ".part.json")
        }
        active.remove(job)
        persistJobs()
    }

    private fun removeFilesNow(fileName: String): Boolean =
        listOf(fileName, fileName + ".part", fileName + ".part.json").all { name ->
            !PlatformFiles.exists(name) || PlatformFiles.delete(name)
        }

    private fun persistIndex() {
        PlatformFiles.writeTextAtomic(INDEX, json.encodeToString(entries.toList()))
    }

    private fun persistJobs() {
        val records = active.toList()
            .filter { it.status != DownloadStatus.Completed }
            .map { job ->
                JobRecord(
                    id = job.id,
                    title = job.title,
                    fileName = job.fileName,
                    url = job.url,
                    headers = job.headers,
                    key = job.key,
                    totalBytes = job.totalBytes,
                    receivedBytes = job.bytesReceived,
                    error = job.error,
                )
            }
        PlatformFiles.writeTextAtomic(JOBS, json.encodeToString(records))
    }

    /** Removes partial files that no persisted job refers to. */
    private fun cleanOrphans(recordFiles: Set<String>) {
        PlatformFiles.list().forEach { name ->
            when {
                name.endsWith(".part.json") -> {
                    val part = name.removeSuffix(".json")
                    val media = part.removeSuffix(".part")
                    if (media !in recordFiles || !PlatformFiles.exists(part)) PlatformFiles.delete(name)
                }
                name.endsWith(".part") -> {
                    val media = name.removeSuffix(".part")
                    if (media !in recordFiles) PlatformFiles.delete(name)
                }
            }
        }
    }
}
