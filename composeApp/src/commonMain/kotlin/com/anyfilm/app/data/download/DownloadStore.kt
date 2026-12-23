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
import io.ktor.utils.io.errors.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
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

    /** Incremented for every transfer run so stale settle callbacks can be ignored. */
    internal var runGeneration = 0
    internal var pauseRequested = false
    internal var cancelRequested = false
    internal var resumeRequested = false
    internal var etag: String? = null
    internal var lastModified: String? = null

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
object DownloadStore : PlatformTransferListener {
    private const val INDEX = "downloads.json"
    private const val JOBS = "downloads-jobs.json"

    /** Default number of transfers that run at once (see [configureQueue]). */
    const val DEFAULT_MAX_CONCURRENT = 2

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    // Shared with DownloadTransfer; media requests override the client's 20 s
    // request timeout per request.
    internal val client: HttpClient by lazy { createHttpClient() }

    // Lives outside the composition so a download survives navigation.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Active transfer limit; [configureQueue] swaps [queue] before transfers start. */
    var maxConcurrentDownloads: Int = DEFAULT_MAX_CONCURRENT
        private set
    private var queue = Semaphore(maxConcurrentDownloads)

    val entries: SnapshotStateList<DownloadEntry> = mutableStateListOf()
    val active: SnapshotStateList<DownloadJob> = mutableStateListOf()

    private var loaded = false
    private var counter = 0

    /**
     * Events of the platform background session are funneled through this
     * channel so they are applied one at a time on one coroutine while the
     * platform delegate may call in from any thread.
     */
    private val backgroundEvents = Channel<BackgroundEvent>(Channel.UNLIMITED)

    /** Jobs waiting for a background event; only touched by the event pump. */
    private val backgroundWaiters = mutableMapOf<String, CompletableDeferred<BackgroundResult>>()

    /** Speed/throttle state of background jobs; only touched by the event pump. */
    private val backgroundTrackers = mutableMapOf<String, BackgroundTracker>()

    init {
        // Background events can arrive before any screen exists (iOS relaunch),
        // so the listener and the pump live as long as the store itself.
        PlatformTransferEvents.setListener(this)
        scope.launch {
            while (true) {
                val event = backgroundEvents.receive()
                try {
                    handleBackgroundEvent(event)
                } catch (_: Exception) {
                    // A broken event must never kill the pump; a real
                    // cancellation surfaces again on the next receive().
                }
            }
        }
    }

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

    /**
     * Changes how many transfers may run at once. Existing transfers keep their
     * slot, so this is only applied when nothing is queued or running.
     * Returns false when the limit could not be changed right now.
     */
    fun configureQueue(maxConcurrent: Int): Boolean {
        val limit = maxConcurrent.coerceAtLeast(1)
        if (limit == maxConcurrentDownloads) return true
        if (active.any { it.status == DownloadStatus.Running || it.status == DownloadStatus.Queued }) {
            return false
        }
        maxConcurrentDownloads = limit
        queue = Semaphore(limit)
        return true
    }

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
        active.firstOrNull {
            it.fileName == fileName && it.status != DownloadStatus.Completed && !it.cancelRequested
        }?.let { return it }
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
        if (job.cancelRequested) return
        job.resumeRequested = false
        job.pauseRequested = true
        job.status = DownloadStatus.Paused
        job.speedBytesPerSec = 0
        val running = job.coroutineJob
        val generation = job.runGeneration
        running?.cancel()
        // The OS owns a background transfer: stop it too, or it keeps going.
        PlatformTransfer.cancel(job.id)
        settleWhenStopped(job, running, generation)
    }

    fun resume(job: DownloadJob) {
        if (job.status != DownloadStatus.Paused && job.status != DownloadStatus.Failed) return
        if (job.resumeRequested || job.cancelRequested) return
        val previous = job.coroutineJob
        job.pauseRequested = false
        job.resumeRequested = true
        job.error = null
        job.status = DownloadStatus.Queued
        persistJobs()
        scope.launch {
            previous?.join()
            // A pause/cancel that arrived while we waited wins over the resume.
            if (job.resumeRequested && !job.pauseRequested && !job.cancelRequested) {
                job.resumeRequested = false
                launchJob(job)
            }
        }
    }

    fun dismiss(job: DownloadJob) {
        if (job.status == DownloadStatus.Running || job.status == DownloadStatus.Queued) return
        // A restored background task may still be running for this job.
        PlatformTransfer.cancel(job.id)
        job.cancelRequested = true
        active.remove(job)
        persistJobs()
    }

    fun delete(entry: DownloadEntry) {
        val jobs = active.filter { it.fileName == entry.fileName }
        val running = jobs.mapNotNull { it.coroutineJob }
        jobs.forEach { job ->
            job.cancelRequested = true
            job.resumeRequested = false
            job.coroutineJob?.cancel()
            PlatformTransfer.cancel(job.id)
        }
        active.removeAll(jobs)
        entries.removeAll { it.fileName == entry.fileName }
        persistIndex()
        persistJobs()
        if (removeFilesNow(entry.fileName) || jobs.isEmpty()) return
        // A running transfer may still hold the file open (Windows); retry once
        // its coroutine has actually stopped.
        scope.launch {
            running.forEach { it.join() }
            withContext(NonCancellable) {
                // A new download of the same title may have started meanwhile.
                if (active.none { it.fileName == entry.fileName }) removeFilesNow(entry.fileName)
            }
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
            PlatformFiles.delete(job.fileName + ".part.hls.json")
            null
        }
    }

    internal fun cancelJob(job: DownloadJob) {
        job.cancelRequested = true
        job.resumeRequested = false
        val running = job.coroutineJob
        val generation = job.runGeneration
        running?.cancel()
        PlatformTransfer.cancel(job.id)
        settleWhenStopped(job, running, generation)
    }

    /** Schedules the state cleanup once [running] has fully stopped. */
    private fun settleWhenStopped(job: DownloadJob, running: Job?, generation: Int) {
        scope.launch {
            running?.join()
            withContext(NonCancellable) { settleAfterRun(job, generation) }
        }
    }

    private fun launchJob(job: DownloadJob) {
        val generation = job.runGeneration + 1
        job.runGeneration = generation
        // LAZY so the handle is assigned before the body can clear it again.
        val handle = scope.launch(start = CoroutineStart.LAZY) {
            try {
                queue.withPermit {
                    if (job.pauseRequested || job.cancelRequested || job.runGeneration != generation) {
                        return@withPermit
                    }
                    runJob(job)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                // runJob handles its own failures; this is a last-resort guard.
                withContext(NonCancellable) {
                    if (job.runGeneration == generation && job.status != DownloadStatus.Completed) {
                        job.status = DownloadStatus.Failed
                        job.error = e.message ?: "Download gagal"
                        job.speedBytesPerSec = 0
                        persistJobs()
                    }
                }
            } finally {
                withContext(NonCancellable) { settleAfterRun(job, generation) }
            }
        }
        job.coroutineJob = handle
        handle.start()
    }

    /**
     * Final state of one transfer run. Idempotent and generation-guarded so a
     * late callback from an old run can never touch a newer one, and no row is
     * ever left stuck on Running.
     */
    private fun settleAfterRun(job: DownloadJob, generation: Int) {
        if (job.runGeneration != generation) return
        when {
            job.cancelRequested -> settleCancelled(job)
            job.pauseRequested -> settlePaused(job)
            job.resumeRequested -> {
                // A resume is waiting for this run to stop; it will relaunch.
            }
            job.status == DownloadStatus.Running || job.status == DownloadStatus.Queued -> {
                job.status = DownloadStatus.Failed
                job.error = job.error ?: "Download berhenti tak terduga"
                job.speedBytesPerSec = 0
                persistJobs()
            }
        }
        if (job.runGeneration == generation) job.coroutineJob = null
    }

    private suspend fun runJob(job: DownloadJob) {
        if (job.pauseRequested || job.cancelRequested) return
        Notifications.requestPermission()
        job.status = DownloadStatus.Running
        job.error = null
        persistJobs()
        try {
            // Background transfers are owned by the OS; the in-process engine
            // (and its UIKit assertion) is only used when the platform cannot
            // run one or the URL is an HLS playlist.
            val handledInBackground = PlatformTransfer.supportsBackground() &&
                !isHlsUrl(job.url) &&
                runBackgroundTransfer(job)
            if (!handledInBackground) {
                // Keep running when the app is minimized (bounded by the OS on iOS).
                val backgroundTask = PlatformBackground.beginTask("AnyFilm download")
                try {
                    job.transferWithRetry()
                    finalizeSuccess(job)
                } finally {
                    PlatformBackground.endTask(backgroundTask)
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            withContext(NonCancellable) {
                if (!job.pauseRequested && !job.cancelRequested) {
                    job.status = DownloadStatus.Failed
                    job.error = e.message ?: "Download gagal"
                    job.speedBytesPerSec = 0
                    persistJobs()
                    Notifications.notify("Download gagal", "${job.title}: ${job.error}")
                }
            }
        }
    }

    /** Indexes a finished transfer as an offline entry (shared by both engines). */
    private suspend fun finalizeSuccess(job: DownloadJob, checkVideo: Boolean = true) {
        // Refuse audio-only / broken files instead of marking them as a film.
        if (checkVideo && downloadedFileHasVideo(pathOf(job)) == false) {
            PlatformFiles.delete(job.fileName)
            throw IllegalStateException("File hasil download tidak berisi video")
        }
        val subtitleFileName = job.subtitleUrl?.takeIf { it.isNotBlank() }?.let { saveSubtitle(job, it) }.orEmpty()
        val finalSize = PlatformFiles.size(job.fileName)
        withContext(NonCancellable) {
            if (finalSize > 0) job.bytesReceived = finalSize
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
    }

    /** Saves the chosen subtitle next to the video so offline playback can use it. */
    private suspend fun saveSubtitle(job: DownloadJob, subtitleUrl: String): String = try {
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
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        ""
    }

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
        // A new job may already own the same file name; never delete its data.
        val shared = active.any { it !== job && it.fileName == job.fileName }
        if (job.status != DownloadStatus.Completed && !shared) {
            PlatformFiles.delete(job.fileName + ".part")
            PlatformFiles.delete(job.fileName + ".part.json")
            PlatformFiles.delete(job.fileName + ".part.hls.json")
        }
        active.remove(job)
        job.speedBytesPerSec = 0
        persistJobs()
    }

    private fun removeFilesNow(fileName: String): Boolean =
        listOf(fileName, fileName + ".part", fileName + ".part.json", fileName + ".part.hls.json")
            .all { name -> !PlatformFiles.exists(name) || PlatformFiles.delete(name) }

    // ---- Background transfers (see PlatformTransfer) ---------------------

    override fun onTransferProgress(jobId: String, bytesReceived: Long, totalBytes: Long) {
        backgroundEvents.trySend(BackgroundEvent.Progress(jobId, bytesReceived, totalBytes))
    }

    override fun onTransferCompleted(jobId: String) {
        backgroundEvents.trySend(BackgroundEvent.Completed(jobId))
    }

    override fun onTransferFailed(jobId: String, message: String?) {
        backgroundEvents.trySend(BackgroundEvent.Failed(jobId, message))
    }

    override fun onTransferCancelled(jobId: String) {
        backgroundEvents.trySend(BackgroundEvent.Cancelled(jobId))
    }

    override fun onTransferEventsFinished() {
        backgroundEvents.trySend(BackgroundEvent.EventsFinished)
    }

    /** File name of a job; the iOS delegate needs it before moving its file. */
    internal fun fileNameForBackgroundJob(jobId: String): String? =
        active.firstOrNull { it.id == jobId }?.fileName

    /**
     * Job id whose URL matches. Restored NSURLSession tasks should keep their
     * taskDescription, but the original request is the fallback identity.
     */
    internal fun jobIdForBackgroundUrl(url: String): String? =
        active.firstOrNull { it.url == url && !it.cancelRequested }?.id

    /**
     * Runs [job] through the platform background session. Returns false when
     * the platform could not start it and the caller should use the
     * in-process engine. On success the event pump has indexed the job.
     */
    private suspend fun runBackgroundTransfer(job: DownloadJob): Boolean {
        // A previous run may have delivered the whole file before the app died:
        // finish the bookkeeping instead of transferring it again.
        val partSize = PlatformFiles.size(job.fileName + ".part")
        if (partSize > 0 && job.totalBytes > 0 && partSize == job.totalBytes) {
            finalizeBackground(job)
            return true
        }

        val waiter = CompletableDeferred<BackgroundResult>()
        backgroundEvents.trySend(BackgroundEvent.Register(job.id, waiter))
        val started = try {
            PlatformTransfer.enqueue(job.id, job.url, job.headers)
        } catch (_: Exception) {
            false
        }
        if (!started) {
            backgroundEvents.trySend(BackgroundEvent.Unregister(job.id))
            return false
        }
        try {
            val result = waiter.await()
            if (result is BackgroundResult.Failed) {
                throw IOException(result.message ?: "Transfer background gagal")
            }
            return true
        } finally {
            backgroundEvents.trySend(BackgroundEvent.Unregister(job.id))
        }
    }

    private suspend fun handleBackgroundEvent(event: BackgroundEvent) {
        when (event) {
            is BackgroundEvent.Register -> {
                // The job may have been finished by an earlier queued event
                // (e.g. the terminal event arrived before this registration).
                if (active.none { it.id == event.jobId }) {
                    event.waiter.completeExceptionally(CancellationException("Job unduhan tidak aktif"))
                } else {
                    backgroundWaiters[event.jobId] = event.waiter
                }
            }
            is BackgroundEvent.Unregister -> backgroundWaiters.remove(event.jobId)
            is BackgroundEvent.Progress -> applyBackgroundProgress(event)
            is BackgroundEvent.Completed -> applyBackgroundCompleted(event.jobId)
            is BackgroundEvent.Failed -> applyBackgroundFailed(event.jobId, event.message)
            is BackgroundEvent.Cancelled -> applyBackgroundCancelled(event.jobId)
            BackgroundEvent.EventsFinished -> PlatformTransferEvents.releaseCompletionHandler()
        }
    }

    private fun applyBackgroundProgress(event: BackgroundEvent.Progress) {
        val job = active.firstOrNull { it.id == event.jobId } ?: return
        // A restored task (relaunch) proves the transfer is alive, so the row
        // may leave the Paused state and offer Pause again.
        if (job.status == DownloadStatus.Paused && !job.pauseRequested && !job.cancelRequested) {
            job.status = DownloadStatus.Running
        }
        val tracker = backgroundTrackers.getOrPut(job.id) { BackgroundTracker() }
        job.bytesReceived = event.bytesReceived.coerceAtLeast(0)
        if (event.totalBytes > 0) job.totalBytes = event.totalBytes
        job.progress = progressFor(job.bytesReceived, job.totalBytes)
        val now = tracker.meter.elapsedMs()
        job.speedBytesPerSec = tracker.meter.update(job.bytesReceived)
        if (tracker.persist.ready(now)) persistJobs()
    }

    private suspend fun applyBackgroundCompleted(jobId: String) {
        backgroundTrackers.remove(jobId)
        val waiter = backgroundWaiters.remove(jobId)
        val job = active.firstOrNull { it.id == jobId } ?: return
        if (job.status == DownloadStatus.Completed) {
            waiter?.complete(BackgroundResult.Completed)
            return
        }
        try {
            if (job.cancelRequested) {
                PlatformFiles.delete(job.fileName + ".part")
                waiter?.completeExceptionally(CancellationException("Download dibatalkan"))
                return
            }
            finalizeBackground(job)
            waiter?.complete(BackgroundResult.Completed)
        } catch (c: CancellationException) {
            waiter?.completeExceptionally(c)
        } catch (e: Exception) {
            if (waiter != null) {
                // runJob reports the failure (and notifies) for waiting jobs.
                waiter.complete(BackgroundResult.Failed(e.message))
            } else {
                markBackgroundFailed(job, e.message ?: "Download gagal")
            }
        }
    }

    private fun applyBackgroundFailed(jobId: String, message: String?) {
        backgroundTrackers.remove(jobId)
        val waiter = backgroundWaiters.remove(jobId)
        if (waiter != null) {
            waiter.complete(BackgroundResult.Failed(message))
            return
        }
        active.firstOrNull { it.id == jobId }?.let {
            markBackgroundFailed(it, message ?: "Transfer background gagal")
        }
    }

    private fun applyBackgroundCancelled(jobId: String) {
        backgroundTrackers.remove(jobId)
        val waiter = backgroundWaiters.remove(jobId)
        if (waiter != null) {
            waiter.completeExceptionally(CancellationException("Transfer background dibatalkan"))
            return
        }
        val job = active.firstOrNull { it.id == jobId } ?: return
        if (!job.pauseRequested && !job.cancelRequested) {
            markBackgroundFailed(job, "Transfer background berhenti")
        }
    }

    /** Moves the platform's finished file into place, then indexes it. */
    private suspend fun finalizeBackground(job: DownloadJob) {
        val partName = job.fileName + ".part"
        // Check the video before the move: PlatformFiles.move applies full file
        // protection, which makes the file unreadable while the device is
        // locked - the usual state during a background completion.
        if (downloadedFileHasVideo(PlatformFiles.documentsDir() + "/" + partName) == false) {
            PlatformFiles.delete(partName)
            throw IllegalStateException("File hasil download tidak berisi video")
        }
        if (!PlatformFiles.move(partName, job.fileName)) {
            throw IOException("Gagal menyimpan file")
        }
        PlatformFiles.delete(job.fileName + ".part.json")
        finalizeSuccess(job, checkVideo = false)
    }

    private fun markBackgroundFailed(job: DownloadJob, message: String) {
        if (job.pauseRequested || job.cancelRequested || job.status == DownloadStatus.Completed) return
        job.status = DownloadStatus.Failed
        job.error = message
        job.speedBytesPerSec = 0
        persistJobs()
        Notifications.notify("Download gagal", "${job.title}: $message")
    }

    private sealed interface BackgroundEvent {
        data class Register(
            val jobId: String,
            val waiter: CompletableDeferred<BackgroundResult>,
        ) : BackgroundEvent

        data class Unregister(val jobId: String) : BackgroundEvent
        data class Progress(val jobId: String, val bytesReceived: Long, val totalBytes: Long) : BackgroundEvent
        data class Completed(val jobId: String) : BackgroundEvent
        data class Failed(val jobId: String, val message: String?) : BackgroundEvent
        data class Cancelled(val jobId: String) : BackgroundEvent
        data object EventsFinished : BackgroundEvent
    }

    private sealed interface BackgroundResult {
        data object Completed : BackgroundResult
        data class Failed(val message: String?) : BackgroundResult
    }

    private class BackgroundTracker {
        val meter = SpeedMeter()
        val persist = UpdateThrottle(2_000)
    }

    private fun persistIndex() {
        PlatformFiles.writeTextAtomic(INDEX, json.encodeToString(entries.toList()))
    }

    private fun persistJobs() {
        val records = active.toList()
            .filter { it.status != DownloadStatus.Completed && !it.cancelRequested }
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
                name.endsWith(".part.hls.json") -> {
                    val part = name.removeSuffix(".hls.json")
                    val media = part.removeSuffix(".part")
                    if (media !in recordFiles || !PlatformFiles.exists(part)) PlatformFiles.delete(name)
                }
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
